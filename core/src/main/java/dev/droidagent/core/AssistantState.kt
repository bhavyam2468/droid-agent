package dev.droidagent.core

enum class Phase { Idle, Connecting, Listening, Speaking }

/** Everything the UI needs to render the assistant. Audio levels are read separately per frame. */
data class AssistantState(
    val phase: Phase = Phase.Idle,
    /** What the user said in the current exchange. */
    val userText: String = "",
    /** What the assistant is saying in the current exchange. */
    val assistantText: String = "",
    /** Set when the last session ended because something went wrong. */
    val error: String? = null,
)
