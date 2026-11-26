package dev.droidagent.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView

/**
 * A frosted list that drops down from the row that opened it.
 * Options are (value, description) pairs; the selected one is ticked.
 */
class Dropdown(private val context: Context, private val tokens: Tokens) {

    fun show(anchor: View, options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(list)
        }
        val popup = PopupWindow(
            scroll,
            anchor.width,
            minOf(options.size * tokens.rowHeight, tokens.dropdownMaxHeight),
            true,
        ).apply {
            setBackgroundDrawable(android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = tokens.radiusRounded
                setColor(tokens.surface)
                setStroke(1, tokens.glassStroke)
            })
            elevation = tokens.gutter.toFloat()
            animationStyle = 0
            isClippingEnabled = true
        }

        var selectedRow: View? = null
        options.forEach { (value, description) ->
            val isSelected = value == selected
            val row = FrameLayout(context).apply {
                setPadding(tokens.gutter, 0, tokens.gutter, 0)
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(context.text(tokens, typeface = if (isSelected) Tokens.medium else Tokens.regular).apply {
                        text = value
                    })
                    addView(context.text(tokens, tokens.textValue, tokens.muted).apply {
                        text = description
                        setPadding(tokens.gutter / 2, 0, 0, 0)
                    })
                }, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER_VERTICAL or Gravity.START,
                ))
                if (isSelected) addView(context.text(tokens).apply { text = TICK }, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER_VERTICAL or Gravity.END,
                ))
                setOnClickListener {
                    onPick(value)
                    popup.dismiss()
                }
                pressable()
            }
            if (isSelected) selectedRow = row
            list.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, tokens.rowHeight))
        }

        popup.showAsDropDown(anchor, 0, 0, Gravity.START)

        // Open on the current choice, then unfold from the top edge.
        scroll.post { selectedRow?.let { scroll.scrollTo(0, it.top - tokens.rowHeight) } }
        scroll.alpha = 0f
        scroll.pivotY = 0f
        scroll.scaleY = UNFOLD_FROM
        scroll.animate().alpha(1f).scaleY(1f)
            .setInterpolator(Tokens.Motion.arrive).setDuration(Tokens.Motion.FADE_MS).start()
    }

    private companion object {
        const val TICK = "✓"
        const val UNFOLD_FROM = 0.94f
    }
}
