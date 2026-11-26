package dev.droidagent.ui

import android.content.Context
import android.graphics.Typeface
import android.view.animation.PathInterpolator
import dev.droidagent.R

/**
 * The design system. Colors and sizes come from resources (so light/dark is automatic);
 * typefaces, proportions and motion are defined here. UI code reads only from this.
 */
class Tokens(context: Context) {
    private val res = context.resources

    val surface = context.getColor(R.color.surface)
    val ink = context.getColor(R.color.ink)
    val muted = context.getColor(R.color.muted)
    val glass = context.getColor(R.color.glass)
    val glassStroke = context.getColor(R.color.glass_stroke)

    /** Reserved for problems and things that need the user. Nothing else uses it. */
    val attention = context.getColor(R.color.attention)

    val density = res.displayMetrics.density
    val gutter = res.getDimensionPixelSize(R.dimen.gutter)
    val rowHeight = res.getDimensionPixelSize(R.dimen.row_height)
    val radiusRounded = res.getDimension(R.dimen.radius_rounded)

    val lineArea = res.getDimensionPixelSize(R.dimen.line_area)
    val statusArea = res.getDimensionPixelSize(R.dimen.status_area)
    val captionsHeight = res.getDimensionPixelSize(R.dimen.captions_height)
    val captionGap = res.getDimensionPixelSize(R.dimen.caption_gap)
    val captionSide = res.getDimensionPixelSize(R.dimen.caption_side)
    val captionMaxWidth = res.getDimensionPixelSize(R.dimen.caption_max_width)
    val captionBlockGap = res.getDimensionPixelSize(R.dimen.caption_block_gap)
    val captionLabelGap = res.getDimensionPixelSize(R.dimen.caption_label_gap)
    val fogFeather = res.getDimension(R.dimen.fog_feather)
    val fogPad = res.getDimension(R.dimen.fog_pad)
    val lineThin = res.getDimension(R.dimen.line_thin)
    val lineThick = res.getDimension(R.dimen.line_thick)
    val strand = res.getDimension(R.dimen.strand)

    val orbSize = res.getDimensionPixelSize(R.dimen.orb_size)
    val orbMargin = res.getDimensionPixelSize(R.dimen.orb_margin)
    val orbCaptionMax = res.getDimensionPixelSize(R.dimen.orb_caption_max)
    val halo = res.getDimension(R.dimen.halo)

    val dropdownMaxHeight = res.getDimensionPixelSize(R.dimen.dropdown_max_height)
    val hueBarHeight = res.getDimensionPixelSize(R.dimen.hue_bar_height)
    val toggleWidth = res.getDimensionPixelSize(R.dimen.toggle_width)
    val toggleHeight = res.getDimensionPixelSize(R.dimen.toggle_height)
    val previewHeight = res.getDimensionPixelSize(R.dimen.preview_height)

    val textLabel = res.getDimension(R.dimen.text_label)
    val textValue = res.getDimension(R.dimen.text_value)
    val textBody = res.getDimension(R.dimen.text_body)
    val textAssistant = res.getDimension(R.dimen.text_assistant)
    val textTitle = res.getDimension(R.dimen.text_title)

    companion object Type {
        val regular: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    /** Motion. Every duration, curve and spring in the app. */
    object Motion {
        /** Voice level follower: quick to rise, slow to let go (seconds). */
        const val ATTACK = 0.05f
        const val RELEASE = 0.30f

        /** Spring stiffness for the line's control points (critically damped). Lower = lazier. */
        const val WAVE_STIFFNESS = 90f
        /** Spring stiffness for state blends (idle ↔ active, listening ↔ speaking). */
        const val STATE_STIFFNESS = 60f

        /** Seconds per breath while connecting. */
        const val BREATH_PERIOD = 1.6f
        /** Degrees per second the Spectrum hue drifts. */
        const val SPECTRUM_DRIFT = 10f

        const val PRESS_MS = 60L
        const val FADE_MS = 200L
        const val ENTER_MS = 460L
        const val MORPH_MS = 420L
        const val EXIT_MS = 300L
        const val SNAP_MS = 320L
        const val PAGE_MS = 320L

        /** Fast out, long settle: for things arriving. */
        val arrive = PathInterpolator(0.16f, 1f, 0.3f, 1f)
        /** Smooth both ends: for morphs between two resting states. */
        val glide = PathInterpolator(0.65f, 0f, 0.35f, 1f)
        /** For things leaving. */
        val leave = PathInterpolator(0.55f, 0f, 0.85f, 0.4f)
    }
}
