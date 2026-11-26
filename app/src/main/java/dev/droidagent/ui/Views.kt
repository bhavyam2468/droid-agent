package dev.droidagent.ui

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import dev.droidagent.core.Assistant

/** All text in the app goes through here, so the type scale stays in one place. */
fun Context.text(
    tokens: Tokens,
    size: Float = tokens.textBody,
    color: Int = tokens.ink,
    typeface: Typeface = Tokens.regular,
): TextView = TextView(this).apply {
    this.typeface = typeface
    setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
    setTextColor(color)
    includeFontPadding = false
}

/** Dims while pressed, so every tappable thing answers the touch. */
fun View.pressable(): View = apply {
    setOnTouchListener { v, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> v.animate().alpha(PRESSED_ALPHA).setDuration(Tokens.Motion.PRESS_MS).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                v.animate().alpha(1f).setDuration(Tokens.Motion.FADE_MS).start()
        }
        false
    }
}

private const val PRESSED_ALPHA = 0.5f

/**
 * Keeps this presence's phase in step with the assistant while [view] is on screen,
 * and wakes the view's animation whenever the phase changes.
 */
fun Presence.followAssistant(view: View) {
    var unsubscribe: (() -> Unit)? = null
    view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            unsubscribe = Assistant.state.observe { state ->
                phase = state.phase
                v.postInvalidateOnAnimation()
            }
        }

        override fun onViewDetachedFromWindow(v: View) {
            unsubscribe?.invoke()
            unsubscribe = null
        }
    })
}
