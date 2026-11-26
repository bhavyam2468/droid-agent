package dev.droidagent.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.widget.TextView

/** Text with a solid outline in [haloColor] behind its glyphs, like a map label: readable over anything, no box. WRAP_CONTENT height only. */
class HaloText(context: Context) : TextView(context) {
    var haloColor = Color.TRANSPARENT
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    var haloWidth = 0f
        set(value) {
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val l = layout
        if (l != null && haloWidth > 0f && Color.alpha(haloColor) > 0) {
            val p = paint
            val style = p.style
            val width = p.strokeWidth
            val join = p.strokeJoin
            p.style = Paint.Style.STROKE
            p.strokeWidth = haloWidth * 2
            p.strokeJoin = Paint.Join.ROUND
            p.color = haloColor
            canvas.save()
            canvas.translate(compoundPaddingLeft.toFloat(), extendedPaddingTop.toFloat())
            l.draw(canvas)
            canvas.restore()
            p.style = style
            p.strokeWidth = width
            p.strokeJoin = join
        }
        super.onDraw(canvas)
    }
}
