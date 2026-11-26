package dev.droidagent.core.live

import org.json.JSONArray
import org.json.JSONObject

/** Builds outgoing Gemini Live messages and decodes incoming ones. Pure JSON, no I/O. */
internal object LiveProtocol {

    fun setup(voice: String, resumeHandle: String?): String = JSONObject()
        .put("setup", JSONObject()
            .put("model", "models/${LiveConfig.model}")
            .put("generationConfig", JSONObject()
                .put("responseModalities", JSONArray().put("AUDIO"))
                .put("speechConfig", JSONObject()
                    .put("voiceConfig", JSONObject()
                        .put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice)))))
            .put("systemInstruction", JSONObject()
                .put("parts", JSONArray().put(JSONObject().put("text", LiveConfig.SYSTEM_INSTRUCTION))))
            .put("inputAudioTranscription", JSONObject())
            .put("outputAudioTranscription", JSONObject())
            .put("contextWindowCompression", JSONObject().put("slidingWindow", JSONObject()))
            .put("sessionResumption", JSONObject().apply { resumeHandle?.let { put("handle", it) } }))
        .toString()

    /** Hot path: built by hand — base64 never needs JSON escaping. */
    fun audio(base64Pcm: String): String =
        """{"realtimeInput":{"audio":{"mimeType":"${LiveConfig.INPUT_MIME}","data":"$base64Pcm"}}}"""

    sealed interface Event {
        data object Ready : Event
        class Audio(val base64Pcm: String) : Event
        data object Interrupted : Event
        data object TurnComplete : Event
        class UserText(val text: String) : Event
        class AssistantText(val text: String) : Event
        class ResumeHandle(val handle: String) : Event
        data object GoAway : Event
    }

    /** One server message can carry several events. */
    fun parse(raw: String): List<Event> {
        val msg = JSONObject(raw)
        val events = ArrayList<Event>(2)
        if (msg.has("setupComplete")) events += Event.Ready
        msg.optJSONObject("serverContent")?.let { content ->
            content.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
                for (i in 0 until parts.length()) {
                    parts.optJSONObject(i)?.optJSONObject("inlineData")?.optString("data")
                        ?.takeIf { it.isNotEmpty() }?.let { events += Event.Audio(it) }
                }
            }
            content.optJSONObject("inputTranscription")?.optString("text")
                ?.takeIf { it.isNotEmpty() }?.let { events += Event.UserText(it) }
            content.optJSONObject("outputTranscription")?.optString("text")
                ?.takeIf { it.isNotEmpty() }?.let { events += Event.AssistantText(it) }
            if (content.optBoolean("interrupted")) events += Event.Interrupted
            if (content.optBoolean("turnComplete")) events += Event.TurnComplete
        }
        msg.optJSONObject("sessionResumptionUpdate")?.let { update ->
            val handle = update.optString("newHandle")
            if (update.optBoolean("resumable") && handle.isNotEmpty()) events += Event.ResumeHandle(handle)
        }
        if (msg.has("goAway")) events += Event.GoAway
        return events
    }
}
