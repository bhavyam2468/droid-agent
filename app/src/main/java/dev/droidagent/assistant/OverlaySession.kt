package dev.droidagent.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.view.View
import android.view.WindowManager
import dev.droidagent.core.Assistant
import dev.droidagent.core.Phase
import dev.droidagent.ui.Appearance
import dev.droidagent.ui.Backdrop
import dev.droidagent.ui.Stage
import dev.droidagent.ui.Tokens

/**
 * The assistant over any app (long-press home / assist gesture). Opens as the sheet; touching
 * the app above it collapses to the orb, after which only the orb takes touches and the rest of
 * the screen belongs to the app. The conversation lives exactly as long as this session.
 */
class OverlaySession(context: Context) : VoiceInteractionSession(context), Stage.Listener {

    private lateinit var tokens: Tokens
    private lateinit var stage: Stage
    private var unsubscribe: (() -> Unit)? = null
    private val orbArea = Rect()
    private var shotSeen = false
    private var waiting = false
    private val enterNow = Runnable {
        waiting = false
        stage.enter()
    }

    override fun onCreate() {
        super.onCreate()
        window.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDecorFitsSystemWindows(false)
        }
    }

    override fun onCreateContentView(): View {
        tokens = Tokens(context)
        stage = Stage(context, tokens, Appearance(context), allowOrb = true, listener = this)
        return stage
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        // onShow can run again without an onHide in between (assist pressed twice): drop the old listener.
        unsubscribe?.invoke()
        var wasActive = false
        unsubscribe = Assistant.state.observe { state ->
            if (state.phase != Phase.Idle) wasActive = true
            // The conversation ended on its own (idle timeout): leave the way we came.
            else if (wasActive && state.error == null) stage.exit()
        }
        if (!shotSeen) stage.matchBackdrop(tokens.surface)
        if (!shotSeen && (showFlags and SHOW_WITH_SCREENSHOT) != 0) {
            waiting = true
            stage.postDelayed(enterNow, SCREENSHOT_WAIT_MS)
        } else {
            stage.enter()
        }
        Assistant.start(context)
    }

    override fun onHandleScreenshot(screenshot: Bitmap?) {
        if (!::stage.isInitialized) return
        shotSeen = true
        Backdrop.dominantColor(screenshot)?.let(stage::matchBackdrop)
        if (waiting) {
            stage.removeCallbacks(enterNow)
            waiting = false
            stage.enter()
        }
    }

    override fun onHide() {
        stage.removeCallbacks(enterNow)
        waiting = false
        shotSeen = false
        unsubscribe?.invoke()
        unsubscribe = null
        Assistant.stop()
        super.onHide()
    }

    /** In orb mode only the orb is touchable; everything else falls through to the app. */
    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        if (::stage.isInitialized && stage.mode == Stage.Mode.Orb) {
            stage.orbBounds(orbArea)
            outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
            outInsets.touchableRegion.set(orbArea)
        } else {
            outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_FRAME
        }
    }

    override fun onLineTapped() = stage.exit()

    override fun onExited() = hide()

    /** Ask the window to recompute its touchable area. */
    override fun onTouchAreaChanged() = stage.requestLayout()

    private companion object {
        const val SCREENSHOT_WAIT_MS = 250L
    }
}
