package dev.droidagent.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.droidagent.R
import dev.droidagent.core.Assistant
import dev.droidagent.core.AssistantState
import dev.droidagent.core.Phase
import kotlin.math.abs

/**
 * The assistant on screen, in either of its two resting modes (see docs/UI_SPEC.md):
 *
 * - **Sheet**: borderless ink directly on the screen over a full-bleed fog tinted to match
 *   the app behind, with a single left-aligned caption column and woven multi-strand line.
 * - **Orb**: the same strands condensed to an edge-docked mark with a map-label halo caption
 *   and zero container or border.
 *
 * Every change between hidden, sheet, and orb is one continuous animation. The stage fills its
 * window; in orb mode, [orbBounds] is the only part that should receive touches.
 */
class Stage(
    context: Context,
    private val tokens: Tokens,
    private val appearance: Appearance,
    private val allowOrb: Boolean,
    private val listener: Listener,
) : FrameLayout(context) {

    interface Listener {
        /** The user tapped the line: start or end the conversation. */
        fun onLineTapped()
        /** The exit animation finished; the host can go away now. */
        fun onExited() = Unit
        /** The orb moved or the mode changed: touchable area is different. */
        fun onTouchAreaChanged() = Unit
    }

    enum class Mode { Sheet, Orb }

    var mode = Mode.Sheet
        private set

    private val palette = Palette(context, tokens, appearance)
    private var scheme = Scheme.over(tokens.surface)
    private val presence = Presence()
    private val wave = Wave(tokens)

    // Animated state.
    private var reveal = 0f // 0 hidden … 1 shown
    private var morph = 0f // 0 sheet … 1 orb
    private val orb = RectF()
    private var transition: Animator? = null
    private var orbMotion: Animator? = null

    // Geometry, recomputed on size and inset changes.
    private var top = 0
    private var bottom = 0
    private var lineY = 0f
    private var lineHalf = 0f

    // Adaptive full-bleed fog rising from the bottom edge.
    private var fogTarget = 0f
    private val fogTop = Spring(Tokens.Motion.STATE_STIFFNESS)
    private var fogPlaced = false
    private val fog = Paint()
    private val fogMatrix = Matrix()
    private var fogColor = 0
    private var failed = false

    // Touch.
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var grabX = 0f
    private var grabY = 0f
    private var onOrb = false
    private var onBand = false
    private var dragging = false
    private var swipedToOrb = false

    // Captions and status.
    private fun label(text: String) = context.text(tokens, tokens.textLabel, scheme.muted, Tokens.medium).apply {
        this.text = text
        isAllCaps = true
        letterSpacing = 0.08f
    }

    private val userLabel = label(context.getString(R.string.caption_you))
    private val userText = context.text(tokens, tokens.textBody).apply {
        setLineSpacing(0f, 1.25f)
    }
    private val assistantLabel = label(context.getString(R.string.app_name))
    private val assistantText = context.text(tokens, tokens.textAssistant).apply {
        setLineSpacing(0f, 1.3f)
        letterSpacing = -0.01f
    }

    private fun block(label: TextView, text: TextView) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(label, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        addView(text, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = tokens.captionLabelGap
        })
        visibility = View.GONE
    }

    private val userBlock = block(userLabel, userText)
    private val assistantBlock = block(assistantLabel, assistantText)

    private val captions = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.BOTTOM
        minimumHeight = tokens.captionsHeight
        addView(userBlock, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        addView(assistantBlock, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = tokens.captionBlockGap
        })
    }

    /** Shows the latest lines; older ones fade out through the top edge. Never takes touches. */
    private val captionScroll = object : ScrollView(context) {
        override fun onTouchEvent(ev: MotionEvent) = false
        override fun onInterceptTouchEvent(ev: MotionEvent) = false
    }.apply {
        isVerticalScrollBarEnabled = false
        isVerticalFadingEdgeEnabled = true
        setFadingEdgeLength(tokens.fogFeather.toInt() / 2)
        overScrollMode = OVER_SCROLL_NEVER
        addView(captions, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        setOnScrollChangeListener { _, _, _, _, _ -> updateFogTarget() }
    }

    private val status = context.text(tokens, tokens.textValue).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private val orbCaption = HaloText(context).apply {
        typeface = Tokens.regular
        setTextSize(TypedValue.COMPLEX_UNIT_PX, tokens.textBody)
        includeFontPadding = false
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setLineSpacing(0f, 1.2f)
        haloWidth = tokens.halo
    }

    private var unsubscribe: (() -> Unit)? = null

    init {
        setWillNotDraw(false)
        clipChildren = false
        addView(captionScroll, LayoutParams(LayoutParams.MATCH_PARENT, tokens.captionsHeight, Gravity.BOTTOM))
        addView(status, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        addView(orbCaption, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        presence.followAssistant(this)
        applyReveal()
    }

    // ---- Public API -------------------------------------------------------------------------

    /** Retint the fog and ink to harmonize with the app behind the assistant. */
    fun matchBackdrop(color: Int) {
        scheme = Scheme.over(color)
        fogColor = 0
        render(Assistant.state.value)
        invalidate()
    }

    /** Rise from the bottom edge into the sheet. */
    fun enter() {
        mode = Mode.Sheet
        morph = 0f
        performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        animate(reveal, 1f, Tokens.Motion.ENTER_MS, Tokens.Motion.arrive) { reveal = it; applyReveal() }
    }

    /** Fully shown with no entrance (the app's own screen). */
    fun show() {
        reveal = 1f
        applyReveal()
    }

    /** Sink back into the bottom edge, then tell the host. */
    fun exit() {
        performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        animate(reveal, 0f, Tokens.Motion.EXIT_MS, Tokens.Motion.leave, onEnd = listener::onExited) {
            reveal = it
            applyReveal()
        }
    }

    fun setMode(target: Mode) {
        if (target == mode || (target == Mode.Orb && !allowOrb)) return
        mode = target
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        if (target == Mode.Orb) dockOrb(animated = false)
        animate(
            morph,
            if (target == Mode.Orb) 1f else 0f,
            Tokens.Motion.MORPH_MS,
            Tokens.Motion.glide,
            onEnd = listener::onTouchAreaChanged,
        ) { morph = it; applyReveal() }
    }

    /** The orb's bounds in window coordinates (padded slightly for comfortable taps). */
    fun orbBounds(out: Rect) {
        val pad = (4f * tokens.density).toInt()
        orb.roundOut(out)
        out.inset(-pad, -pad)
    }

    // ---- Lifecycle and layout ---------------------------------------------------------------

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        unsubscribe = Assistant.state.observe(::render)
        requestApplyInsets()
    }

    override fun onDetachedFromWindow() {
        unsubscribe?.invoke()
        unsubscribe = null
        transition?.cancel()
        orbMotion?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val bars = insets.getInsets(WindowInsets.Type.systemBars())
        top = bars.top
        bottom = bars.bottom
        layoutParts(width, height)
        requestLayout()
        return insets
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = layoutParts(w, h)

    private fun layoutParts(w: Int, h: Int) {
        if (w == 0 || h == 0) return
        val colW = minOf(w - 2 * tokens.captionSide, tokens.captionMaxWidth).coerceAtLeast(0)
        val side = (w - colW) / 2
        captions.setPadding(side, 0, side, 0)
        lineHalf = colW / 2f

        status.layoutParams = (status.layoutParams as LayoutParams).apply {
            bottomMargin = bottom + tokens.statusArea / 3
            leftMargin = side
            rightMargin = side
        }
        captionScroll.layoutParams = (captionScroll.layoutParams as LayoutParams).apply {
            bottomMargin = bottom + tokens.statusArea + tokens.lineArea + tokens.captionGap
        }
        lineY = h - bottom - tokens.statusArea - tokens.lineArea / 2f
        dockOrb(animated = false)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        updateFogTarget()
        placeOrbCaption()
    }

    private fun updateFogTarget() {
        val first = when {
            userBlock.visibility == View.VISIBLE -> userBlock
            assistantBlock.visibility == View.VISIBLE -> assistantBlock
            else -> null
        }
        fogTarget = if (first == null) {
            lineY - tokens.lineArea / 2f - tokens.fogPad
        } else {
            captionScroll.top + (first.top - captionScroll.scrollY).coerceAtLeast(0) - tokens.fogPad
        }
        if (!fogPlaced && height > 0) {
            fogTop.value = fogTarget
            fogPlaced = true
        }
        invalidate()
    }

    // ---- Drawing ----------------------------------------------------------------------------

    /** Behind the captions: full-bleed eased fog tinted to the app behind. */
    override fun onDraw(canvas: Canvas) {
        val moving = presence.step()
        val fogY = fogTop.step(fogTarget, presence.dt)
        val sheet = reveal * (1f - morph)
        if (sheet > 0f) drawFog(canvas, fogY, sheet)
        if (moving || !fogTop.settled || transition?.isRunning == true || orbMotion?.isRunning == true) {
            postInvalidateOnAnimation()
        } else {
            presence.pause()
        }
    }

    private fun drawFog(canvas: Canvas, fogY: Float, sheet: Float) {
        val y0 = fogY - tokens.fogFeather
        val sink = (height - y0) * ((1f - reveal) + morph * SINK_ON_MORPH)
        val drawTop = y0 + sink
        if (drawTop >= height) return
        if (fogColor != scheme.backdrop || fog.shader == null) {
            fogColor = scheme.backdrop
            val colors = IntArray(FOG_STOPS) { i ->
                val x = i / (FOG_STOPS - 1f)
                withAlpha(fogColor, (FOG_MAX * x * x * (3 - 2 * x) * 255).toInt())
            }
            val pos = FloatArray(FOG_STOPS) { it / (FOG_STOPS - 1f) }
            fog.shader = LinearGradient(0f, 0f, 0f, tokens.fogFeather, colors, pos, Shader.TileMode.CLAMP)
        }
        fogMatrix.setTranslate(0f, drawTop)
        fog.shader.setLocalMatrix(fogMatrix)
        fog.alpha = (sheet * 255).toInt().coerceIn(0, 255)
        canvas.drawRect(0f, drawTop, width.toFloat(), height.toFloat(), fog)
    }

    /** In front of the captions: the woven strand line, morphing seamlessly into the orb mark. */
    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val light = palette.light(presence.time, scheme)
        val cx = lerp(width / 2f, orb.centerX(), morph)
        val cy = lerp(lineY, orb.centerY(), morph)
        val half = lerp(lineHalf, tokens.orbSize * ORB_LINE, morph) * reveal
        val amp = lerp(tokens.lineArea / 2f - tokens.lineThick, tokens.orbSize * ORB_AMPLITUDE, morph)
        wave.draw(canvas, presence, cx, cy, half, amp, light, 1f, scheme.backdrop, smoothstep(ORB_HALO_FROM, 1f, morph))
    }

    private fun applyReveal() {
        captionScroll.alpha = reveal * (1f - morph)
        status.alpha = reveal * (1f - smoothstep(0f, 0.4f, morph))
        orbCaption.alpha = if (appearance.captionsInCopilot) reveal * smoothstep(ORB_APPEARS, 1f, morph) else 0f
        val dy = (1f - reveal) * tokens.gutter
        captionScroll.translationY = dy
        status.translationY = dy
        invalidate()
    }

    // ---- Content ----------------------------------------------------------------------------

    private fun render(state: AssistantState) {
        failed = state.error != null && state.phase == Phase.Idle
        status.text = if (failed) state.error else context.getString(
            when (state.phase) {
                Phase.Idle -> R.string.hint_idle
                Phase.Connecting -> R.string.hint_connecting
                Phase.Listening -> R.string.hint_listening
                Phase.Speaking -> R.string.hint_speaking
            },
        )
        status.setTextColor(if (failed) scheme.attention else scheme.muted)

        val user = state.userText.trim()
        val reply = state.assistantText.trim()
        userText.text = clip(user, USER_CHARS)
        assistantText.text = reply
        userBlock.visibility = if (user.isEmpty()) View.GONE else View.VISIBLE
        assistantBlock.visibility = if (reply.isEmpty()) View.GONE else View.VISIBLE
        (assistantBlock.layoutParams as LinearLayout.LayoutParams).topMargin =
            if (user.isEmpty()) 0 else tokens.captionBlockGap

        userLabel.setTextColor(scheme.muted)
        userText.setTextColor(scheme.muted)
        assistantLabel.setTextColor(palette.light(presence.time, scheme))
        assistantText.setTextColor(scheme.ink)

        captionScroll.post { captionScroll.smoothScrollTo(0, captions.height) }

        val latest = (if (state.phase == Phase.Speaking || user.isBlank()) reply else user)
        orbCaption.text = if (failed) state.error else latest.takeLast(ORB_CAPTION_CHARS).let {
            if (it.length < latest.length) "…$it" else it
        }
        orbCaption.setTextColor(if (failed) scheme.attention else scheme.ink)
        orbCaption.haloColor = scheme.backdrop
        contentDescription = status.text
        requestLayout()
    }

    private fun clip(s: String, n: Int) = if (s.length > n) "…" + s.takeLast(n).trimStart() else s

    /** Beside the orb, on whichever side faces the screen. */
    private fun placeOrbCaption() {
        val maxWidth = minOf(
            tokens.orbCaptionMax,
            (width * 0.62f).toInt(),
            width - tokens.orbSize - tokens.orbMargin * 3,
        ).coerceAtLeast(0)
        orbCaption.measure(
            MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        val w = orbCaption.measuredWidth
        val h = orbCaption.measuredHeight
        val onRight = orb.centerX() > width / 2f
        orbCaption.gravity = if (onRight) Gravity.END else Gravity.START
        val x = if (onRight) orb.left - tokens.orbMargin - w else orb.right + tokens.orbMargin
        val maxTop = (height - bottom - h - tokens.orbMargin).toFloat().coerceAtLeast(top.toFloat())
        val y = (orb.centerY() - h / 2f).coerceIn(top + tokens.orbMargin.toFloat(), maxTop)
        orbCaption.layout(x.toInt(), y.toInt(), x.toInt() + w, y.toInt() + h)
    }

    // ---- Orb placement ----------------------------------------------------------------------

    private fun dockedX(right: Boolean) =
        if (right) width - tokens.orbMargin - tokens.orbSize.toFloat() else tokens.orbMargin.toFloat()

    private fun minY() = top + tokens.orbMargin.toFloat()
    private fun maxY() = (height - bottom - tokens.orbMargin - tokens.orbSize.toFloat()).coerceAtLeast(minY())

    private fun dockOrb(animated: Boolean) {
        val x = dockedX(appearance.orbOnRight)
        val y = minY() + (maxY() - minY()) * appearance.orbY
        if (!animated) {
            setOrb(x, y)
            return
        }
        val fromX = orb.left
        val fromY = orb.top
        orbMotion?.cancel()
        orbMotion = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = Tokens.Motion.SNAP_MS
            interpolator = Tokens.Motion.arrive
            addUpdateListener { setOrb(lerp(fromX, x, it.animatedFraction), lerp(fromY, y, it.animatedFraction)) }
            addListener(whenDone { listener.onTouchAreaChanged() })
            start()
        }
    }

    private fun setOrb(x: Float, y: Float) {
        orb.set(x, y, x + tokens.orbSize, y + tokens.orbSize)
        placeOrbCaption()
        invalidate()
    }

    // ---- Touch ------------------------------------------------------------------------------

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                onOrb = mode == Mode.Orb && orb.contains(event.x, event.y)
                onBand = mode == Mode.Sheet && event.y >= lineY - tokens.lineArea
                grabX = event.x - orb.left
                grabY = event.y - orb.top
                dragging = false
                swipedToOrb = false
                if (onOrb) orbMotion?.cancel()
            }
            MotionEvent.ACTION_MOVE -> {
                if (onOrb && !dragging && moved(event)) dragging = true
                if (dragging) {
                    setOrb(event.x - grabX, event.y - grabY)
                } else if (onBand && allowOrb && !swipedToOrb && event.y - downY > slop * 2.5f) {
                    swipedToOrb = true
                    setMode(Mode.Orb)
                }
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) releaseOrb() else if (!swipedToOrb && !moved(event)) tap(event.y)
                dragging = false
                swipedToOrb = false
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) releaseOrb()
                dragging = false
                swipedToOrb = false
            }
        }
        return true
    }

    private fun moved(event: MotionEvent) = abs(event.x - downX) > slop || abs(event.y - downY) > slop

    private fun tap(y: Float) {
        when {
            mode == Mode.Orb -> if (onOrb) setMode(Mode.Sheet)
            y >= lineY - tokens.lineArea -> {
                performClick()
                listener.onLineTapped()
            }
            y < fogTop.value - tokens.fogFeather -> setMode(Mode.Orb)
        }
    }

    /** Thrown off the side ends the conversation; anywhere else snaps to the nearest edge. */
    private fun releaseOrb() {
        val cx = orb.centerX()
        if (cx < 0f || cx > width) {
            exit()
            return
        }
        appearance.orbOnRight = cx > width / 2f
        appearance.orbY = ((orb.top - minY()) / (maxY() - minY()).coerceAtLeast(1f)).coerceIn(0f, 1f)
        dockOrb(animated = true)
    }

    // ---- Helpers ----------------------------------------------------------------------------

    private fun animate(
        from: Float,
        to: Float,
        duration: Long,
        curve: TimeInterpolator,
        onEnd: () -> Unit = {},
        onFrame: (Float) -> Unit,
    ) {
        transition?.cancel()
        transition = ValueAnimator.ofFloat(from, to).apply {
            this.duration = duration
            interpolator = curve
            addUpdateListener { onFrame(it.animatedValue as Float) }
            addListener(whenDone(onEnd))
            start()
        }
        invalidate()
    }

    private fun whenDone(block: () -> Unit) = object : AnimatorListenerAdapter() {
        private var cancelled = false
        override fun onAnimationCancel(animation: Animator) { cancelled = true }
        override fun onAnimationEnd(animation: Animator) { if (!cancelled) block() }
    }

    private companion object {
        const val SINK_ON_MORPH = 0.6f
        const val ORB_APPEARS = 0.45f
        const val ORB_HALO_FROM = 0.35f
        const val ORB_LINE = 0.40f
        const val ORB_AMPLITUDE = 0.30f
        const val FOG_MAX = 0.97f
        const val FOG_STOPS = 8
        const val USER_CHARS = 140
        const val ORB_CAPTION_CHARS = 90

        fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

        fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
            val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
            return t * t * (3 - 2 * t)
        }

        fun withAlpha(color: Int, alpha: Int): Int =
            Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
    }
}
