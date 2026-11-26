package dev.droidagent.ui

import android.content.Context
import android.graphics.Canvas
import android.view.View
import dev.droidagent.core.Phase
import kotlin.math.sin

/**
 * A live sample of the current appearance: the line as it looks in the sheet, and the orb
 * as it looks in co-pilot, both moving to a pretend voice. No containers, borders, or glow.
 */
class Preview(context: Context, private val tokens: Tokens, private val appearance: Appearance) : View(context) {

    private var palette = Palette(context, tokens, appearance)
    private val presence = Presence { 0.35f + 0.3f * sin(time() * PRETEND_RATE) }.apply { phase = Phase.Listening }
    private val lineWave = Wave(tokens)
    private val orbWave = Wave(tokens)
    private val scheme = Scheme.over(tokens.surface)
    private val start = System.nanoTime()

    /** Re-read the appearance after a change. */
    fun refresh() {
        palette = Palette(context, tokens, appearance)
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), tokens.previewHeight)

    override fun onDraw(canvas: Canvas) {
        presence.step()
        val light = palette.light(presence.time, scheme)
        val cy = height / 2f
        val orbSize = tokens.orbSize.toFloat()
        val orbCx = width - tokens.gutter - orbSize / 2
        val lineHalf = (width - tokens.gutter * 3 - orbSize) / 2
        lineWave.draw(canvas, presence, tokens.gutter + lineHalf, cy, lineHalf, tokens.lineArea / 2f - tokens.lineThick, light, 1f)
        orbWave.draw(canvas, presence, orbCx, cy, orbSize * 0.40f, orbSize * 0.30f, light, 1f)
        if (presence.motion) postInvalidateOnAnimation()
    }

    private fun time() = (System.nanoTime() - start) / 1e9f

    private companion object {
        /** Radians per second of the pretend voice. */
        const val PRETEND_RATE = 1.3f
    }
}
