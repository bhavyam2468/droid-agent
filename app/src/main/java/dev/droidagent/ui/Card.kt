package dev.droidagent.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Building blocks for the app's own pages (setup, settings): a page with a back link and a
 * title, frosted cards of rows, section labels. Same proportions everywhere.
 */
object Card {

    /** A scrolling page. Returns the page and the column to add sections and cards to. */
    fun page(context: Context, tokens: Tokens, back: String?, onBack: () -> Unit, title: String, body: String? = null): Pair<View, LinearLayout> {
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, tokens.gutter * 2)
        }
        if (back != null) {
            column.addView(context.text(tokens, color = tokens.muted).apply {
                text = "‹  $back"
                setPadding(tokens.gutter, tokens.gutter, tokens.gutter, tokens.gutter)
                setOnClickListener { onBack() }
                pressable()
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        } else {
            column.addView(View(context), LinearLayout.LayoutParams(0, tokens.gutter * 3))
        }
        column.addView(context.text(tokens, tokens.textTitle).apply {
            text = title
            setPadding(tokens.gutter, tokens.gutter / 2, tokens.gutter, if (body == null) tokens.gutter else tokens.gutter / 2)
        })
        if (body != null) column.addView(context.text(tokens, color = tokens.muted).apply {
            text = body
            setLineSpacing(0f, 1.3f)
            setPadding(tokens.gutter, 0, tokens.gutter, tokens.gutter)
        })
        return ScrollView(context).apply {
            fitsSystemWindows = true
            addView(column)
        } to column
    }

    /** A small label above a card. */
    fun section(column: LinearLayout, tokens: Tokens, label: String) {
        column.addView(column.context.text(tokens, tokens.textValue, tokens.muted).apply {
            text = label
            setPadding(tokens.gutter * 2, tokens.gutter, tokens.gutter, tokens.gutter / 2)
        })
    }

    /** A frosted card in the column, with corners from the user's shape choice. */
    fun card(column: LinearLayout, tokens: Tokens, appearance: Appearance): LinearLayout {
        val context = column.context
        val radius = appearance.cornerRadius(Float.MAX_VALUE, tokens.gutter.toFloat(), tokens, context.display)
            .coerceAtMost(tokens.rowHeight / 2f)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = radius
                setColor(tokens.glass)
                setStroke(1, tokens.glassStroke)
            }
            clipToOutline = true
            column.addView(this, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = tokens.gutter
                marginEnd = tokens.gutter
            })
        }
    }

    /** Title on the left, value on the right. Returns the value view. */
    fun row(card: LinearLayout, tokens: Tokens, title: String, onClick: ((View) -> Unit)?): TextView {
        val value = card.context.text(tokens, tokens.textValue, tokens.muted).apply { gravity = Gravity.END }
        frame(card, tokens, title, value, onClick)
        return value
    }

    /** One option of a set; the selected one is ticked. */
    fun choice(card: LinearLayout, tokens: Tokens, title: String, selected: Boolean, onClick: () -> Unit) {
        val tick = card.context.text(tokens).apply { text = if (selected) TICK else "" }
        frame(card, tokens, title, tick) { onClick() }
    }

    /** An on/off row. */
    fun toggle(card: LinearLayout, tokens: Tokens, title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        val toggle = Toggle(card.context, tokens).apply { this.checked = checked }
        frame(card, tokens, title, toggle) {
            toggle.checked = !toggle.checked
            onChange(toggle.checked)
        }
    }

    fun divider(card: LinearLayout, tokens: Tokens) {
        card.addView(View(card.context).apply { setBackgroundColor(tokens.glassStroke) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                marginStart = tokens.gutter
                marginEnd = tokens.gutter
            })
    }

    private fun frame(card: LinearLayout, tokens: Tokens, title: String, end: View, onClick: ((View) -> Unit)?) {
        val row = FrameLayout(card.context).apply {
            setPadding(tokens.gutter, 0, tokens.gutter, 0)
            addView(context.text(tokens).apply { text = title }, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL or Gravity.START,
            ))
            addView(end, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL or Gravity.END,
            ))
            if (onClick != null) {
                setOnClickListener(onClick)
                pressable()
            }
        }
        card.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, tokens.rowHeight))
    }

    private const val TICK = "✓"
}
