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
import android.app.Dialog
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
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
    private var playbackDialog: Dialog? = null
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
        val prefs = context.getSharedPreferences("personal_live_tv", 0)
        val accent = Color.rgb(229, 9, 20)
        val muted = Color.rgb(164, 167, 174)
        fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
        val surface = Color.rgb(22, 22, 26)
        val border = Color.rgb(42, 42, 48)
        fun rounded(color: Int, radius: Int = 8, stroke: Int = Color.TRANSPARENT): GradientDrawable = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
        }
        fun focusBackground(normal: Int = surface): StateListDrawable = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), rounded(Color.rgb(111, 12, 23), 8, accent))
            addState(intArrayOf(android.R.attr.state_selected), rounded(Color.rgb(56, 18, 24), 8, Color.rgb(135, 27, 37)))
            addState(intArrayOf(), rounded(normal, 8))
        }
        fun label(value: String, size: Float, color: Int = Color.WHITE) = TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            includeFontPadding = false
        }
        fun button(value: String) = Button(context).apply {
            text = value
            isAllCaps = false
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setPadding(dp(12), dp(6), dp(12), dp(6))
            minHeight = dp(42)
            minimumHeight = dp(42)
            backgroundTintList = null
            background = focusBackground()
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            stateListAnimator = null
            isFocusable = true
            isFocusableInTouchMode = false
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        fun addRow(parent: LinearLayout, item: View) {
            parent.addView(item, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
        }
        fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun scrollFor(child: LinearLayout) = ScrollView(context).apply {
            isFillViewport = true
            isFocusable = false
            addView(child, FrameLayout.LayoutParams(-1, -2))
        }
        val root = column().apply {
            layoutParams = ViewGroup.LayoutParams(-1, -1)
            setBackgroundColor(Color.rgb(11, 11, 13))
            setPadding(dp(32), dp(20), dp(32), dp(14))
        }
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val title = label("REDVUE", 29f, accent).apply {
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            letterSpacing = 0.04f
        }
        val section = label("LIVE TV", 13f).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.14f
            setPadding(dp(13), dp(7), dp(13), dp(7))
            background = rounded(Color.rgb(30, 30, 34), 5, border)
        }
        val settings = button("Subscription")
        header.addView(title)
        header.addView(section, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(16) })
        header.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        header.addView(settings, LinearLayout.LayoutParams(dp(142), dp(42)))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))
        val status = label("Connect your authorised subscription.", 13f, muted).apply {
            setPadding(0, dp(12), 0, dp(12))
        }
        root.addView(status)
        val savedSource = saved()
        val input = EditText(context).apply {
            hint = "HTTP or HTTPS M3U playlist URL"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            transformationMethod = PasswordTransformationMethod.getInstance()
            setText(savedSource)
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
            transformationMethod = PasswordTransformationMethod.getInstance()
        }
        val previous = Uri.parse(savedSource)
        var xtream = savedSource.isBlank() || (previous.lastPathSegment in listOf("get.php", "player_api.php") &&
            previous.getQueryParameter("username") != null && previous.getQueryParameter("password") != null)
        if (xtream && savedSource.isNotBlank()) {
            server.setText(previous.buildUpon().clearQuery().fragment(null).path(previous.path.orEmpty().substringBeforeLast("/")).build().toString())
            username.setText(previous.getQueryParameter("username"))
            password.setText(previous.getQueryParameter("password"))
            input.setText("")
        }
        val toggle = button("")
        val load = button("Connect & save")
        val clear = button("Remove subscription")
        val setup = column().apply {
            setPadding(dp(20), dp(18), dp(20), dp(20))
            background = rounded(surface, 12, border)
        }
        addRow(setup, label("Your subscription", 25f).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        addRow(setup, label("Connect once. Your account stays on this device.", 14f, muted).apply {
            setPadding(0, dp(5), 0, dp(12))
        })
        addRow(setup, toggle)
        listOf(input, server, username, password).forEach {
            it.setTextColor(Color.WHITE)
            it.setHintTextColor(muted)
            it.textSize = 16f
            it.setPadding(dp(12), dp(10), dp(12), dp(10))
            it.backgroundTintList = null
            it.background = focusBackground(Color.rgb(12, 12, 15))
            addRow(setup, it)
        }
        addRow(setup, load)
        addRow(setup, clear)
        val setupScroll = ScrollView(context).apply {
            isFocusable = false
            addView(setup, FrameLayout.LayoutParams(minOf(dp(560), resources.displayMetrics.widthPixels - dp(80)).coerceAtLeast(dp(200)), -2, Gravity.CENTER_HORIZONTAL))
        }
        root.addView(setupScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        fun refreshMode() {
            toggle.text = if (xtream) "Xtream Codes  •  Switch to M3U" else "M3U playlist  •  Switch to Xtream Codes"
            input.visibility = if (xtream) View.GONE else View.VISIBLE
            server.visibility = if (xtream) View.VISIBLE else View.GONE
            username.visibility = server.visibility
            password.visibility = server.visibility
        }
        toggle.setOnClickListener { xtream = !xtream; refreshMode() }
        refreshMode()

        val categories = column()
        val channels = column()
        val categoryScroll = scrollFor(categories)
        val channelScroll = scrollFor(channels)
        val categoryHeading = label("CATEGORIES", 12f, muted).apply {
            letterSpacing = 0.12f
            setPadding(dp(10), dp(6), 0, dp(14))
        }
        val sidebar = column().apply {
            setPadding(dp(10), dp(10), dp(10), dp(8))
            background = rounded(Color.rgb(16, 16, 19), 10, border)
            addView(categoryHeading)
            addView(categoryScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        val channelHeading = label("Choose a category", 24f).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val channelSubheading = label("Your channels will appear here.", 13f, muted).apply {
            setPadding(0, dp(5), 0, dp(14))
        }
        val channelPane = column().apply {
            setPadding(dp(20), dp(10), 0, 0)
            addView(channelHeading)
            addView(channelSubheading)
            addView(channelScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        val browse = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(sidebar, LinearLayout.LayoutParams(0, -1, 0.30f))
            addView(channelPane, LinearLayout.LayoutParams(0, -1, 0.70f))
            visibility = View.GONE
        }
        root.addView(browse, LinearLayout.LayoutParams(-1, 0, 1f))
        val footer = label("↑ ↓  Browse     •     OK  Select / Watch     •     Back  Return", 12f, muted).apply {
            setPadding(0, dp(10), 0, 0)
            visibility = View.GONE
        }
        root.addView(footer)
        fun showSetup(show: Boolean) {
            setupScroll.visibility = if (show) View.VISIBLE else View.GONE
            browse.visibility = if (show) View.GONE else View.VISIBLE
            footer.visibility = browse.visibility
            settings.text = if (show && categories.childCount + channels.childCount > 0) "Back to TV" else "Subscription"
        }
        settings.setOnClickListener {
            if (setupScroll.visibility != View.VISIBLE) {
                showSetup(true)
                load.requestFocus()
            } else if (categories.childCount + channels.childCount > 0) {
                showSetup(false)
                (categories.getChildAt(0) ?: channels.getChildAt(0))?.requestFocus()
            }
        }
        clear.setOnClickListener {
            generation++
            playbackDialog?.dismiss()
            prefs.edit().clear().apply()
            input.setText(""); server.setText(""); username.setText(""); password.setText("")
            categories.removeAllViews(); channels.removeAllViews()
            sidebar.visibility = View.VISIBLE
            showSetup(true)
            status.text = "Subscription removed."
        }
        fun showError(e: Exception) {
            val message = diagnostic(e)
            status.text = message
            Log.w("RedvueIPTV", message)
        }
        fun play(channel: Channel, selected: View) {
            playbackDialog?.dismiss()
            val dialog = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
            val frame = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }
            val video = VideoView(context).apply { keepScreenOn = true }
            val overlay = column().apply {
                background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                    intArrayOf(Color.argb(235, 8, 8, 10), Color.TRANSPARENT))
                setPadding(dp(32), dp(38), dp(32), dp(25))
                addView(label("REDVUE   •   LIVE TV", 14f, accent).apply {
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    letterSpacing = 0.10f
                })
                addView(label(channel.name, 28f).apply {
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setPadding(0, dp(8), 0, dp(9))
                })
                addView(label("Back to channel catalogue", 13f, muted))
            }
            frame.addView(video, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
            frame.addView(overlay, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            val hideOverlay = Runnable { overlay.visibility = View.GONE }
            fun reveal() {
                overlay.visibility = View.VISIBLE
                overlay.removeCallbacks(hideOverlay)
                overlay.postDelayed(hideOverlay, 3000)
            }
            dialog.setContentView(frame)
            dialog.setCancelable(true)
            dialog.setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP) dialog.dismiss()
                    true
                } else if (keyCode in listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)) {
                    if (event.action == KeyEvent.ACTION_DOWN) reveal()
                    true
                } else false
            }
            dialog.setOnDismissListener {
                overlay.removeCallbacks(hideOverlay)
                video.stopPlayback()
                if (player === video) player = null
                if (playbackDialog === dialog) playbackDialog = null
                if (selected.isAttachedToWindow) selected.requestFocus()
            }
            video.setOnErrorListener { _, what, extra ->
                status.text = "Unable to play this channel (" + what + "/" + extra + ")."
                dialog.dismiss()
                true
            }
            playbackDialog = dialog
            player = video
            dialog.show()
            dialog.window?.apply {
                setLayout(-1, -1)
                addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_FULLSCREEN)
                @Suppress("DEPRECATION")
                decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            }
            reveal()
            video.setVideoURI(Uri.parse(channel.uri))
            video.start()
        }
        fun renderChannels(items: List<Channel>) {
            channels.removeAllViews()
            channelScroll.scrollTo(0, 0)
            status.text = if (items.isEmpty()) "No compatible channels found." else "Subscription connected"
            channelSubheading.text = items.size.toString() + " channels  •  Select to watch"
            items.forEachIndexed { index, channel ->
                val item = LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    isFocusable = true
                    isClickable = true
                    background = focusBackground()
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    minimumHeight = dp(56)
                    contentDescription = channel.name
                }
                val number = label((index + 1).toString().padStart(2, '0'), 13f, muted).apply {
                    gravity = Gravity.CENTER
                }
                val name = label(channel.name, 16f).apply {
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }
                val playIcon = label("▶", 17f, Color.WHITE).apply { gravity = Gravity.CENTER }
                item.addView(number, LinearLayout.LayoutParams(dp(44), dp(36)))
                item.addView(name, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(12) })
                item.addView(playIcon, LinearLayout.LayoutParams(dp(36), dp(36)))
                item.setOnClickListener { play(channel, item) }
                addRow(channels, item)
            }
        }

        fun connect(source: String, useXtream: Boolean, allowHttp: Boolean) {
            val request = ++generation
            categories.removeAllViews(); channels.removeAllViews()
            channelHeading.text = "Connecting…"
            channelSubheading.text = "Loading your channel catalogue"
            status.text = "Connecting…"
            showSetup(false)
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    if (useXtream) {
                        val rows = withContext(Dispatchers.IO) { readCategories(source, allowHttp) }
                        if (request != generation) return@launch
                        if (rows.isEmpty()) throw SourceError("No live TV categories returned.")
                        save(source)
                        prefs.edit().putBoolean("http_consent", allowHttp).apply()
                        sidebar.visibility = View.VISIBLE
                        channelHeading.text = "Select a category"
                        categoryHeading.text = "CATEGORIES  •  " + rows.size
                        channelSubheading.text = "Choose a category to browse channels"
                        status.text = "Subscription connected"
                        var selection = 0
                        val preferred = prefs.getString("last_category", null)
                        var initial: View? = null
                        rows.forEach { category ->
                            val item = button(category.name)
                            item.setOnClickListener {
                                val selectedRequest = ++selection
                                for (i in 0 until categories.childCount) categories.getChildAt(i).isSelected = false
                                item.isSelected = true
                                prefs.edit().putString("last_category", category.id).apply()
                                channels.removeAllViews()
                                channelHeading.text = category.name
                                status.text = "Loading channels…"
                                channelSubheading.text = "Loading channels…"
                                viewLifecycleOwner.lifecycleScope.launch {
                                    try {
                                        val results = withContext(Dispatchers.IO) {
                                            readXtreamChannels(source, category.id, allowHttp)
                                        }
                                        if (request != generation || selectedRequest != selection) return@launch
                                        renderChannels(results)
                                        if (browse.visibility == View.VISIBLE && item.hasFocus()) {
                                            channels.getChildAt(0)?.requestFocus()
                                        }
                                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                    catch (e: Exception) {
                                        if (request == generation && selectedRequest == selection) showError(e)
                                    }
                                }
                            }
                            addRow(categories, item)
                            if (category.id == preferred) initial = item
                        }
                        showSetup(false)
                        val first = initial ?: categories.getChildAt(0)
                        first?.requestFocus()
                        first?.performClick()
                    } else {
                        val rows = withContext(Dispatchers.IO) { readChannels(source, allowHttp) }
                        if (request != generation) return@launch
                        if (rows.isEmpty()) throw SourceError("No compatible channels found.")
                        save(source)
                        prefs.edit().putBoolean("http_consent", allowHttp).apply()
                        sidebar.visibility = View.GONE
                        channelHeading.text = "All channels"
                        renderChannels(rows)
                        showSetup(false)
                        channels.getChildAt(0)?.requestFocus()
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) {
                    if (request == generation) {
                        showSetup(true)
                        showError(e)
                    }
                }
            }
        }
        load.setOnClickListener {
            val source = if (xtream) {
                val base = Uri.parse(server.text.toString().trim().trimEnd('/'))
                if (!isWebUrl(base.toString()) || base.query != null || base.fragment != null ||
                    username.text.isNullOrBlank() || password.text.isNullOrBlank()) {
                    status.text = "Enter a server URL, username and password."
                    return@setOnClickListener
                }
                base.buildUpon().appendPath("player_api.php")
                    .appendQueryParameter("username", username.text.toString())
                    .appendQueryParameter("password", password.text.toString()).build().toString()
            } else input.text.toString().trim()
            if (!isWebUrl(source)) {
                status.text = "A valid HTTP or HTTPS URL is required."
                return@setOnClickListener
            }
            val useXtream = xtream
            AlertDialog.Builder(context)
                .setTitle("Connection security")
                .setMessage("HTTPS is recommended. HTTP may transmit your subscription credentials without encryption. Only use trusted, authorised sources.")
                .setPositiveButton("Allow HTTP") { _, _ -> connect(source, useXtream, true) }
                .setNegativeButton("HTTPS only") { _, _ ->
                    if (Uri.parse(source).scheme.equals("https", true)) connect(source, useXtream, false)
                    else status.text = "HTTP connection cancelled."
                }
                .setNeutralButton("Cancel", null)
                .show()
        }
        if (savedSource.isNotBlank() && prefs.contains("http_consent") && isWebUrl(savedSource)) {
            val allow = prefs.getBoolean("http_consent", false)
            val source = if (xtream && previous.lastPathSegment == "get.php") previous.buildUpon()
                .path(previous.path.orEmpty().substringBeforeLast("/") + "/player_api.php")
                .clearQuery().appendQueryParameter("username", previous.getQueryParameter("username"))
                .appendQueryParameter("password", previous.getQueryParameter("password")).build().toString() else savedSource
            showSetup(false)
            channelHeading.text = "Connecting…"
            channelSubheading.text = "Loading your channel catalogue"
            root.post {
                if (view === root) connect(source, xtream, allow)
            }
        } else load.requestFocus()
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
        playbackDialog?.dismiss()
        super.onStop()
    }
    override fun onDestroyView() {
        generation++
        playbackDialog?.dismiss()
        playbackDialog = null
        player?.stopPlayback()
        player = null
        super.onDestroyView()
    }
}
