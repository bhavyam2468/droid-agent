package dev.droidagent.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View

/** A hue slider: drag along the spectrum to pick the assistant's color. */
class HueBar(context: Context, private val tokens: Tokens, hue: Float, private val onHue: (Float) -> Unit) : View(context) {

    private var hue = hue
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = tokens.ink
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), tokens.hueBarHeight)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val stops = IntArray(STOPS) { Color.HSVToColor(floatArrayOf(360f * it / (STOPS - 1), SATURATION, 1f)) }
        track.shader = LinearGradient(h / 2f, 0f, w - h / 2f, 0f, stops, null, Shader.TileMode.CLAMP)
        ring.strokeWidth = h * RING
    }

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val r = h / 2
        val barH = h * BAR
        canvas.drawRoundRect(0f, r - barH / 2, width.toFloat(), r + barH / 2, barH / 2, barH / 2, track)
        val x = r + (width - h) * hue / 360f
        fill.color = Color.HSVToColor(floatArrayOf(hue, SATURATION, 1f))
        canvas.drawCircle(x, r, r - ring.strokeWidth, fill)
        canvas.drawCircle(x, r, r - ring.strokeWidth / 2, ring)
    }

    @SuppressLint("ClickableViewAccessibility") // a continuous slider; the row above names it
    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent.requestDisallowInterceptTouchEvent(true)
        hue = ((event.x - height / 2f) / (width - height) * 360f).coerceIn(0f, 360f)
        invalidate()
        if (event.actionMasked == MotionEvent.ACTION_UP) onHue(hue)
        return true
    }

    private companion object {
        const val STOPS = 7
        const val SATURATION = 0.55f
        const val BAR = 0.35f
        const val RING = 0.1f
    }
}
