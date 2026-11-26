package dev.droidagent.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * The assistant's line: a bundle of fine strands woven from standing and travelling harmonics,
 * each driven by a different part of the voice. Crisp strokes only: no glow, fills or blur.
 * Not a View, so the same line lives in the sheet, the orb and previews.
 */
class Wave(private val tokens: Tokens) {

    private val springs = Array(STRANDS) { s ->
        Array(POINTS) { i -> Spring(Tokens.Motion.WAVE_STIFFNESS * (0.75f + 0.08f * ((i + s) % 4))) }
    }
    private val ys = Array(STRANDS) { FloatArray(POINTS) }
    private val paths = Array(STRANDS) { Path() }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private var cacheLeft = Float.NaN
    private var cacheRight = Float.NaN
    private var cacheInk = 0
    private var cacheHalo = 0

    /**
     * @param halo outline color drawn under the strands (the backdrop), shown at [haloAlpha]; 0 = none.
     */
    fun draw(
        canvas: Canvas,
        p: Presence,
        cx: Float,
        cy: Float,
        halfWidth: Float,
        amplitude: Float,
        color: Int,
        alpha: Float,
        halo: Int = 0,
        haloAlpha: Float = 0f,
    ) {
        if (halfWidth <= 0.5f || alpha <= 0f) return
        val left = cx - halfWidth
        val right = cx + halfWidth
        ensureShaders(left, right, color, halo)
        val live = if (p.motion) p.energy else 0f
        val drive = if (p.motion) (FLOOR * p.energy + p.level).coerceAtMost(1f) else 0f
        val t = p.time
        for (s in 0 until STRANDS) {
            val span = amplitude * SCALE[s] * drive * (0.35f + 0.65f * band(p.bands, s, p.level))
            for (i in 0 until POINTS) {
                val u = i / (POINTS - 1f)
                val taper = sin(PI * u).toFloat().coerceAtLeast(0f).pow(1.4f)
                val standing = sin(PI.toFloat() * HARMONIC[s] * u) * cos(t * SPEED[s] + PHASE[s])
                val travel = sin(u * 2f * PI.toFloat() * 1.3f - t * SPEED[s] * 0.7f + PHASE[s] * 2f)
                val target = (span * taper * (0.7f * standing + 0.3f * travel)).coerceIn(-amplitude, amplitude)
                ys[s][i] = springs[s][i].step(target, p.dt)
            }
            build(paths[s], left, right - left, cy, ys[s])
        }
        val heroWidth = tokens.lineThin + (tokens.lineThick - tokens.lineThin) * maxOf(p.speaking, p.breath)
        val heroAlpha = (BASE_ALPHA + (1f - BASE_ALPHA) * p.energy) * (1f - BREATH_DIM * p.breath)

        if (haloAlpha > 0.01f && Color.alpha(halo) > 0) {
            haloPaint.alpha = (alpha * haloAlpha * 255).toInt().coerceIn(0, 255)
            for (s in STRANDS - 1 downTo 0) {
                if (s > 0 && live < 0.02f) continue
                haloPaint.strokeWidth = (if (s == 0) heroWidth else tokens.strand) + tokens.halo * 2
                canvas.drawPath(paths[s], haloPaint)
            }
        }
        for (s in STRANDS - 1 downTo 0) {
            val a = alpha * (if (s == 0) heroAlpha else STRAND_ALPHA[s] * live)
            if (a < 0.01f) continue
            ink.alpha = (a * 255).toInt().coerceIn(0, 255)
            ink.strokeWidth = if (s == 0) heroWidth else tokens.strand
            canvas.drawPath(paths[s], ink)
        }
    }

    private fun band(bands: FloatArray, s: Int, fallback: Float): Float {
        if (bands.isEmpty()) return fallback
        var sum = 0f
        var n = 0
        for (b in STRAND_BANDS[s]) if (b < bands.size) {
            sum += bands[b]
            n++
        }
        return if (n == 0) fallback else sum / n
    }

    /** Catmull-Rom through [ys] as cubic Béziers. */
    private fun build(out: Path, left: Float, width: Float, cy: Float, ys: FloatArray) {
        val step = width / (ys.size - 1)
        out.reset()
        out.moveTo(left, cy + ys[0])
        for (i in 0 until ys.size - 1) {
            val y0 = ys[maxOf(i - 1, 0)]
            val y1 = ys[i]
            val y2 = ys[i + 1]
            val y3 = ys[minOf(i + 2, ys.size - 1)]
            val x1 = left + step * i
            val x2 = x1 + step
            out.cubicTo(x1 + step / 3, cy + y1 + (y2 - y0) / 6, x2 - step / 3, cy + y2 - (y3 - y1) / 6, x2, cy + y2)
        }
    }

    /** Ends dissolve over the last 10% instead of stopping bluntly. */
    private fun ensureShaders(left: Float, right: Float, color: Int, halo: Int) {
        if (abs(left - cacheLeft) < 0.5f && abs(right - cacheRight) < 0.5f && color == cacheInk && halo == cacheHalo) return
        cacheLeft = left
        cacheRight = right
        cacheInk = color
        cacheHalo = halo
        ink.shader = fade(left, right, color)
        haloPaint.shader = fade(left, right, halo)
    }

    private fun fade(left: Float, right: Float, c: Int): LinearGradient {
        val clear = c and 0x00FFFFFF
        val solid = c or 0xFF000000.toInt()
        return LinearGradient(left, 0f, right, 0f, intArrayOf(clear, solid, solid, clear), END_STOPS, Shader.TileMode.CLAMP)
    }

    private companion object {
        const val STRANDS = 5
        const val POINTS = 10
        const val FLOOR = 0.10f
        const val BASE_ALPHA = 0.45f
        const val BREATH_DIM = 0.4f
        val SCALE = floatArrayOf(1f, 0.9f, 0.8f, 0.65f, 0.5f)
        val HARMONIC = floatArrayOf(1f, 2f, 1.5f, 3f, 2.5f)
        val SPEED = floatArrayOf(2.1f, 2.7f, 1.8f, 3.3f, 2.4f)
        val PHASE = floatArrayOf(0f, 1.7f, 3.1f, 4.4f, 5.6f)
        val STRAND_ALPHA = floatArrayOf(1f, 0.55f, 0.45f, 0.32f, 0.24f)
        val STRAND_BANDS = arrayOf(intArrayOf(1, 2, 3), intArrayOf(0, 1), intArrayOf(2, 3, 4), intArrayOf(4, 5), intArrayOf(5, 6))
        val END_STOPS = floatArrayOf(0f, 0.1f, 0.9f, 1f)
    }
}
