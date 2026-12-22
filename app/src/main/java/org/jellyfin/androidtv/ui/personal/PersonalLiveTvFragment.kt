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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.ImageView
import android.widget.ProgressBar
import android.content.res.ColorStateList
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import android.widget.Toast
import android.util.LruCache
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import android.text.InputType
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL
import java.net.HttpURLConnection
import android.app.AlertDialog
import androidx.activity.OnBackPressedCallback
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.view.KeyEvent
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
    private var releasePreview: (() -> Unit)? = null
    private var generation = 0
    private data class Channel(val name: String, val uri: String, val logo: String? = null)
    private val logoCache = LruCache<String, Bitmap>(96)
    private val logoSlots = Semaphore(3)
    private data class Category(val id: String, val name: String)
    // A refreshed catalogue is fetched and checked before the existing browse UI is replaced.
    private data class CatalogueSnapshot(
        val categories: List<Category>? = null,
        val channels: List<Channel>? = null,
        val categoryId: String? = null,
    )
    private data class Programme(val title: String, val start: Long, val end: Long)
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
    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }
    private fun decrypt(encoded: String): String {
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        return String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
    }
    private fun save(value: String) {
        requireContext().getSharedPreferences("personal_live_tv", 0).edit().putString("playlist", encrypt(value)).apply()
    }
    private fun saved(): String = runCatching {
        val encoded = requireContext().getSharedPreferences("personal_live_tv", 0).getString("playlist", null) ?: return ""
        decrypt(encoded)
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
        val refreshButton = button("↻  Refresh").apply {
            id = View.generateViewId()
            isEnabled = false
            visibility = View.GONE
        }
        val settings = button("⚙  Playlist settings").apply { id = View.generateViewId() }
        refreshButton.nextFocusRightId = settings.id
        settings.nextFocusLeftId = refreshButton.id
        header.addView(title)
        header.addView(section, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(16) })
        header.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        header.addView(refreshButton, LinearLayout.LayoutParams(dp(134), dp(42)).apply { rightMargin = dp(8) })
        header.addView(settings, LinearLayout.LayoutParams(dp(184), dp(42)))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))
        val status = label("Connect your authorised subscription.", 13f, muted).apply {
            setPadding(0, dp(12), 0, dp(12))
        }
        val lastRefreshLabel = label("", 12f, muted).apply { visibility = View.GONE }
        val statusLine = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(status, LinearLayout.LayoutParams(0, -2, 1f))
            addView(lastRefreshLabel)
        }
        root.addView(statusLine)
        fun markCatalogueUpdated() {
            lastRefreshLabel.text = "Updated " + android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date())
            lastRefreshLabel.visibility = View.VISIBLE
            refreshButton.text = "↻  Refresh"
            refreshButton.isEnabled = true
        }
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
        // Keep D-pad movement inside each list rather than letting ScrollView page-scroll.
        listOf(categories, channels).forEach {
            it.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            it.isFocusable = false
        }
        listOf(categoryScroll, channelScroll).forEach {
            it.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            it.isFocusable = false
            it.isFocusableInTouchMode = false
        }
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
            setPadding(dp(14), dp(10), 0, 0)
            addView(channelHeading)
            addView(channelSubheading)
            addView(channelScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        val previewTitle = label("LIVE PREVIEW", 12f, muted).apply {
            letterSpacing = 0.12f
            setPadding(0, dp(2), 0, dp(6))
        }
        val previewSlot = FrameLayout(context).apply {
            background = rounded(Color.rgb(5, 5, 7), 8, border)
        }
        val previewPlaceholder = label("Select a channel to preview", 14f, muted).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), 0)
        }
        previewSlot.addView(previewPlaceholder, FrameLayout.LayoutParams(-1, -1))
        // Let the preview use the height left over after the complete EPG
        // and controls have been measured. The player is aspect-fitted below.
        val previewName = label("Choose a channel", 18f).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(0, dp(6), 0, 0)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val previewHint = label("Press OK to start a live preview.", 12f, muted).apply {
            setPadding(0, dp(2), 0, dp(4))
            maxLines = 2
        }
        val nowTitle = label("", 15f).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val nowTime = label("", 11f, muted).apply {
            maxLines = 1
            gravity = Gravity.END
        }
        val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(accent)
            progressBackgroundTintList = ColorStateList.valueOf(border)
            isFocusable = false
            visibility = View.GONE
        }
        val nextTitle = label("", 13f).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val nextTime = label("", 11f, muted).apply {
            maxLines = 1
            gravity = Gravity.END
        }
        fun programmeRow(titleView: TextView, timeView: TextView) = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(titleView, LinearLayout.LayoutParams(0, -2, 1f))
            addView(timeView, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) })
        }
        val nextRow = programmeRow(nextTitle, nextTime)
        val guidePanel = column().apply {
            setPadding(dp(9), dp(6), dp(9), dp(6))
            background = rounded(Color.rgb(25, 25, 29), 6, border)
            addView(label("NOW & NEXT", 10f, accent).apply {
                letterSpacing = 0.12f
                setPadding(0, 0, 0, dp(4))
            })
            addView(programmeRow(nowTitle, nowTime))
            addView(progress, LinearLayout.LayoutParams(-1, dp(8)).apply {
                topMargin = dp(3)
                bottomMargin = dp(3)
            })
            addView(nextRow)
            visibility = View.GONE
        }
        fun showGuideMessage(message: String) {
            guidePanel.visibility = View.VISIBLE
            nowTitle.text = message
            nowTime.visibility = View.GONE
            progress.visibility = View.GONE
            nextRow.visibility = View.GONE
        }
        fun formatProgrammeTime(start: Long, end: Long): String {
            val format = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
            return format.format(java.util.Date(start * 1000)) + " – " + format.format(java.util.Date(end * 1000))
        }
        fun renderGuide(programmes: List<Programme>) {
            val now = System.currentTimeMillis() / 1000
            val current = programmes.firstOrNull { it.start <= now && now < it.end }
            val next = programmes.firstOrNull { it.start >= (current?.end ?: now + 1) }
            if (current == null && next == null) {
                showGuideMessage("No programme information")
                return
            }
            guidePanel.visibility = View.VISIBLE
            nowTitle.text = if (current != null) current.title else "No current listing"
            nowTime.visibility = if (current != null) View.VISIBLE else View.GONE
            progress.visibility = nowTime.visibility
            if (current != null) {
                nowTime.text = formatProgrammeTime(current.start, current.end)
                progress.progress = (((now - current.start).toDouble() / (current.end - current.start)) * 1000).toInt().coerceIn(0, 1000)
            }
            nextRow.visibility = if (next != null) View.VISIBLE else View.GONE
            if (next != null) {
                nextTitle.text = "Next  •  " + next.title
                nextTime.text = formatProgrammeTime(next.start, next.end)
            }
        }
        val watch = button("Watch full screen  ›").apply {
            isEnabled = false
            minHeight = dp(34)
            minimumHeight = dp(34)
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        val previewPane = column().apply {
            setPadding(dp(14), dp(8), dp(12), dp(8))
            background = rounded(Color.rgb(16, 16, 19), 10, border)
            addView(previewTitle)
            addView(previewSlot, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(previewName)
            addView(previewHint)
            addView(guidePanel, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
            addView(watch, LinearLayout.LayoutParams(-1, -2))
        }
        val browse = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(sidebar, LinearLayout.LayoutParams(0, -1, 0.25f))
            addView(channelPane, LinearLayout.LayoutParams(0, -1, 0.33f).apply { rightMargin = dp(14) })
            addView(previewPane, LinearLayout.LayoutParams(0, -1, 0.42f))
            visibility = View.GONE
        }
        root.addView(browse, LinearLayout.LayoutParams(-1, 0, 1f))
        val footer = label("↑ ↓  Browse     •     OK  Preview / Full screen     •     Hold OK / Menu  Options     •     Back  Return", 12f, muted).apply {
            setPadding(0, dp(10), 0, 0)
            visibility = View.GONE
        }
        root.addView(footer)

        val settingsPanel = column().apply {
            setPadding(dp(24), dp(18), dp(24), dp(18))
            background = rounded(surface, 12, border)
        }
        val settingsScroll = ScrollView(context).apply {
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            visibility = View.GONE
            addView(settingsPanel, FrameLayout.LayoutParams(
                minOf(dp(620), resources.displayMetrics.widthPixels - dp(80)).coerceAtLeast(dp(200)),
                -2, Gravity.CENTER_HORIZONTAL))
        }
        root.addView(settingsScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        var lastCategoryFocus: View? = null
        var lastChannelFocus: View? = null
        fun preferredRow(list: LinearLayout, remembered: View?): View? {
            if (remembered != null && remembered.parent === list && remembered.isShown) return remembered
            return (0 until list.childCount).map { list.getChildAt(it) }.firstOrNull { it.isSelected }
                ?: list.getChildAt(0)
        }
        fun keepVisible(row: View, list: LinearLayout, scroll: ScrollView) {
            if (row.parent !== list || !row.hasFocus()) return
            val bounds = android.graphics.Rect()
            row.getDrawingRect(bounds)
            scroll.offsetDescendantRectToMyCoords(row, bounds)
            val top = scroll.scrollY + scroll.paddingTop
            val bottom = scroll.scrollY + scroll.height - scroll.paddingBottom
            val delta = when {
                bounds.top < top -> bounds.top - top
                bounds.bottom > bottom -> bounds.bottom - bottom
                else -> 0
            }
            if (delta != 0) scroll.scrollBy(0, delta)
        }
        fun wireRowNavigation(row: View, list: LinearLayout, scroll: ScrollView, scrollingTitle: TextView? = null) {
            row.id = View.generateViewId()
            row.isFocusable = true
            row.isFocusableInTouchMode = false
            // Only the focused channel title may marquee; the playing/selected row
            // and other visible rows keep their normal, static ellipsis.
            val startMarquee = Runnable {
                if (row.hasFocus() && row.isShown && row.isAttachedToWindow) {
                    scrollingTitle?.ellipsize = android.text.TextUtils.TruncateAt.MARQUEE
                    scrollingTitle?.isSelected = true
                }
            }
            fun resetMarquee() {
                scrollingTitle?.removeCallbacks(startMarquee)
                scrollingTitle?.isSelected = false
                scrollingTitle?.ellipsize = android.text.TextUtils.TruncateAt.END
                scrollingTitle?.scrollTo(0, 0)
            }
            row.setOnFocusChangeListener { _, focused ->
                resetMarquee()
                if (focused) {
                    if (list === categories) lastCategoryFocus = row else lastChannelFocus = row
                    row.post { keepVisible(row, list, scroll) }
                    scrollingTitle?.postDelayed(startMarquee, 850L)
                }
            }
            if (scrollingTitle != null) {
                row.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        if (v.hasFocus()) scrollingTitle.postDelayed(startMarquee, 850L)
                    }
                    override fun onViewDetachedFromWindow(v: View) {
                        resetMarquee()
                    }
                })
                if (row.hasFocus()) scrollingTitle.postDelayed(startMarquee, 850L)
            }
            row.setOnKeyListener { _, key, event ->
                if (key == KeyEvent.KEYCODE_MENU && row.isLongClickable) {
                    if (event.action == KeyEvent.ACTION_UP) row.performLongClick()
                    return@setOnKeyListener true
                }
                val handled = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN ||
                    key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT
                if (!handled) {
                    false
                } else {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        val index = list.indexOfChild(row)
                        val next = when (key) {
                            KeyEvent.KEYCODE_DPAD_UP -> if (index > 0) list.getChildAt(index - 1) else if (refreshButton.isEnabled && refreshButton.isShown) refreshButton else settings
                            KeyEvent.KEYCODE_DPAD_DOWN -> if (index + 1 < list.childCount) list.getChildAt(index + 1) else row
                            KeyEvent.KEYCODE_DPAD_LEFT -> if (list === channels && sidebar.isShown)
                                preferredRow(categories, lastCategoryFocus) else row
                            KeyEvent.KEYCODE_DPAD_RIGHT -> if (list === categories)
                                preferredRow(channels, lastChannelFocus) else if (watch.isEnabled) watch else row
                            else -> row
                        }
                        next?.requestFocus()
                    }
                    true
                }
            }
        }
        fun showSetup(show: Boolean) {
            if (show) releasePreview?.invoke()
            settingsScroll.visibility = View.GONE
            setupScroll.visibility = if (show) View.VISIBLE else View.GONE
            browse.visibility = if (show) View.GONE else View.VISIBLE
            footer.visibility = browse.visibility
            refreshButton.visibility = browse.visibility
            lastRefreshLabel.visibility = if (!show && lastRefreshLabel.text.isNotBlank()) View.VISIBLE else View.GONE
            settings.text = if (show && categories.childCount + channels.childCount > 0) "Back to TV" else "⚙  Playlist settings"
        }
        settings.setOnKeyListener { _, key, event ->
            if (key == KeyEvent.KEYCODE_DPAD_DOWN && browse.isShown) {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    (preferredRow(categories, lastCategoryFocus)?.takeIf { sidebar.isShown }
                        ?: preferredRow(channels, lastChannelFocus))?.requestFocus()
                }
                true
            } else false
        }
        refreshButton.setOnKeyListener { _, key, event ->
            if (key == KeyEvent.KEYCODE_DPAD_DOWN && browse.isShown) {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    (preferredRow(categories, lastCategoryFocus)?.takeIf { sidebar.isShown }
                        ?: preferredRow(channels, lastChannelFocus))?.requestFocus()
                }
                true
            } else false
        }
        watch.setOnKeyListener { _, key, event ->
            if (key == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (event.action == KeyEvent.ACTION_DOWN) preferredRow(channels, lastChannelFocus)?.requestFocus()
                true
            } else false
        }
        fun showError(e: Exception) {
            val message = diagnostic(e)
            status.text = message
            Log.w("RedvueIPTV", message)
        }
        // Keep the video attached to one window while resizing between preview and full screen.
        var currentChannel: Channel? = null
        var selectedRow: View? = null
        var playerFrame: FrameLayout? = null
        var fullScreen = false
        var oldSystemUi = 0
        val screenLocation = IntArray(2)
        val slotLocation = IntArray(2)
        val decor = requireActivity().window.decorView as FrameLayout
        val overlay = column().apply {
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(Color.argb(235, 8, 8, 10), Color.TRANSPARENT))
            setPadding(dp(32), dp(38), dp(32), dp(25))
            addView(label("REDVUE   •   LIVE TV", 14f, accent).apply {
                letterSpacing = 0.10f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
        }
        val overlayName = label("", 28f).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(0, dp(8), 0, dp(9))
        }
        overlay.addView(overlayName)
        val overlayStatus = label("", 14f, muted).apply { setPadding(0, 0, 0, dp(6)) }
        overlay.addView(overlayStatus)
        overlay.addView(label("↑ ↓  Change channel   •   OK  Info   •   Back  Live preview", 13f, muted))
        overlay.visibility = View.GONE
        val hideOverlay = Runnable { overlay.visibility = View.GONE }
        fun reveal() {
            overlay.visibility = View.VISIBLE
            overlay.removeCallbacks(hideOverlay)
            overlay.postDelayed(hideOverlay, 3000)
        }
        fun placePlayer() {
            val frame = playerFrame ?: return
            if (fullScreen) {
                frame.layoutParams = FrameLayout.LayoutParams(-1, -1, Gravity.TOP or Gravity.LEFT)
            } else if (previewSlot.isShown && previewSlot.width > 0 && previewSlot.height > 0) {
                decor.getLocationOnScreen(screenLocation)
                previewSlot.getLocationOnScreen(slotLocation)
                val width = minOf(previewSlot.width, previewSlot.height * 16 / 9).coerceAtLeast(1)
                val height = minOf(previewSlot.height, width * 9 / 16).coerceAtLeast(1)
                val left = slotLocation[0] - screenLocation[0] + (previewSlot.width - width) / 2
                val top = slotLocation[1] - screenLocation[1] + (previewSlot.height - height) / 2
                val existing = frame.layoutParams as? FrameLayout.LayoutParams
                if (existing == null || existing.width != width || existing.height != height ||
                    existing.leftMargin != left || existing.topMargin != top) {
                    frame.layoutParams = FrameLayout.LayoutParams(width, height, Gravity.TOP or Gravity.LEFT).apply {
                        leftMargin = left
                        topMargin = top
                    }
                }
            }
        }
        fun returnFocus() {
            val row = selectedRow
            if (row != null && row.isAttachedToWindow && row.isShown) row.requestFocus()
            else if (watch.isEnabled && watch.isShown) watch.requestFocus()
            else (channels.getChildAt(0) ?: categories.getChildAt(0))?.requestFocus()
        }
        fun leaveFullScreen() {
            if (!fullScreen) return
            fullScreen = false
            overlay.removeCallbacks(hideOverlay)
            overlay.visibility = View.GONE
            @Suppress("DEPRECATION")
            decor.systemUiVisibility = oldSystemUi
            playerFrame?.isFocusable = false
            placePlayer()
            returnFocus()
        }
        val back = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                isEnabled = false
                leaveFullScreen()
            }
        }
        fun enterFullScreen() {
            val frame = playerFrame ?: return
            if (fullScreen) return
            fullScreen = true
            @Suppress("DEPRECATION")
            oldSystemUi = decor.systemUiVisibility
            @Suppress("DEPRECATION")
            decor.systemUiVisibility = oldSystemUi or View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            frame.isFocusable = true
            back.isEnabled = true
            placePlayer()
            frame.requestFocus()
            reveal()
        }
        val positionListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placePlayer() }
        previewSlot.addOnLayoutChangeListener(positionListener)
        decor.addOnLayoutChangeListener(positionListener)
        var guideSource: String? = null
        var guideAllowsHttp = false
        var guideJob: Job? = null
        fun loadGuide(channel: Channel) {
            guideJob?.cancel()
            val source = guideSource
            val streamId = Uri.parse(channel.uri).lastPathSegment?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
            if (source == null || streamId == null) {
                showGuideMessage("Programme guide unavailable")
                return
            }
            val allowHttp = guideAllowsHttp
            showGuideMessage("Loading programme guide…")
            guideJob = viewLifecycleOwner.lifecycleScope.launch {
                while (isActive && currentChannel?.uri == channel.uri) {
                    val programmes = try {
                        withContext(Dispatchers.IO) { readShortEpg(source, streamId, allowHttp) }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                    if (!isActive || currentChannel?.uri != channel.uri) break
                    renderGuide(programmes)
                    // Refresh the bar and roll over to the next listing without
                    // restarting video; fetch fresh listings every five minutes.
                    repeat(10) {
                        delay(30_000)
                        if (isActive && currentChannel?.uri == channel.uri) renderGuide(programmes)
                    }
                }
            }
        }
        fun stopPreview() {
            guideJob?.cancel()
            guideJob = null
            guidePanel.visibility = View.GONE
            back.isEnabled = false
            leaveFullScreen()
            overlay.removeCallbacks(hideOverlay)
            overlay.visibility = View.GONE
            player?.stopPlayback()
            player = null
            (overlay.parent as? ViewGroup)?.removeView(overlay)
            playerFrame?.let { decor.removeView(it) }
            playerFrame = null
            selectedRow?.isSelected = false
            selectedRow = null
            currentChannel = null
            watch.isEnabled = false
            previewName.text = "Choose a channel"
            previewHint.text = "Press OK to start a live preview."
            previewPlaceholder.text = "Select a channel to preview"
        }
        releasePreview = { stopPreview() }
        // Register with the fragment view lifecycle after the view has been attached.
        root.post {
            if (view === root) requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, back)
        }
        watch.setOnClickListener { enterFullScreen() }
        // Replace only the video when tuning a different channel. The window,
        // full-screen focus, overlay and immersive flags stay in place.
        fun tune(channel: Channel, selected: View, frame: FrameLayout) {
            guideJob?.cancel()
            guideJob = null
            val previousVideo = player
            player = null
            previousVideo?.stopPlayback()
            previousVideo?.let { frame.removeView(it) }
            selectedRow?.isSelected = false
            currentChannel = channel
            selectedRow = selected
            selected.isSelected = true
            previewName.text = channel.name
            previewHint.text = "Connecting to live stream…"
            overlayName.text = channel.name
            val number = channels.indexOfChild(selected)
            overlayStatus.text = if (number >= 0) "Channel " + (number + 1) + "  •  Connecting…" else "Connecting…"
            val video = VideoView(context).apply {
                keepScreenOn = true
                isFocusable = false
                isFocusableInTouchMode = false
            }
            frame.addView(video, 0, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
            fun playbackFailed(message: String) {
                if (player !== video) return
                if (fullScreen && playerFrame === frame) {
                    // A broken stream must not trap the viewer or leave full screen.
                    player = null
                    video.stopPlayback()
                    frame.removeView(video)
                    overlayStatus.text = message + "  •  OK to retry  •  Back to refresh"
                    previewHint.text = message + ". Select the channel to retry, or use Refresh."
                    reveal()
                    overlay.removeCallbacks(hideOverlay)
                    frame.requestFocus()
                } else {
                    stopPreview()
                    previewName.text = channel.name
                    previewHint.text = message + ". Select the channel to retry, or use Refresh."
                    if (selected.isAttachedToWindow) selected.requestFocus()
                }
            }
            video.setOnPreparedListener {
                if (player === video) {
                    previewHint.text = "Press OK again to watch full screen."
                    overlayStatus.text = if (number >= 0) "Channel " + (number + 1) else "Live TV"
                }
            }
            video.setOnErrorListener { _, _, _ ->
                playbackFailed("Unable to play")
                true
            }
            video.setOnCompletionListener { playbackFailed("Stream ended") }
            player = video
            watch.isEnabled = true
            if (fullScreen) reveal()
            video.setVideoURI(Uri.parse(channel.uri))
            video.start()
            loadGuide(channel)
        }
        fun switchChannel(step: Int) {
            val frame = playerFrame ?: return
            val rows = (0 until channels.childCount).mapNotNull { index ->
                val row = channels.getChildAt(index)
                val channel = row.tag as? Channel ?: return@mapNotNull null
                channel to row
            }
            if (rows.isEmpty()) {
                reveal()
                return
            }
            val index = rows.indexOfFirst { it.second === selectedRow }.takeIf { it >= 0 }
                ?: rows.indexOfFirst { it.first.uri == currentChannel?.uri }
            val next = if (index < 0) (if (step > 0) 0 else rows.lastIndex) else index + step
            if (next !in rows.indices) {
                reveal()
                return
            }
            val (channel, row) = rows[next]
            tune(channel, row, frame)
        }
        fun play(channel: Channel, selected: View) {
            val existing = playerFrame
            if (currentChannel?.uri == channel.uri && existing != null) {
                selectedRow?.isSelected = false
                selectedRow = selected
                selected.isSelected = true
                if (player == null) tune(channel, selected, existing)
                else enterFullScreen()
                return
            }
            stopPreview()
            val frame = FrameLayout(context).apply {
                setBackgroundColor(Color.BLACK)
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                isFocusable = false
                isClickable = false
            }
            frame.addView(overlay, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            frame.setOnKeyListener { _, keyCode, event ->
                if (!fullScreen) false
                else when (keyCode) {
                    KeyEvent.KEYCODE_BACK -> {
                        if (event.action == KeyEvent.ACTION_UP) back.handleOnBackPressed()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP,
                    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                            val step = if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_CHANNEL_UP) -1 else 1
                            switchChannel(step)
                        }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                            val active = currentChannel
                            val row = selectedRow
                            if (player == null && active != null && row != null) tune(active, row, frame)
                            else reveal()
                        }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (event.action == KeyEvent.ACTION_DOWN) reveal()
                        true
                    }
                    else -> false
                }
            }
            playerFrame = frame
            decor.addView(frame, FrameLayout.LayoutParams(1, 1))
            placePlayer()
            tune(channel, selected, frame)
        }
        val detachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                stopPreview()
                back.remove()
                decor.removeOnLayoutChangeListener(positionListener)
                previewSlot.removeOnLayoutChangeListener(positionListener)
                v.removeOnAttachStateChangeListener(this)
            }
        }
        root.addOnAttachStateChangeListener(detachListener)
        data class LogoRow(val row: View, val image: ImageView, val fallback: TextView, val url: String)
        val logoRows = mutableListOf<LogoRow>()
        val logoJobs = mutableMapOf<LogoRow, Job>()
        val attemptedLogos = mutableSetOf<LogoRow>()
        var logoHttpAllowed = false
        fun clearLogoRows() {
            logoJobs.values.forEach { it.cancel() }
            logoJobs.clear()
            attemptedLogos.clear()
            logoRows.clear()
        }
        fun showLogo(entry: LogoRow, bitmap: Bitmap) {
            entry.image.setImageBitmap(bitmap)
            entry.image.visibility = View.VISIBLE
            entry.fallback.visibility = View.INVISIBLE
        }
        fun loadVisibleLogos() {
            if (!channelScroll.isShown || channelScroll.height <= 0) return
            val top = channelScroll.scrollY - dp(80)
            val bottom = channelScroll.scrollY + channelScroll.height + dp(80)
            val visible = logoRows.filter { it.row.parent === channels && it.row.height > 0 &&
                it.row.bottom >= top && it.row.top <= bottom }.toSet()
            val obsolete = logoJobs.keys.filter { it !in visible }
            obsolete.forEach { logoJobs.remove(it)?.cancel(); attemptedLogos.remove(it) }
            for (entry in visible) {
                if (entry in attemptedLogos) continue
                attemptedLogos.add(entry)
                val cached = logoCache.get(entry.url)
                if (cached != null) {
                    showLogo(entry, cached)
                    continue
                }
                val allowHttp = logoHttpAllowed
                logoJobs[entry] = viewLifecycleOwner.lifecycleScope.launch {
                    val bitmap = withContext(Dispatchers.IO) {
                        logoSlots.withPermit {
                            logoCache.get(entry.url) ?: fetchLogo(entry.url, allowHttp)?.also {
                                logoCache.put(entry.url, it)
                            }
                        }
                    }
                    logoJobs.remove(entry)
                    if (bitmap != null && entry.row.parent === channels && entry in logoRows) showLogo(entry, bitmap)
                }
            }
        }
        channelScroll.setOnScrollChangeListener { _, _, _, _, _ -> loadVisibleLogos() }
        channels.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> loadVisibleLogos() }

        val favourites = linkedMapOf<String, Channel>()
        val hiddenCategories = linkedSetOf<String>()
        var scope = ""
        val hiddenChannels = linkedMapOf<String, String>()
        var currentItems = emptyList<Channel>()
        var currentItemsHttp = false
        var currentFavouritesView = false
        var connectedSource: String? = null
        var connectedXtream = false
        var connectedHttp = false
        var openCategoryManager: (() -> Unit)? = null
        var openFavourites: (() -> Unit)? = null
        var favouritesButton: Button? = null
        fun channelKey(channel: Channel): String = java.security.MessageDigest.getInstance("SHA-256")
            .digest(channel.uri.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
        fun storeHiddenChannels() {
            val data = JSONObject()
            hiddenChannels.forEach { (id, name) -> data.put(id, name) }
            prefs.edit().putString("hidden_channels_" + scope, data.toString()).apply()
        }
        fun updateFavouritesCount() {
            favouritesButton?.text = "★  Favourites (" + favourites.size + ")"
        }
        fun loadPersonalisation(source: String, allowHttp: Boolean) {
            // Keep separate accounts separate; stream URLs contain credentials and
            // must never be written in plain text.
            scope = java.security.MessageDigest.getInstance("SHA-256")
                .digest(source.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
            favourites.clear()
            hiddenCategories.clear()
            hiddenChannels.clear()
            runCatching {
                val data = JSONObject(prefs.getString("hidden_channels_" + scope, "{}") ?: "{}")
                data.keys().forEach { id -> hiddenChannels[id] = data.optString(id) }
            }
            hiddenCategories.addAll(prefs.getStringSet("hidden_" + scope, emptySet()).orEmpty())
            runCatching {
                val encoded = prefs.getString("favourites_" + scope, null) ?: return@runCatching
                val rows = JSONArray(decrypt(encoded))
                for (i in 0 until rows.length()) {
                    val row = rows.optJSONObject(i) ?: continue
                    val uri = row.optString("uri")
                    if (!isWebUrl(uri) || (!allowHttp && !Uri.parse(uri).scheme.equals("https", true))) continue
                    favourites[uri] = Channel(row.optString("name"), uri, validLogo(row.optString("logo"), allowHttp))
                }
            }
        }
        fun storeFavourites(): Boolean = runCatching {
            val rows = JSONArray()
            favourites.values.forEach { channel ->
                rows.put(JSONObject().put("name", channel.name).put("uri", channel.uri).put("logo", channel.logo ?: ""))
            }
            prefs.edit().putString("favourites_" + scope, encrypt(rows.toString())).apply()
            true
        }.getOrDefault(false)

        fun renderChannels(items: List<Channel>, allowHttp: Boolean, favouritesView: Boolean = false) {
            clearLogoRows()
            logoHttpAllowed = allowHttp
            currentItems = items
            currentItemsHttp = allowHttp
            currentFavouritesView = favouritesView
            val visibleItems = items.filter { channelKey(it) !in hiddenChannels }
            channels.removeAllViews()
            lastChannelFocus = null
            channelScroll.scrollTo(0, 0)
            status.text = if (items.isEmpty() && !favouritesView) "No compatible channels found." else "Subscription connected"
            channelSubheading.text = when {
                visibleItems.isEmpty() && items.isNotEmpty() -> "All channels hidden. Restore them in Playlist settings."
                favouritesView && items.isEmpty() -> "Hold OK or press Menu on a channel to add it here."
                else -> visibleItems.size.toString() + " channels" + if (items.size != visibleItems.size) " • " + (items.size - visibleItems.size) + " hidden" else ""
            }
            visibleItems.forEachIndexed { index, channel ->
                val item = LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    isFocusable = true
                    isClickable = true
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    background = focusBackground()
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    minimumHeight = dp(56)
                    contentDescription = channel.name
                    tag = channel
                    isSelected = currentChannel?.uri == channel.uri
                }
                if (currentChannel?.uri == channel.uri) selectedRow = item
                val number = label((index + 1).toString().padStart(2, '0'), 13f, muted).apply {
                    gravity = Gravity.CENTER
                }
                val name = label(channel.name, 16f).apply {
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setSingleLine(true)
                    setHorizontallyScrolling(true)
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    marqueeRepeatLimit = -1
                    isFocusable = false
                    isClickable = false
                    isSelected = false
                    isDuplicateParentStateEnabled = false
                }
                val playIcon = label(if (favourites.containsKey(channel.uri)) "★" else "▶", 17f,
                    if (favourites.containsKey(channel.uri)) Color.rgb(255, 196, 75) else Color.WHITE).apply { gravity = Gravity.CENTER }
                val logoBox = FrameLayout(context).apply {
                    background = rounded(Color.rgb(30, 30, 34), 5)
                }
                val logo = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setPadding(dp(3), dp(3), dp(3), dp(3))
                    visibility = View.INVISIBLE
                    isFocusable = false
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                logoBox.addView(number, FrameLayout.LayoutParams(-1, -1))
                logoBox.addView(logo, FrameLayout.LayoutParams(-1, -1))
                item.addView(logoBox, LinearLayout.LayoutParams(dp(44), dp(36)))
                item.addView(name, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) })
                item.addView(playIcon, LinearLayout.LayoutParams(dp(25), dp(36)))
                item.setOnClickListener { play(channel, item) }
                item.setOnLongClickListener {
                    fun toggleFavourite() {
                    val previous = LinkedHashMap(favourites)
                    val removing = favourites.containsKey(channel.uri)
                    if (removing) favourites.remove(channel.uri) else favourites[channel.uri] = channel
                    if (!storeFavourites()) {
                        favourites.clear()
                        favourites.putAll(previous)
                        Toast.makeText(context, "Could not save favourites", Toast.LENGTH_SHORT).show()
                    } else {
                        updateFavouritesCount()
                        Toast.makeText(context, if (removing) "Removed from favourites" else "Added to favourites", Toast.LENGTH_SHORT).show()
                        if (favouritesView && removing) {
                            renderChannels(favourites.values.toList(), allowHttp, true)
                            (channels.getChildAt(minOf(index, channels.childCount - 1).coerceAtLeast(0)) ?: favouritesButton)?.requestFocus()
                        } else {
                            playIcon.text = if (removing) "▶" else "★"
                            playIcon.setTextColor(if (removing) Color.WHITE else Color.rgb(255, 196, 75))
                        }
                    }
                    }
                    AlertDialog.Builder(context).setTitle(channel.name)
                        .setItems(arrayOf(if (favourites.containsKey(channel.uri)) "Remove from favourites" else "Add to favourites", "Retry stream", "Hide channel")) { _, choice ->
                            if (choice == 0) toggleFavourite()
                            else if (choice == 1) {
                                val frame = playerFrame
                                if (frame != null && currentChannel?.uri == channel.uri) tune(channel, item, frame)
                                else play(channel, item)
                            }
                            else AlertDialog.Builder(context).setTitle("Hide channel?")
                                .setMessage("Restore it any time in Playlist settings.")
                                .setPositiveButton("Hide") { _, _ ->
                                    hiddenChannels[channelKey(channel)] = channel.name
                                    storeHiddenChannels()
                                    if (currentChannel?.uri == channel.uri) releasePreview?.invoke()
                                    renderChannels(items, allowHttp, favouritesView)
                                    (channels.getChildAt(minOf(index, channels.childCount - 1).coerceAtLeast(0))
                                        ?: preferredRow(categories, lastCategoryFocus))?.requestFocus()
                                }.setNegativeButton("Cancel", null).show()
                        }.setNegativeButton("Cancel", null).show()
                    true
                }
                addRow(channels, item)
                wireRowNavigation(item, channels, channelScroll, name)
                channel.logo?.let { logoRows.add(LogoRow(item, logo, number, it)) }
            }
            channelScroll.post { loadVisibleLogos() }
        }

        fun connect(source: String, useXtream: Boolean, allowHttp: Boolean, snapshot: CatalogueSnapshot? = null) {
            val restoreFavourites = snapshot != null && currentFavouritesView
            val request = ++generation
            refreshButton.isEnabled = false
            refreshButton.text = "↻  Refresh"
            lastRefreshLabel.text = ""
            lastRefreshLabel.visibility = View.GONE
            connectedSource = null
            guideSource = null
            openCategoryManager = null
            openFavourites = null
            clearLogoRows()
            releasePreview?.invoke()
            categories.removeAllViews(); channels.removeAllViews()
            lastCategoryFocus = null
            lastChannelFocus = null
            categoryScroll.scrollTo(0, 0)
            channelScroll.scrollTo(0, 0)
            channelHeading.text = "Connecting…"
            channelSubheading.text = "Loading your channel catalogue"
            status.text = "Connecting…"
            showSetup(false)
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    if (useXtream) {
                        val rows = snapshot?.categories ?: withContext(Dispatchers.IO) { readCategories(source, allowHttp) }
                        if (request != generation) return@launch
                        if (rows.isEmpty()) throw SourceError("No live TV categories returned.")
                        if (snapshot == null) {
                            save(source)
                            prefs.edit().putBoolean("http_consent", allowHttp).apply()
                        }
                        sidebar.visibility = View.VISIBLE
                        channelHeading.text = "Select a category"
                        categoryHeading.text = "CATEGORIES  •  " + rows.size
                        channelSubheading.text = "Choose a category to browse channels"
                        status.text = "Subscription connected"
                        connectedSource = source
                        connectedXtream = useXtream
                        connectedHttp = allowHttp
                        guideSource = source
                        guideAllowsHttp = allowHttp
                        if (snapshot == null) loadPersonalisation(source, allowHttp)
                        var selection = 0
                        val preferred = snapshot?.categoryId ?: prefs.getString("last_category_" + scope, null) ?: prefs.getString("last_category", null)
                        var preloadedChannels = snapshot?.channels
                        var activeCategory: String? = null
                        val favouriteId = "__redvue_favourites__"
                        fun selectFavourites(item: View) {
                            selection++
                            activeCategory = favouriteId
                            for (i in 0 until categories.childCount) categories.getChildAt(i).isSelected = false
                            item.isSelected = true
                            prefs.edit().putString("last_category_" + scope, favouriteId).apply()
                            channelHeading.text = "Favourites"
                            renderChannels(favourites.values.toList(), allowHttp, true)
                            if (item.hasFocus()) channels.getChildAt(0)?.requestFocus()
                        }
                        fun rebuildCategories(restore: String?) {
                            categories.removeAllViews()
                            lastCategoryFocus = null
                            val favourite = button("★  Favourites")
                            favouritesButton = favourite
                            updateFavouritesCount()
                            favourite.tag = favouriteId
                            favourite.setOnClickListener { selectFavourites(favourite) }
                            openFavourites = { favourite.requestFocus(); favourite.performClick() }
                            addRow(categories, favourite)
                            wireRowNavigation(favourite, categories, categoryScroll)
                            val manage = button("⚙  Manage categories")
                            manage.setOnClickListener {
                                val checked = BooleanArray(rows.size) { rows[it].id !in hiddenCategories }
                                AlertDialog.Builder(context).setTitle("Show categories")
                                    .setMultiChoiceItems(rows.map { it.name }.toTypedArray(), checked) { _, which, enabled -> checked[which] = enabled }
                                    .setPositiveButton("Save") { _, _ ->
                                        hiddenCategories.clear()
                                        rows.forEachIndexed { index, category -> if (!checked[index]) hiddenCategories.add(category.id) }
                                        prefs.edit().putStringSet("hidden_" + scope, hiddenCategories.toSet()).apply()
                                        rebuildCategories(activeCategory)
                                    }
                                    .setNeutralButton("Show all") { _, _ ->
                                        hiddenCategories.clear()
                                        prefs.edit().remove("hidden_" + scope).apply()
                                        rebuildCategories(activeCategory)
                                    }
                                    .setNegativeButton("Cancel", null).show()
                            }
                            openCategoryManager = { manage.performClick() }
                            addRow(categories, manage)
                            wireRowNavigation(manage, categories, categoryScroll)
                            val visibleRows = rows.filter { it.id !in hiddenCategories }
                            categoryHeading.text = "CATEGORIES  •  " + visibleRows.size + "/" + rows.size
                            visibleRows.forEach { category ->
                            val item = button(category.name)
                            item.tag = category.id
                            item.setOnLongClickListener {
                                AlertDialog.Builder(context).setTitle("Hide category?")
                                    .setMessage(category.name + "\nYou can restore it in Manage categories.")
                                    .setPositiveButton("Hide") { _, _ ->
                                        hiddenCategories.add(category.id)
                                        prefs.edit().putStringSet("hidden_" + scope, hiddenCategories.toSet()).apply()
                                        rebuildCategories(activeCategory)
                                    }.setNegativeButton("Cancel", null).show()
                                true
                            }
                            item.setOnClickListener {
                                val selectedRequest = ++selection
                                activeCategory = category.id
                                for (i in 0 until categories.childCount) categories.getChildAt(i).isSelected = false
                                item.isSelected = true
                                prefs.edit().putString("last_category_" + scope, category.id).apply()
                                clearLogoRows()
                                channels.removeAllViews()
                                channelHeading.text = category.name
                                status.text = "Loading channels…"
                                channelSubheading.text = "Loading channels…"
                                viewLifecycleOwner.lifecycleScope.launch {
                                    try {
                                        // Consume the prevalidated channel list for the restored category once.
                                        val preloaded = preloadedChannels?.takeIf { snapshot?.categoryId == category.id }
                                        val results = if (preloaded != null) {
                                            preloadedChannels = null
                                            preloaded
                                        } else withContext(Dispatchers.IO) {
                                            readXtreamChannels(source, category.id, allowHttp)
                                        }
                                        if (request != generation || selectedRequest != selection) return@launch
                                        renderChannels(results, allowHttp)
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
                            wireRowNavigation(item, categories, categoryScroll)
                            }
                            val wanted = (0 until categories.childCount).map { categories.getChildAt(it) }.firstOrNull { it.tag == restore && restore != null }
                            val target = wanted ?: categories.getChildAt(2) ?: favourite
                            target.requestFocus()
                            if (activeCategory != null && target.tag == activeCategory) {
                                target.isSelected = true
                            } else target.performClick()
                        }
                        showSetup(false)
                        rebuildCategories(preferred)
                        markCatalogueUpdated()
                    } else {
                        val rows = snapshot?.channels ?: withContext(Dispatchers.IO) { readChannels(source, allowHttp) }
                        if (request != generation) return@launch
                        if (rows.isEmpty()) throw SourceError("No compatible channels found.")
                        if (snapshot == null) {
                            save(source)
                            prefs.edit().putBoolean("http_consent", allowHttp).apply()
                        }
                        connectedSource = source
                        connectedXtream = useXtream
                        connectedHttp = allowHttp
                        if (snapshot == null) loadPersonalisation(source, allowHttp)
                        sidebar.visibility = View.VISIBLE
                        categoryHeading.text = "CATEGORIES"
                        val favourite = button("★  Favourites")
                        favouritesButton = favourite
                        updateFavouritesCount()
                        val all = button("All channels")
                        favourite.setOnClickListener {
                            favourite.isSelected = true
                            all.isSelected = false
                            channelHeading.text = "Favourites"
                            renderChannels(favourites.values.toList(), allowHttp, true)
                            channels.getChildAt(0)?.requestFocus()
                        }
                        openFavourites = { favourite.requestFocus(); favourite.performClick() }
                        all.setOnClickListener {
                            all.isSelected = true
                            favourite.isSelected = false
                            channelHeading.text = "All channels"
                            renderChannels(rows, allowHttp)
                            channels.getChildAt(0)?.requestFocus()
                        }
                        addRow(categories, favourite)
                        wireRowNavigation(favourite, categories, categoryScroll)
                        addRow(categories, all)
                        wireRowNavigation(all, categories, categoryScroll)
                        showSetup(false)
                        if (restoreFavourites) favourite.performClick() else all.performClick()
                        markCatalogueUpdated()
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
        fun refreshCatalogue() {
            val source = connectedSource ?: return
            if (!refreshButton.isEnabled) return
            val request = generation
            val useXtream = connectedXtream
            val allowHttp = connectedHttp
            val favouriteId = "__redvue_favourites__"
            val preferred = prefs.getString("last_category_" + scope, null) ?: prefs.getString("last_category", null)
            val hidden = hiddenCategories.toSet()
            refreshButton.isEnabled = false
            refreshButton.text = "Refreshing…"
            status.text = "Refreshing catalogue…"
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    val snapshot = withContext(Dispatchers.IO) {
                        if (useXtream) {
                            val rows = readCategories(source, allowHttp)
                            if (rows.isEmpty()) throw SourceError("No live TV categories returned.")
                            val visible = rows.filter { it.id !in hidden }
                            val selected = if (preferred == favouriteId) null
                                else visible.firstOrNull { it.id == preferred } ?: visible.firstOrNull()
                            val items = selected?.let { readXtreamChannels(source, it.id, allowHttp) }
                            if (selected != null && items.isNullOrEmpty()) throw SourceError("No compatible channels returned for the selected category.")
                            CatalogueSnapshot(rows, items, selected?.id ?: favouriteId)
                        } else {
                            val rows = readChannels(source, allowHttp)
                            if (rows.isEmpty()) throw SourceError("No compatible channels returned.")
                            CatalogueSnapshot(channels = rows)
                        }
                    }
                    if (request != generation || connectedSource != source) return@launch
                    // Never interrupt full-screen playback or a user who opened subscription settings.
                    if (!browse.isShown || fullScreen) {
                        status.text = "Refresh cancelled. Previous catalogue kept."
                        return@launch
                    }
                    connect(source, useXtream, allowHttp, snapshot)
                    Toast.makeText(context, "Catalogue refreshed", Toast.LENGTH_SHORT).show()
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) {
                    if (request == generation) {
                        val message = "Refresh failed • previous catalogue kept. " + diagnostic(e)
                        status.text = message
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                        Log.w("RedvueIPTV", diagnostic(e))
                    }
                } finally {
                    if (request == generation) {
                        refreshButton.text = "↻  Refresh"
                        refreshButton.isEnabled = connectedSource != null
                    }
                }
            }
        }
        refreshButton.setOnClickListener { refreshCatalogue() }

        fun returnToCatalogue() {
            showSetup(false)
            (preferredRow(categories, lastCategoryFocus) ?: preferredRow(channels, lastChannelFocus))?.requestFocus()
        }
        fun showPlaylistSettings() {
            val source = connectedSource
            if (source == null) { showSetup(true); load.requestFocus(); return }
            releasePreview?.invoke()
            browse.visibility = View.GONE
            setupScroll.visibility = View.GONE
            footer.visibility = View.GONE
            refreshButton.visibility = View.GONE
            lastRefreshLabel.visibility = View.GONE
            settingsScroll.visibility = View.VISIBLE
            settings.text = "Back to TV"
            settingsPanel.removeAllViews()
            addRow(settingsPanel, label("Playlist settings", 27f).apply {
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
            addRow(settingsPanel, label("CONNECTED  •  " + (if (connectedXtream) "XTREAM CODES" else "M3U PLAYLIST"), 12f, accent).apply {
                letterSpacing = 0.08f
                setPadding(0, dp(4), 0, dp(14))
            })
            var firstOption: Button? = null
            fun option(name: String, description: String, action: () -> Unit): Button {
                val row = button(name + "   ›").apply { minimumHeight = dp(44) }
                addRow(settingsPanel, row)
                addRow(settingsPanel, label(description, 12f, muted).apply {
                    setPadding(dp(12), 0, dp(8), dp(6))
                })
                row.setOnClickListener { action() }
                if (firstOption == null) firstOption = row
                return row
            }
            option("Edit subscription", "Change server, username, password or playlist URL.") {
                showSetup(true)
                load.requestFocus()
            }
            option("Refresh catalogue", "Reload channels and categories; keep your customisation.") {
                returnToCatalogue()
                refreshCatalogue()
            }
            option("Manage categories", "Choose which groups appear in Live TV.") {
                returnToCatalogue()
                openCategoryManager?.invoke()
            }.isEnabled = openCategoryManager != null
            option("Manage channels", "Hold OK or Menu on a channel to hide it or change favourites.") {
                returnToCatalogue()
                (preferredRow(channels, lastChannelFocus) ?: preferredRow(categories, lastCategoryFocus))?.requestFocus()
            }
            option("Manage favourites", favourites.size.toString() + " saved channels.") {
                returnToCatalogue()
                openFavourites?.invoke()
            }
            option("Restore hidden channels", hiddenChannels.size.toString() + " hidden channels • select any to restore.") {
                if (hiddenChannels.isEmpty()) {
                    Toast.makeText(context, "No hidden channels", Toast.LENGTH_SHORT).show()
                } else {
                    val entries = hiddenChannels.entries.toList()
                    val checked = BooleanArray(entries.size)
                    AlertDialog.Builder(context).setTitle("Restore hidden channels")
                        .setMultiChoiceItems(entries.map { it.value }.toTypedArray(), checked) { _, index, value -> checked[index] = value }
                        .setPositiveButton("Restore selected") { _, _ ->
                            entries.forEachIndexed { index, entry -> if (checked[index]) hiddenChannels.remove(entry.key) }
                            storeHiddenChannels()
                            renderChannels(currentItems, currentItemsHttp, currentFavouritesView)
                            showPlaylistSettings()
                        }
                        .setNeutralButton("Restore all") { _, _ ->
                            hiddenChannels.clear()
                            storeHiddenChannels()
                            renderChannels(currentItems, currentItemsHttp, currentFavouritesView)
                            showPlaylistSettings()
                        }.setNegativeButton("Cancel", null).show()
                }
            }
            option("Reset customisation", "Restore all hidden channels and categories; keep favourites.") {
                AlertDialog.Builder(context).setTitle("Reset playlist customisation?")
                    .setMessage("Your favourites and subscription will be kept.")
                    .setPositiveButton("Reset") { _, _ ->
                        hiddenCategories.clear()
                        hiddenChannels.clear()
                        prefs.edit().remove("hidden_" + scope).apply()
                        storeHiddenChannels()
                        connect(source, connectedXtream, connectedHttp)
                    }.setNegativeButton("Cancel", null).show()
            }
            option("Remove subscription", "Remove the saved account and its local settings.") {
                AlertDialog.Builder(context).setTitle("Remove subscription?")
                    .setMessage("This removes the saved account and local playlist customisation from this device.")
                    .setPositiveButton("Remove") { _, _ -> clear.performClick() }
                    .setNegativeButton("Cancel", null).show()
            }
            settingsScroll.scrollTo(0, 0)
            firstOption?.requestFocus()
        }
        settings.setOnClickListener {
            when {
                settingsScroll.isShown -> returnToCatalogue()
                setupScroll.isShown && connectedSource != null -> showPlaylistSettings()
                browse.isShown && connectedSource != null -> showPlaylistSettings()
                else -> { showSetup(true); load.requestFocus() }
            }
        }
        clear.setOnClickListener {
            generation++
            releasePreview?.invoke()
            clearLogoRows()
            connectedSource = null
            openCategoryManager = null
            openFavourites = null
            favourites.clear()
            hiddenChannels.clear()
            hiddenCategories.clear()
            if (scope.isNotBlank()) {
                prefs.edit().remove("playlist").remove("http_consent").remove("last_category")
                    .remove("favourites_" + scope).remove("hidden_" + scope)
                    .remove("hidden_channels_" + scope).remove("last_category_" + scope).apply()
            } else prefs.edit().remove("playlist").remove("http_consent").apply()
            scope = ""
            input.setText(""); server.setText(""); username.setText(""); password.setText("")
            categories.removeAllViews(); channels.removeAllViews()
            sidebar.visibility = View.VISIBLE
            showSetup(true)
            refreshButton.isEnabled = false
            lastRefreshLabel.text = ""
            lastRefreshLabel.visibility = View.GONE
            status.text = "Subscription removed."
        }
        val settingsBack = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                if (setupScroll.isShown && connectedSource != null) showPlaylistSettings()
                else returnToCatalogue()
            }
        }
        root.post {
            if (view === root) {
                requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, settingsBack)
                root.viewTreeObserver.addOnGlobalLayoutListener {
                    settingsBack.isEnabled = settingsScroll.isShown || (setupScroll.isShown && connectedSource != null)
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

    private fun validLogo(value: String?, allowHttp: Boolean): String? {
        val url = value?.trim()?.takeIf { it.length in 1..2048 } ?: return null
        return url.takeIf { isWebUrl(it) && (allowHttp || Uri.parse(it).scheme.equals("https", true)) }
    }

    private fun fetchLogo(value: String, allowHttp: Boolean): Bitmap? {
        return try {
            var address = validLogo(value, allowHttp) ?: return null
            repeat(4) {
                val connection = URL(address).openConnection() as HttpURLConnection
                connection.connectTimeout = 5000
                connection.readTimeout = 5000
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("Accept", "image/*")
                try {
                    val code = connection.responseCode
                    if (code in 300..399) {
                        val redirect = connection.getHeaderField("Location") ?: return null
                        address = validLogo(URL(URL(address), redirect).toString(), allowHttp) ?: return null
                    } else {
                        if (code != 200 || connection.contentLength > 524288) return null
                        val bytes = connection.inputStream.use { input ->
                            val output = java.io.ByteArrayOutputStream()
                            val buffer = ByteArray(8192)
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                if (output.size() + n > 524288) return null
                                output.write(buffer, 0, n)
                            }
                            output.toByteArray()
                        }
                        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                        if (options.outWidth !in 1..8192 || options.outHeight !in 1..8192) return null
                        var sample = 1
                        while (maxOf(options.outWidth, options.outHeight) / sample > 160) sample *= 2
                        options.inSampleSize = sample
                        options.inJustDecodeBounds = false
                        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                    }
                } finally { connection.disconnect() }
            }
            null
        } catch (_: Exception) { null }
    }

    private fun readChannels(source: String, allowHttp: Boolean): List<Channel> {
        val connection = URL(source).openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 15000
        connection.useCaches = false
        connection.setRequestProperty("Cache-Control", "no-cache")
        connection.instanceFollowRedirects = false
        try {
            if (connection.responseCode != 200) throw SourceError("Playlist HTTP " + connection.responseCode)
            return connection.inputStream.bufferedReader().use { reader ->
                val channels = mutableListOf<Channel>()
                var name: String? = null
                var logo: String? = null
                val logoAttribute = Regex("""tvg-logo\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
                var count = 0
                while (count++ < 30000 && channels.size < 1000) {
                    val line = reader.readLine()?.trim() ?: break
                    if (line.startsWith("#EXTINF:", true)) {
                        name = line.substringAfterLast(',').take(160)
                        logo = validLogo(logoAttribute.find(line)?.groupValues?.get(1), allowHttp)
                    } else if (line.isNotEmpty() && !line.startsWith("#")) {
                        if (name != null && isWebUrl(line) && (allowHttp || Uri.parse(line).scheme.equals("https", true))) channels.add(Channel(name, line, logo))
                        name = null
                        logo = null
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

    private fun api(source: String, action: String?, category: String?, allowHttp: Boolean, streamId: String? = null): String {
        val builder = Uri.parse(source).buildUpon()
        if (action != null) builder.appendQueryParameter("action", action)
        if (category != null) builder.appendQueryParameter("category_id", category)
        if (streamId != null) {
            builder.appendQueryParameter("stream_id", streamId)
            builder.appendQueryParameter("limit", "6")
        }
        val uri = builder.build()
        if (!allowHttp && !uri.scheme.equals("https", true)) throw SourceError("HTTP requires consent.")
        val connection = URL(uri.toString()).openConnection() as HttpURLConnection
        connection.connectTimeout = if (streamId != null) 6000 else 20000
        connection.readTimeout = if (streamId != null) 8000 else 30000
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.setRequestProperty("Cache-Control", "no-cache")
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

    private fun epgTitle(raw: String): String {
        val value = raw.trim()
        val decoded = runCatching {
            val bytes = Base64.decode(value, Base64.DEFAULT)
            val text = Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString().trim()
            text.takeIf { it.isNotBlank() && it.none { c -> c.isISOControl() } }
        }.getOrNull()
        return (decoded ?: value).take(180)
    }

    private fun readShortEpg(source: String, streamId: String, allowHttp: Boolean): List<Programme> {
        val data = JSONObject(api(source, "get_short_epg", null, allowHttp, streamId))
        val rows = data.optJSONArray("epg_listings") ?: return emptyList()
        fun timestamp(row: JSONObject, vararg keys: String): Long {
            for (key in keys) {
                val number = row.optString(key).toLongOrNull() ?: continue
                val seconds = if (number > 100_000_000_000L) number / 1000 else number
                if (seconds in 946684800L..4102444800L) return seconds
            }
            return 0
        }
        return (0 until minOf(rows.length(), 100)).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val start = timestamp(row, "start_timestamp", "start")
            val end = timestamp(row, "stop_timestamp", "end_timestamp", "end")
            val title = epgTitle(row.optString("title"))
            if (start == 0L || end <= start || title.isBlank()) null else Programme(title, start, end)
        }.distinct().sortedBy { it.start }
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
                base.buildUpon().appendPath("live").appendPath(user).appendPath(pass).appendPath(id + ".ts").build().toString(),
                validLogo(row.optString("stream_icon"), allowHttp))
        }
    }

    override fun onStop() {
        releasePreview?.invoke()
        super.onStop()
    }
    override fun onDestroyView() {
        generation++
        releasePreview?.invoke()
        releasePreview = null
        player?.stopPlayback()
        player = null
        super.onDestroyView()
    }
}
