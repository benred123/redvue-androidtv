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

class PersonalLiveTvFragment : Fragment() {
    private var player: VideoView? = null
    private var generation = 0
    private data class Channel(val name: String, val uri: String)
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
        var xtream = previous.lastPathSegment == "get.php" &&
            previous.getQueryParameter("username") != null && previous.getQueryParameter("password") != null
        if (xtream) {
            server.setText(previous.buildUpon().clearQuery().fragment(null).path(previous.path.orEmpty().substringBeforeLast("/get.php")).build().toString())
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
                base.buildUpon().appendPath("get.php")
                    .appendQueryParameter("username", username.text.toString())
                    .appendQueryParameter("password", password.text.toString())
                    .appendQueryParameter("type", "m3u_plus")
                    .appendQueryParameter("output", "ts").build().toString()
            } else input.text.toString().trim()
            if (!isWebUrl(source)) {
                status.text = "A valid HTTP or HTTPS playlist URL is required."
                return@setOnClickListener
            }
            fun loadPlaylist(allowHttp: Boolean) {
            val request = ++generation
            list.removeAllViews()
            status.text = "Loading channels…"
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    val channels = withContext(Dispatchers.IO) { readChannels(source, allowHttp) }
                    if (request != generation) return@launch
                    if (channels.isEmpty()) { status.text = "No compatible channels found. HTTP streams require explicit consent."; return@launch }
                    save(source)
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
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { if (request == generation) status.text = "Could not load or save playlist. Check your URL and connection." }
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
            require(connection.responseCode == 200)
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
