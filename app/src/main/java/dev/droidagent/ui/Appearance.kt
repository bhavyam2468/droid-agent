package dev.droidagent.ui

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Color
import android.view.Display
import android.view.RoundedCorner

enum class ColorSource { Monochrome, Wallpaper, Custom, Spectrum }
enum class Corners { Phone, Rounded, Square }

/**
 * The few look-and-feel choices the user makes. Everything visual is derived from these
 * by [Palette] and [cornerRadius]; nothing else is user-tunable. Reads never fail.
 */
class Appearance(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("appearance", Context.MODE_PRIVATE)

    var colorSource: ColorSource
        get() = enumOr(prefs.getString(KEY_COLOR, null), ColorSource.Monochrome)
        set(value) = prefs.edit().putString(KEY_COLOR, value.name).apply()

    /** 0..360, used by [ColorSource.Custom]. */
    var hue: Float
        get() = prefs.getFloat(KEY_HUE, DEFAULT_HUE)
        set(value) = prefs.edit().putFloat(KEY_HUE, value).apply()

    var corners: Corners
        get() = enumOr(prefs.getString(KEY_CORNERS, null), Corners.Phone)
        set(value) = prefs.edit().putString(KEY_CORNERS, value.name).apply()

    var captionsInCopilot: Boolean
        get() = prefs.getBoolean(KEY_CAPTIONS, true)
        set(value) = prefs.edit().putBoolean(KEY_CAPTIONS, value).apply()

    /** Where the orb rests: which side (true = right) and how far down (0 top … 1 bottom). */
    var orbOnRight: Boolean
        get() = prefs.getBoolean(KEY_ORB_RIGHT, true)
        set(value) = prefs.edit().putBoolean(KEY_ORB_RIGHT, value).apply()

    var orbY: Float
        get() = prefs.getFloat(KEY_ORB_Y, 1f)
        set(value) = prefs.edit().putFloat(KEY_ORB_Y, value.coerceIn(0f, 1f)).apply()

    /**
     * Corner radius for something of [size] sitting [inset] away from the screen's corner.
     * "Match my phone" makes it concentric with the display's own rounded corner.
     */
    fun cornerRadius(
        size: Float,
        inset: Float,
        tokens: Tokens,
        display: Display?,
        rounded: Float = tokens.radiusRounded,
    ): Float = when (corners) {
        Corners.Square -> 0f
        Corners.Rounded -> minOf(rounded, size / 2)
        Corners.Phone -> {
            val screen = display?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius?.toFloat()
                ?: rounded
            (screen - inset).coerceIn(0f, size / 2)
        }
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: default

    private companion object {
        const val KEY_COLOR = "color"
        const val KEY_HUE = "hue"
        const val KEY_CORNERS = "corners"
        const val KEY_CAPTIONS = "captions_copilot"
        const val KEY_ORB_RIGHT = "orb_right"
        const val KEY_ORB_Y = "orb_y"
        const val DEFAULT_HUE = 210f
    }
}

/**
 * The assistant's light, derived from [Appearance]. Monochrome uses [Scheme.ink];
 * every hue is set to a calm saturation and a brightness that suits the backdrop.
 */
class Palette(context: Context, @Suppress("UNUSED_PARAMETER") tokens: Tokens, appearance: Appearance) {
    private val source = appearance.colorSource
    private val wallpaper = if (source == ColorSource.Wallpaper) wallpaperHue(context) else null
    private val hue: Float? = when (source) {
        ColorSource.Custom -> appearance.hue
        ColorSource.Wallpaper -> wallpaper
        else -> null
    }
    private val mono = source == ColorSource.Monochrome || (source == ColorSource.Wallpaper && wallpaper == null)

    /** True when Wallpaper was chosen but the wallpaper has no usable color. */
    val wallpaperFellBack = source == ColorSource.Wallpaper && wallpaper == null

    /** The light at [time] seconds, tuned to read on [scheme]'s backdrop. */
    fun light(time: Float, scheme: Scheme): Int =
        if (mono) scheme.ink else fromHue(hue ?: ((time * Tokens.Motion.SPECTRUM_DRIFT) % 360f), scheme.dark)

    private fun fromHue(h: Float, dark: Boolean) =
        if (dark) Color.HSVToColor(floatArrayOf(h, DARK_SATURATION, DARK_VALUE))
        else Color.HSVToColor(floatArrayOf(h, LIGHT_SATURATION, LIGHT_VALUE))

    private fun wallpaperHue(context: Context): Float? {
        val colors = try {
            WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        } catch (e: RuntimeException) {
            null
        } ?: return null
        val hsv = FloatArray(3)
        Color.colorToHSV(colors.primaryColor.toArgb(), hsv)
        // A black, white or grey wallpaper has no hue worth taking.
        return if (hsv[1] < MIN_SATURATION || hsv[2] < MIN_VALUE) null else hsv[0]
    }

    private companion object {
        const val DARK_SATURATION = 0.45f
        const val DARK_VALUE = 1f
        const val LIGHT_SATURATION = 0.7f
        const val LIGHT_VALUE = 0.6f
        const val MIN_SATURATION = 0.15f
        const val MIN_VALUE = 0.15f
    }
}
