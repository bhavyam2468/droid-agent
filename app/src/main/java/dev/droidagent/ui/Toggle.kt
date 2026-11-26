package dev.droidagent.ui

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/** A small on/off switch in the app's own colors; the knob glides between positions. */
class Toggle(context: Context, private val tokens: Tokens) : View(context) {

    var checked = false
        set(value) {
            if (field == value) return
            field = value
            ValueAnimator.ofFloat(position, if (value) 1f else 0f).apply {
                duration = Tokens.Motion.FADE_MS
                interpolator = Tokens.Motion.arrive
                addUpdateListener { position = it.animatedValue as Float; invalidate() }
                start()
            }
        }

    private var position = 0f
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO // the row announces itself
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(tokens.toggleWidth, tokens.toggleHeight)

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val r = h / 2
        track.color = blend(tokens.glassStroke, tokens.ink, position)
        canvas.drawRoundRect(0f, 0f, width.toFloat(), h, r, r, track)
        knob.color = blend(tokens.muted, tokens.surface, position)
        val inset = h * KNOB_INSET
        val cx = r + (width - h) * position
        canvas.drawCircle(cx, r, r - inset, knob)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        position = if (checked) 1f else 0f
    }

    private val colors = ArgbEvaluator()

    private fun blend(from: Int, to: Int, t: Float) = colors.evaluate(t, from, to) as Int

    private companion object {
        const val KNOB_INSET = 0.15f
    }
}
