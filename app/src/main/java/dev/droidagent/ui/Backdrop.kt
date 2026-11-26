package dev.droidagent.ui

import android.graphics.Bitmap
import android.graphics.Color

/** Finds the dominant color of the bottom of the screen behind the assistant, so the fog can match it. */
object Backdrop {
    fun dominantColor(shot: Bitmap?): Int? {
        if (shot == null || shot.width < 4 || shot.height < 4) return null
        return try {
            val readable = (if (shot.config == Bitmap.Config.HARDWARE) shot.copy(Bitmap.Config.ARGB_8888, false) else shot)
                ?: return null
            val top = (readable.height * (1f - REGION)).toInt()
            val region = Bitmap.createBitmap(readable, 0, top, readable.width, readable.height - top)
            val small = Bitmap.createScaledBitmap(region, COLS, ROWS, true)
            val px = IntArray(COLS * ROWS)
            small.getPixels(px, 0, COLS, 0, 0, COLS, ROWS)
            val counts = IntArray(4096)
            val r = LongArray(4096)
            val g = LongArray(4096)
            val b = LongArray(4096)
            for (c in px) {
                val k = ((c shr 20 and 0xF) shl 8) or ((c shr 12 and 0xF) shl 4) or (c shr 4 and 0xF)
                counts[k]++
                r[k] += (c shr 16 and 0xFF).toLong()
                g[k] += (c shr 8 and 0xFF).toLong()
                b[k] += (c and 0xFF).toLong()
            }
            val k = counts.indices.maxBy { counts[it] }
            val n = counts[k].toLong()
            Color.rgb((r[k] / n).toInt(), (g[k] / n).toInt(), (b[k] / n).toInt())
        } catch (e: RuntimeException) {
            null
        }
    }

    private const val REGION = 0.4f
    private const val COLS = 48
    private const val ROWS = 20
}
