package dev.droidagent.ui

import android.graphics.Color

/** Colors for whatever the assistant is drawn over: ink flips to stay readable on any backdrop. */
data class Scheme(val backdrop: Int, val dark: Boolean, val ink: Int, val muted: Int, val attention: Int) {
    companion object {
        fun over(backdrop: Int): Scheme {
            val opaque = backdrop or 0xFF000000.toInt()
            val dark = Color.luminance(opaque) < DARK_BELOW
            val ink = if (dark) 0xFFF2F4FA.toInt() else 0xFF141720.toInt()
            val attention = if (dark) 0xFFFF8B7B.toInt() else 0xFFC8483A.toInt()
            return Scheme(opaque, dark, ink, blend(opaque, ink, MUTED), attention)
        }

        private const val DARK_BELOW = 0.4f
        private const val MUTED = 0.6f

        private fun blend(a: Int, b: Int, t: Float) = Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
        )
    }
}
