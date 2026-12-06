package org.jellyfin.androidtv.ui.personal

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.VideoView
import android.net.Uri
import android.graphics.Color
import android.text.InputType
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL
import java.net.HttpURLConnection
import android.app.AlertDialog
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.util.Base64
import android.util.Log
import org.json.JSONObject
import org.json.JSONArray
import java.io.IOException

class PersonalLiveTvFragment : Fragment() {
    private var player: VideoView? = null
    private var generation = 0
    private data class Channel(val name: String, val uri: String)
    private data class Category(val id: String, val name: String)
    private class SourceError(message: String) : IOException(message)
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "redvue_personal_playlist"
        return (store.getKey(alias, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    private fun save(value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encoded = Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        requireContext().getSharedPreferences("personal_live_tv", 0).edit().putString("playlist", encoded).apply()
    }
    private fun saved(): String = runCatching {
        val encoded = requireContext().getSharedPreferences("personal_live_tv", 0).getString("playlist", null) ?: return ""
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
    }.getOrDefault("")

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(9, 9, 9))
            setPadding(32, 16, 32, 16)
        }
        val title = TextView(context).apply { text = "REDVUE • Personal Live TV"; textSize = 24f; setTextColor(Color.WHITE) }
        val input = EditText(context).apply {
            hint = "HTTP or HTTPS M3U playlist URL"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            setText(saved())
        }
        val server = EditText(context).apply {
            hint = "HTTP or HTTPS server URL"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
        }
        val username = EditText(context).apply {
            hint = "Username"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine(true)
        }
        val password = EditText(context).apply {
            hint = "Password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        val previous = Uri.parse(saved())
        var xtream = previous.lastPathSegment in listOf("get.php", "player_api.php") &&
            previous.getQueryParameter("username") != null && previous.getQueryParameter("password") != null
        if (xtream) {
            server.setText(previous.buildUpon().clearQuery().fragment(null).path(previous.path.orEmpty().substringBeforeLast("/")).build().toString())
            username.setText(previous.getQueryParameter("username"))
            password.setText(previous.getQueryParameter("password"))
            input.setText("")
        }
        val toggle = Button(context)
        val fields = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(input); addView(server); addView(username); addView(password)
        }
        fun refreshMode() {
            toggle.text = if (xtream) "Xtream Codes • Switch to M3U" else "M3U Playlist • Switch to Xtream Codes"
            input.visibility = if (xtream) View.GONE else View.VISIBLE
            server.visibility = if (xtream) View.VISIBLE else View.GONE
            username.visibility = server.visibility
            password.visibility = server.visibility
        }
        toggle.setOnClickListener { xtream = !xtream; refreshMode() }
        refreshMode()
        val status = TextView(context).apply { setTextColor(Color.WHITE); text = "Add your authorised subscription." }
        val load = Button(context).apply { text = "Load channels & save" }
        val clear = Button(context).apply { text = "Remove subscription" }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(context).apply { addView(list) }
        root.addView(title)
        root.addView(toggle)
        root.addView(ScrollView(context).apply { addView(fields) }, LinearLayout.LayoutParams(-1, -2))
        root.addView(load)
        root.addView(clear)
        root.addView(status)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        fun stopPlayback() {
            player?.stopPlayback()
            player?.let { root.removeView(it) }
            player = null
            scroll.visibility = View.VISIBLE
            fields.visibility = View.VISIBLE
            toggle.visibility = View.VISIBLE
            load.visibility = View.VISIBLE
            clear.visibility = View.VISIBLE
        }
        val stop = Button(context).apply { text = "Stop playback"; visibility = View.GONE }
        root.addView(stop)
        stop.setOnClickListener { stopPlayback(); stop.visibility = View.GONE; load.requestFocus() }
        clear.setOnClickListener {
            generation++
            stopPlayback()
            requireContext().getSharedPreferences("personal_live_tv", 0).edit().clear().apply()
            input.setText(""); server.setText(""); username.setText(""); password.setText(""); list.removeAllViews(); status.text = "Subscription removed."
        }
        load.setOnClickListener {
            val source = if (xtream) {
                val base = Uri.parse(server.text.toString().trim().trimEnd('/'))
                if (!isWebUrl(base.toString()) || base.host.isNullOrBlank() ||
                    base.userInfo != null || base.query != null || base.fragment != null ||
                    username.text.isNullOrBlank() || password.text.isNullOrBlank()) {
                    status.text = "Enter an HTTP or HTTPS server URL, username and password."
                    return@setOnClickListener
                }
                base.buildUpon().appendPath("player_api.php")
                    .appendQueryParameter("username", username.text.toString())
                    .appendQueryParameter("password", password.text.toString())
                    .build().toString()
            } else input.text.toString().trim()
            if (!isWebUrl(source)) {
                status.text = "A valid HTTP or HTTPS playlist URL is required."
                return@setOnClickListener
            }
            val useXtream = xtream
            fun loadPlaylist(allowHttp: Boolean) {
            val request = ++generation
            list.removeAllViews()
            status.text = "Loading channels…"
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    fun renderChannels(channels: List<Channel>) {
                    if (channels.isEmpty()) { status.text = "No compatible channels found. HTTP streams require explicit consent."; return }
                    status.text = "${channels.size} channels"
                    channels.forEach { channel ->
                        list.addView(Button(context).apply {
                            text = channel.name
                            setOnClickListener {
                                stopPlayback()
                                val video = VideoView(context)
                                player = video
                                scroll.visibility = View.GONE
                                fields.visibility = View.GONE
                                toggle.visibility = View.GONE
                                load.visibility = View.GONE
                                clear.visibility = View.GONE
                                root.addView(video,  root.childCount - 1, LinearLayout.LayoutParams(-1, 0, 1f))
                                stop.visibility = View.VISIBLE
                                status.text = channel.name
                                video.setOnErrorListener { _, _, _ ->
                                    status.text = "Unable to play this channel."
                                    stopPlayback(); stop.visibility = View.GONE
                                    true
                                }
                                video.setVideoURI(Uri.parse(channel.uri))
                                video.start()
                                stop.requestFocus()
                            }
                        })
                    }
                    list.getChildAt(0)?.requestFocus()
                    }
                    if (useXtream) {
                        status.text = "Checking account and loading categories…"
                        val categories = withContext(Dispatchers.IO) { readCategories(source, allowHttp) }
                        if (request != generation) return@launch
                        if (categories.isEmpty()) throw SourceError("No live TV categories returned.")
                        save(source)
                        fun showCategories() {
                            list.removeAllViews()
                            status.text = "Select a category (" + categories.size + ")"
                            categories.forEach { category ->
                                list.addView(Button(context).apply {
                                    text = category.name
                                    setOnClickListener {
                                        list.removeAllViews()
                                        status.text = "Loading " + category.name + "…"
                                        viewLifecycleOwner.lifecycleScope.launch {
                                            try {
                                                val channels = withContext(Dispatchers.IO) {
                                                    readXtreamChannels(source, category.id, allowHttp)
                                                }
                                                if (request != generation) return@launch
                                                list.addView(Button(context).apply {
                                                    text = "Back to categories"
                                                    setOnClickListener { showCategories() }
                                                })
                                                renderChannels(channels)
                                            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                            catch (e: Exception) {
                                                if (request == generation) {
                                                    showCategories()
                                                    status.text = diagnostic(e)
                                                }
                                                Log.w("RedvueIPTV", diagnostic(e))
                                            }
                                        }
                                    }
                                })
                            }
                            list.getChildAt(0)?.requestFocus()
                        }
                        showCategories()
                    } else {
                        val channels = withContext(Dispatchers.IO) { readChannels(source, allowHttp) }
                        if (request != generation) return@launch
                        if (channels.isNotEmpty()) save(source)
                        renderChannels(channels)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) {
                    if (request == generation) status.text = diagnostic(e)
                    Log.w("RedvueIPTV", diagnostic(e))
                }
            }
            }
            AlertDialog.Builder(context)
                .setTitle("Connection security")
                .setMessage("HTTPS is recommended. Allowing HTTP means playlist requests and stream URLs may transmit credentials without encryption. Only use trusted, authorised sources.")
                .setPositiveButton("Allow HTTP") { _, _ -> loadPlaylist(true) }
                .setNegativeButton("HTTPS only") { _, _ ->
                    if (Uri.parse(source).scheme.equals("https", true)) loadPlaylist(false)
                    else status.text = "HTTP connection cancelled."
                }
                .setNeutralButton("Cancel", null)
                .show()
        }
        load.requestFocus()
        return root
    }

    private fun isWebUrl(value: String): Boolean {
        val uri = Uri.parse(value)
        return (uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) &&
            !uri.host.isNullOrBlank() && uri.userInfo == null
    }

    private fun readChannels(source: String, allowHttp: Boolean): List<Channel> {
        val connection = URL(source).openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 15000
        connection.instanceFollowRedirects = false
        try {
            if (connection.responseCode != 200) throw SourceError("Playlist HTTP " + connection.responseCode)
            return connection.inputStream.bufferedReader().use { reader ->
                val channels = mutableListOf<Channel>()
                var name: String? = null
                var count = 0
                while (count++ < 30000 && channels.size < 1000) {
                    val line = reader.readLine()?.trim() ?: break
                    if (line.startsWith("#EXTINF:", true)) name = line.substringAfterLast(',').take(160)
                    else if (line.isNotEmpty() && !line.startsWith("#")) {
                        if (name != null && isWebUrl(line) && (allowHttp || Uri.parse(line).scheme.equals("https", true))) channels.add(Channel(name, line))
                        name = null
                    }
                }
                channels
            }
        } finally { connection.disconnect() }
    }

    private fun diagnostic(e: Exception): String = when (e) {
        is SourceError -> e.message ?: "Source error."
        is java.net.UnknownHostException -> "DNS lookup failed."
        is java.net.SocketTimeoutException -> "Connection timed out."
        is javax.net.ssl.SSLException -> "TLS connection failed."
        is java.net.ConnectException -> "Could not connect to server."
        is org.json.JSONException -> "Server returned invalid JSON."
        is SecurityException -> "Connection blocked by security policy."
        else -> if (e.message?.contains("cleartext", ignoreCase = true) == true)
            "HTTP blocked by Android network policy." else "Request failed (" + e.javaClass.simpleName + ")."
    }

    private fun api(source: String, action: String?, category: String?, allowHttp: Boolean): String {
        val builder = Uri.parse(source).buildUpon()
        if (action != null) builder.appendQueryParameter("action", action)
        if (category != null) builder.appendQueryParameter("category_id", category)
        val uri = builder.build()
        if (!allowHttp && !uri.scheme.equals("https", true)) throw SourceError("HTTP requires consent.")
        val connection = URL(uri.toString()).openConnection() as HttpURLConnection
        connection.connectTimeout = 20000
        connection.readTimeout = 30000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "application/json")
        val stage = action ?: "Authentication"
        try {
            val code = connection.responseCode
            if (code != 200) throw SourceError(stage + " HTTP " + code)
            return connection.inputStream.bufferedReader().use { reader ->
                val result = StringBuilder()
                val buffer = CharArray(8192)
                while (true) {
                    val n = reader.read(buffer)
                    if (n < 0) break
                    if (result.length + n > 8_000_000) throw SourceError(stage + " response too large.")
                    result.append(buffer, 0, n)
                }
                result.toString()
            }
        } finally { connection.disconnect() }
    }

    private fun readCategories(source: String, allowHttp: Boolean): List<Category> {
        val account = JSONObject(api(source, null, null, allowHttp)).optJSONObject("user_info")
            ?: throw SourceError("Authentication response missing user information.")
        if (account.optString("auth") !in listOf("1", "true")) throw SourceError("Account authentication rejected.")
        val state = account.optString("status")
        if (state.isNotEmpty() && !state.equals("Active", true)) throw SourceError("Account is not active.")
        val rows = JSONArray(api(source, "get_live_categories", null, allowHttp))
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = row.optString("category_id")
            if (id.isBlank()) null else Category(id, row.optString("category_name", id).take(160))
        }
    }

    private fun readXtreamChannels(source: String, category: String, allowHttp: Boolean): List<Channel> {
        val uri = Uri.parse(source)
        val base = uri.buildUpon().clearQuery().path(uri.path.orEmpty().substringBeforeLast("/")).build()
        val user = uri.getQueryParameter("username") ?: throw SourceError("Username missing.")
        val pass = uri.getQueryParameter("password") ?: throw SourceError("Password missing.")
        val rows = JSONArray(api(source, "get_live_streams", category, allowHttp))
        return (0 until minOf(rows.length(), 1000)).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = row.optString("stream_id")
            if (id.isBlank()) null else Channel(row.optString("name", id).take(160),
                base.buildUpon().appendPath("live").appendPath(user).appendPath(pass).appendPath(id + ".ts").build().toString())
        }
    }

    override fun onStop() {
        player?.pause()
        super.onStop()
    }
    override fun onDestroyView() {
        generation++
        player?.stopPlayback()
        player = null
        super.onDestroyView()
    }
}
