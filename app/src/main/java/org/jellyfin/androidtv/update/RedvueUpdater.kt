package org.jellyfin.androidtv.update

import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class RedvueUpdateProvider : FileProvider()

/** Only installs a user-approved, verified stable release of REDVUE. */
object RedvueUpdater {
    private const val APP_ID = "org.jellyfin.androidtv.redvue"
    private const val RELEASE = "https://github.com/benred123/redvue-androidtv/releases/download/redvue-v1.0.0/"
    private const val MAX_APK = 150L * 1024 * 1024
    private const val CHECK_INTERVAL = 6L * 60 * 60 * 1000
    private var lastAutomaticCheck = 0L
    private var busy = false
    private var pendingPermission: Pair<WeakReference<FragmentActivity>, Update>? = null

    private data class Update(val code: Long, val name: String, val hash: String, val size: Long, val notes: String)

    fun checkManually(context: Context) {
        var current = context
        while (current is ContextWrapper && current !is FragmentActivity) {
            val next = current.baseContext
            if (next === current) return
            current = next
        }
        (current as? FragmentActivity)?.let { check(it, true) }
    }

    fun onResume(activity: FragmentActivity) {
        if (activity.packageName != APP_ID) return
        val pending = pendingPermission
        if (pending != null && pending.first.get() === activity) {
            pendingPermission = null
            if (canInstall(activity)) download(activity, pending.second)
            else toast(activity, "Enable REDVUE installation permission, then check for updates again.")
            return
        }
        if (busy) return
        val now = System.currentTimeMillis()
        if (lastAutomaticCheck != 0L && now - lastAutomaticCheck in 0 until CHECK_INTERVAL) return
        lastAutomaticCheck = now
        check(activity, false)
    }

    @Suppress("DEPRECATION")
    private fun version(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    @Suppress("DEPRECATION")
    private fun installed(activity: FragmentActivity): PackageInfo =
        activity.packageManager.getPackageInfo(activity.packageName, PackageManager.GET_SIGNATURES)

    private fun active(activity: FragmentActivity): Boolean =
        !activity.isFinishing && !activity.isDestroyed &&
            activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    private fun toast(activity: FragmentActivity, message: String) {
        if (active(activity)) Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
    }

    private fun check(activity: FragmentActivity, manual: Boolean) {
        if (activity.packageName != APP_ID) return
        if (busy) {
            if (manual) toast(activity, "An update check is already running.")
            return
        }
        busy = true
        if (manual) toast(activity, "Checking for REDVUE updates…")
        activity.lifecycleScope.launch {
            try {
                val current = version(installed(activity))
                val available = withContext(Dispatchers.IO) { readUpdate() }
                if (!active(activity)) return@launch
                if (available == null) {
                    if (manual) toast(activity, "No stable update feed is available yet.")
                } else if (available.code <= current) {
                    if (manual) toast(activity, "REDVUE is up to date.")
                } else {
                    AlertDialog.Builder(activity)
                        .setTitle("REDVUE update available")
                        .setMessage("Version " + available.name + "\n\n" +
                            available.notes.ifBlank { "A new stable REDVUE release is available." } +
                            "\n\nYour saved accounts and settings will be retained.")
                        .setPositiveButton("Download & install") { _, _ -> requestInstall(activity, available) }
                        .setNegativeButton("Later", null)
                        .show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (manual) toast(activity, "Could not check for updates. Please try again.")
            } finally {
                busy = false
            }
        }
    }

    private fun canInstall(activity: FragmentActivity): Boolean =
        Build.VERSION.SDK_INT < 26 || runCatching { activity.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

    private fun requestInstall(activity: FragmentActivity, update: Update) {
        if (!active(activity)) return
        if (canInstall(activity)) {
            download(activity, update)
        } else if (Build.VERSION.SDK_INT >= 26) {
            AlertDialog.Builder(activity)
                .setTitle("Allow REDVUE updates")
                .setMessage("Fire TV needs permission to install updates from REDVUE. Enable it in Settings and return to the app.")
                .setPositiveButton("Open settings") { _, _ ->
                    pendingPermission = WeakReference(activity) to update
                    try {
                        activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + activity.packageName)))
                    } catch (_: Exception) {
                        pendingPermission = null
                        toast(activity, "Open Fire TV Developer Options, allow REDVUE under Install unknown apps, then check again.")
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    @Suppress("DEPRECATION")
    private fun download(activity: FragmentActivity, update: Update) {
        if (busy || !active(activity)) return
        busy = true
        val progress = ProgressDialog(activity).apply {
            setTitle("Updating REDVUE")
            setMessage("Downloading verified update…")
            setProgressStyle(ProgressDialog.STYLE_HORIZONTAL)
            max = 100
            isIndeterminate = false
            setCancelable(true)
            setCanceledOnTouchOutside(false)
        }
        var job: Job? = null
        progress.setOnCancelListener { job?.cancel() }
        progress.show()
        job = activity.lifecycleScope.launch {
            var apk: File? = null
            var handedToInstaller = false
            try {
                val downloaded = withContext(Dispatchers.IO) {
                    downloadApk(activity, update) { percent ->
                        activity.runOnUiThread { if (progress.isShowing) progress.progress = percent }
                    }
                }
                apk = downloaded
                if (!active(activity)) return@launch
                val uri = FileProvider.getUriForFile(activity, activity.packageName + ".redvue.updates", downloaded)
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    clipData = android.content.ClipData.newRawUri("REDVUE update", uri)
                }
                activity.startActivity(intent)
                handedToInstaller = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                toast(activity, "Update could not be verified or installed. Your existing REDVUE app is unchanged.")
            } finally {
                if (!handedToInstaller) apk?.delete()
                progress.dismiss()
                busy = false
            }
        }
    }

    private fun open(relative: String): HttpURLConnection? {
        var url = URL(RELEASE + relative)
        repeat(6) {
            val host = url.host.lowercase()
            if (url.protocol != "https" || url.userInfo != null ||
                (host != "github.com" && !host.endsWith(".githubusercontent.com"))) throw IOException("Untrusted update host")
            val conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 15000
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.setRequestProperty("Accept-Encoding", "identity")
            try {
                when (val status = conn.responseCode) {
                    200 -> return conn
                    404 -> { conn.disconnect(); return null }
                    301, 302, 303, 307, 308 -> {
                        url = URL(url, conn.getHeaderField("Location") ?: throw IOException("Missing redirect"))
                        conn.disconnect()
                    }
                    else -> throw IOException("Update HTTP " + status)
                }
            } catch (e: Exception) {
                conn.disconnect()
                throw e
            }
        }
        throw IOException("Too many redirects")
    }

    private fun readUpdate(): Update? {
        val conn = open("update.json") ?: return null
        try {
            val bytes = conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (out.size() + n > 32768) throw IOException("Update manifest too large")
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
            val data = JSONObject(String(bytes, Charsets.UTF_8))
            if (data.getString("packageName") != APP_ID) throw IOException("Wrong package")
            val code = data.getLong("versionCode")
            val name = data.getString("versionName").take(60)
            val hash = data.getString("sha256").lowercase()
            val size = data.getLong("size")
            if (code <= 0 || size !in 1..MAX_APK || !hash.matches(Regex("[0-9a-f]{64}"))) throw IOException("Invalid manifest")
            return Update(code, name, hash, size, data.optString("notes").take(1500))
        } finally {
            conn.disconnect()
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun downloadApk(activity: FragmentActivity, update: Update, onProgress: (Int) -> Unit): File {
        val dir = File(activity.cacheDir, "redvue-updates").apply { mkdirs() }
        val temp = File(dir, "REDVUE.download")
        val target = File(dir, "REDVUE.apk")
        temp.delete()
        target.delete()
        val conn = open("REDVUE.apk") ?: throw IOException("APK unavailable")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            var percent = -1
            conn.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > update.size || total > MAX_APK) throw IOException("APK size mismatch")
                        output.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        val next = (total * 100 / update.size).toInt()
                        if (next != percent) { percent = next; onProgress(next) }
                    }
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            if (total != update.size || actual != update.hash) throw IOException("APK checksum mismatch")
            val pm = activity.packageManager
            // PackageManager identifies APKs by path, so verify using the .apk suffix.
            if (!temp.renameTo(target)) throw IOException("Cannot prepare APK")
            val candidate = pm.getPackageArchiveInfo(target.absolutePath, PackageManager.GET_SIGNATURES)
                ?: throw IOException("Invalid APK")
            val old = installed(activity)
            val oldSigners = old.signatures?.toSet().orEmpty()
            val newSigners = candidate.signatures?.toSet().orEmpty()
            if (candidate.packageName != activity.packageName || version(candidate) != update.code ||
                version(candidate) <= version(old) || oldSigners.isEmpty() || newSigners != oldSigners) {
                throw IOException("Incompatible APK")
            }
            if (Build.VERSION.SDK_INT >= 24 && (candidate.applicationInfo?.minSdkVersion ?: 0) > Build.VERSION.SDK_INT) {
                throw IOException("Unsupported Fire TV version")
            }
            return target
        } catch (e: Exception) {
            target.delete()
            throw e
        } finally {
            temp.delete()
            conn.disconnect()
        }
    }
}
