package dev.droidagent.core.live

import dev.droidagent.core.BuildConfig

/** Every Gemini Live constant lives here. */
object LiveConfig {
    const val ENDPOINT =
        "wss://generativelanguage.googleapis.com/ws/" +
            "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

    val apiKey: String get() = BuildConfig.GEMINI_API_KEY
    val model: String get() = BuildConfig.GEMINI_LIVE_MODEL

    const val INPUT_SAMPLE_RATE = 16_000
    const val OUTPUT_SAMPLE_RATE = 24_000
    const val INPUT_MIME = "audio/pcm;rate=$INPUT_SAMPLE_RATE"

    /** Mic frame sent per WebSocket message. 40 ms keeps latency low without flooding the socket. */
    const val INPUT_FRAME_MS = 40

    /** End the session after this much silence on both sides, to keep free-tier usage low. */
    const val IDLE_TIMEOUT_MS = 30_000L

    const val SYSTEM_INSTRUCTION =
        "You are a voice assistant living on the user's Android phone. " +
            "Speak naturally and keep replies short — one or two sentences unless asked for more. " +
            "You cannot operate the phone yet; if asked to, say that ability is coming soon."

    const val DEFAULT_VOICE = "Kore"

    /** Prebuilt voices with their documented character. */
    val VOICES: List<Pair<String, String>> = listOf(
        "Zephyr" to "bright", "Puck" to "upbeat", "Charon" to "informative",
        "Kore" to "firm", "Fenrir" to "excitable", "Leda" to "youthful",
        "Orus" to "firm", "Aoede" to "breezy", "Callirrhoe" to "easy-going",
        "Autonoe" to "bright", "Enceladus" to "breathy", "Iapetus" to "clear",
        "Umbriel" to "easy-going", "Algieba" to "smooth", "Despina" to "smooth",
        "Erinome" to "clear", "Algenib" to "gravelly", "Rasalgethi" to "informative",
        "Laomedeia" to "upbeat", "Achernar" to "soft", "Alnilam" to "firm",
        "Schedar" to "even", "Gacrux" to "mature", "Pulcherrima" to "forward",
        "Achird" to "friendly", "Zubenelgenubi" to "casual", "Vindemiatrix" to "gentle",
        "Sadachbia" to "lively", "Sadaltager" to "knowledgeable", "Sulafat" to "warm",
    )
}
