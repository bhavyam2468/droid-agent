package dev.droidagent

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import dev.droidagent.core.AssistantSettings
import dev.droidagent.core.live.LiveConfig
import dev.droidagent.ui.Appearance
import dev.droidagent.ui.Card
import dev.droidagent.ui.ColorSource
import dev.droidagent.ui.Corners
import dev.droidagent.ui.Dropdown
import dev.droidagent.ui.HueBar
import dev.droidagent.ui.Palette
import dev.droidagent.ui.Preview
import dev.droidagent.ui.Tokens
import dev.droidagent.ui.text

/**
 * Settings as a stack of pages: the root lists Voice, Appearance, Permissions and About;
 * each sub-page slides in over it and slides back out on back.
 */
class SettingsActivity : Activity() {

    private lateinit var tokens: Tokens
    private lateinit var settings: AssistantSettings
    private lateinit var appearance: Appearance
    private lateinit var pages: FrameLayout
    private lateinit var permissions: PermissionRows
    private lateinit var voiceValue: TextView
    private lateinit var appearanceValue: TextView
    private lateinit var permissionsValue: TextView
    private var permissionsShown = false
    private val stack = ArrayDeque<View>()
    private var backCallback: OnBackInvokedCallback? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tokens = Tokens(this)
        settings = AssistantSettings(this)
        appearance = Appearance(this)
        permissions = PermissionRows(this, tokens)
        pages = FrameLayout(this)
        setContentView(pages)
        push(rootPage(), animated = false)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
    }

    @Deprecated("Only reached below Android 13; newer versions use OnBackInvokedCallback.")
    override fun onBackPressed() {
        if (stack.size > 1) pop() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    /** Permissions and roles change in system screens; re-read them whenever we return. */
    private fun render() {
        val voice = settings.voice
        voiceValue.text = settings.voices.firstOrNull { it.first == voice }?.let { "${it.first} · ${it.second}" } ?: voice
        appearanceValue.text = getString(colorName(appearance.colorSource))
        val missing = permissions.missing
        permissionsValue.text = if (missing == 0) getString(R.string.value_all_set) else getString(R.string.value_needed, missing)
        permissionsValue.setTextColor(if (missing == 0) tokens.muted else tokens.attention)
        if (permissionsShown) permissions.render()
    }

    // ---- Pages ------------------------------------------------------------------------------

    private fun rootPage(): View {
        val (page, column) = Card.page(this, tokens, getString(R.string.app_name), ::finish, getString(R.string.settings))
        val card = Card.card(column, tokens, appearance)
        voiceValue = Card.row(card, tokens, getString(R.string.row_voice)) { anchor -> pickVoice(anchor) }
        Card.divider(card, tokens)
        appearanceValue = Card.row(card, tokens, getString(R.string.row_appearance)) { push(appearancePage()) }
        Card.divider(card, tokens)
        permissionsValue = Card.row(card, tokens, getString(R.string.row_permissions)) { push(permissionsPage()) }
        Card.divider(card, tokens)
        Card.row(card, tokens, getString(R.string.row_about)) { push(aboutPage()) }
        return page
    }

    private fun appearancePage(): View {
        val (page, column) = Card.page(this, tokens, getString(R.string.settings), ::pop, getString(R.string.row_appearance))
        val preview = Preview(this, tokens, appearance)
        column.addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Rebuild the option cards in place whenever a choice changes, so ticks stay true.
        val options = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(options)
        fun build() {
            options.removeAllViews()
            preview.refresh()

            Card.section(options, tokens, getString(R.string.section_color))
            val colors = Card.card(options, tokens, appearance)
            ColorSource.entries.forEachIndexed { i, source ->
                if (i > 0) Card.divider(colors, tokens)
                Card.choice(colors, tokens, getString(colorName(source)), appearance.colorSource == source) {
                    appearance.colorSource = source
                    build()
                }
            }
            if (appearance.colorSource == ColorSource.Custom) {
                colors.addView(HueBar(this, tokens, appearance.hue) { hue ->
                    appearance.hue = hue
                    preview.refresh()
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(tokens.gutter, 0, tokens.gutter, tokens.gutter)
                })
            }
            if (Palette(this, tokens, appearance).wallpaperFellBack) {
                options.addView(text(tokens, tokens.textValue, tokens.muted).apply {
                    text = getString(R.string.wallpaper_fallback)
                    setPadding(tokens.gutter * 2, tokens.gutter / 2, tokens.gutter * 2, 0)
                })
            }

            Card.section(options, tokens, getString(R.string.section_shape))
            val shapes = Card.card(options, tokens, appearance)
            Corners.entries.forEachIndexed { i, corners ->
                if (i > 0) Card.divider(shapes, tokens)
                Card.choice(shapes, tokens, getString(shapeName(corners)), appearance.corners == corners) {
                    appearance.corners = corners
                    build()
                }
            }

            Card.section(options, tokens, getString(R.string.section_captions))
            val captions = Card.card(options, tokens, appearance)
            Card.toggle(captions, tokens, getString(R.string.captions_copilot), appearance.captionsInCopilot) {
                appearance.captionsInCopilot = it
            }
        }
        build()
        return page
    }

    private fun permissionsPage(): View {
        val (page, column) = Card.page(this, tokens, getString(R.string.settings), ::pop, getString(R.string.row_permissions))
        permissions.addTo(Card.card(column, tokens, appearance))
        permissionsShown = true
        permissions.render()
        return page
    }

    private fun aboutPage(): View {
        val (page, column) = Card.page(this, tokens, getString(R.string.settings), ::pop, getString(R.string.row_about))
        val card = Card.card(column, tokens, appearance)
        Card.row(card, tokens, getString(R.string.row_version), onClick = null).text =
            packageManager.getPackageInfo(packageName, 0).versionName
        Card.divider(card, tokens)
        Card.row(card, tokens, getString(R.string.row_model), onClick = null).text = LiveConfig.model
        return page
    }

    private fun pickVoice(anchor: View) {
        Dropdown(this, tokens).show(anchor, settings.voices, settings.voice) { picked ->
            settings.voice = picked
            render()
        }
    }

    // ---- Navigation -------------------------------------------------------------------------

    private fun push(page: View, animated: Boolean = true) {
        val previous = stack.lastOrNull()
        stack.addLast(page)
        pages.addView(page)
        if (previous != null) slide(enter = page, exit = previous, forward = true, animated = animated)
        updateBack()
    }

    private fun pop() {
        if (stack.size <= 1) return
        val leaving = stack.removeLast()
        if (stack.size == 1) permissionsShown = false
        slide(enter = stack.last(), exit = leaving, forward = false, animated = true) { pages.removeView(leaving) }
        updateBack()
        render()
    }

    private fun updateBack() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (stack.size > 1 && backCallback == null) {
            backCallback = OnBackInvokedCallback { pop() }.also {
                onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it)
            }
        } else if (stack.size <= 1) {
            backCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
            backCallback = null
        }
    }

    /** The new page slides in from the side it belongs to; the old one drifts back and fades. */
    private fun slide(enter: View, exit: View, forward: Boolean, animated: Boolean, done: () -> Unit = {}) {
        val width = pages.width.toFloat()
        val direction = if (forward) 1f else -1f
        enter.visibility = View.VISIBLE
        if (!animated || width == 0f) {
            exit.visibility = View.GONE
            done()
            return
        }
        enter.translationX = width * direction
        enter.alpha = 1f
        enter.animate().translationX(0f).setInterpolator(Tokens.Motion.arrive).setDuration(Tokens.Motion.PAGE_MS).start()
        exit.animate().translationX(-width * direction * PARALLAX).alpha(0f)
            .setInterpolator(Tokens.Motion.arrive).setDuration(Tokens.Motion.PAGE_MS)
            .withEndAction {
                exit.visibility = View.GONE
                exit.translationX = 0f
                exit.alpha = 1f
                done()
            }
            .start()
    }

    private fun colorName(source: ColorSource) = when (source) {
        ColorSource.Monochrome -> R.string.color_monochrome
        ColorSource.Wallpaper -> R.string.color_wallpaper
        ColorSource.Custom -> R.string.color_custom
        ColorSource.Spectrum -> R.string.color_spectrum
    }

    private fun shapeName(corners: Corners) = when (corners) {
        Corners.Phone -> R.string.shape_phone
        Corners.Rounded -> R.string.shape_rounded
        Corners.Square -> R.string.shape_square
    }

    private companion object {
        /** How far the outgoing page drifts, as a fraction of the screen width. */
        const val PARALLAX = 0.25f
    }
}
