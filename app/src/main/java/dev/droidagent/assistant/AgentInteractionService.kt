package dev.droidagent.assistant

import android.service.voice.VoiceInteractionService

/** Registers the app as a system assistant. The platform keeps it bound while the role is held. */
class AgentInteractionService : VoiceInteractionService()
