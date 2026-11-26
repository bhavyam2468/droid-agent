package dev.droidagent.core

import android.content.Context
import dev.droidagent.core.live.LiveConfig

/** User preferences. Reads never fail; a missing or corrupt store falls back to defaults. */
class AssistantSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("assistant", Context.MODE_PRIVATE)

    val voices: List<Pair<String, String>> get() = LiveConfig.VOICES

    var voice: String
        get() = prefs.getString(KEY_VOICE, null)
            ?.takeIf { name -> LiveConfig.VOICES.any { it.first == name } }
            ?: LiveConfig.DEFAULT_VOICE
        set(value) = prefs.edit().putString(KEY_VOICE, value).apply()

    private companion object {
        const val KEY_VOICE = "voice"
    }
}
