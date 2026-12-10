package dev.droidagent.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.droidagent.core.audio.AudioRoute
import dev.droidagent.core.audio.MicCapture
import dev.droidagent.core.audio.Pcm
import dev.droidagent.core.audio.SpeechPlayer
import dev.droidagent.core.live.LiveClient
import dev.droidagent.core.live.LiveConfig
import dev.droidagent.core.live.LiveProtocol.Event

/**
 * The assistant engine: the only thing the UI talks to.
 * Call [start] / [stop] from the main thread; watch [state]; read [micLevel] / [speechLevel] per frame.
 */
object Assistant {
    val state = Observable(AssistantState())

    /** 0..1, updated ~25×/s while listening. */
    @Volatile var micLevel = 0f
        private set

    /** 0..1, updated as speech audio is played. */
    @Volatile var speechLevel = 0f
        private set

    /** Number of live vocal frequency bands published for visualizers. */
    const val SPECTRUM_BANDS = Pcm.BAND_COUNT

    /** 7 vocal frequency bands (0..1), updated alongside [micLevel]. */
    val micBands = FloatArray(SPECTRUM_BANDS)

    /** 7 vocal frequency bands (0..1), updated alongside [speechLevel]. */
    val speechBands = FloatArray(SPECTRUM_BANDS)

    val isActive: Boolean get() = state.value.phase != Phase.Idle

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var session: Session? = null

    fun start(context: Context) {
        if (session != null) return
        val app = context.applicationContext
        val problem = when {
            !AssistantRole.hasApiKey() -> "Add GEMINI_API_KEY to .env and rebuild."
            !AssistantRole.hasMicrophone(app) -> "Microphone permission is needed."
            else -> null
        }
        if (problem != null) {
            state.set(AssistantState(error = problem))
            return
        }
        state.set(AssistantState(phase = Phase.Connecting))
        session = Session(app, AssistantSettings(app).voice).also { it.open() }
    }

    fun stop() = end(error = null)

    fun toggle(context: Context) = if (isActive) stop() else start(context)

    private fun end(error: String?) {
        val ending = session ?: return
        session = null
        ending.close()
        micLevel = 0f
        speechLevel = 0f
        micBands.fill(0f)
        speechBands.fill(0f)
        state.set(state.value.copy(phase = Phase.Idle, error = error))
    }

    /** One conversation. Callbacks from a session that has already ended are ignored. */
    private class Session(context: Context, voice: String) {
        private val route = AudioRoute(context)
        private val player = SpeechPlayer(
            onSpeaking = { speaking -> onMain { setPhase(if (speaking) Phase.Speaking else Phase.Listening) } },
            onLevel = { level, bands ->
                if (isCurrent) {
                    speechLevel = level
                    bands.copyInto(speechBands)
                }
            },
        )
        private val client = LiveClient(
            voice = voice,
            onEvent = ::onEvent,
            onError = { message -> onMain { end(message) } },
        )
        private val mic = MicCapture(onError = { message -> onMain { end(message) } }) { pcm, level, bands ->
            if (isCurrent) {
                micLevel = level
                bands.copyInto(micBands)
                client.sendAudio(pcm)
            }
        }
        private val idleTimeout = Runnable { if (isCurrent) stop() }
        private var newExchange = false

        private val isCurrent get() = session === this

        fun open() {
            route.acquire()
            player.start()
            try {
                mic.start()
            } catch (e: RuntimeException) {
                main.post { end("Microphone unavailable: ${e.message}") }
                return
            }
            client.connect()
            touch()
        }

        fun close() {
            main.removeCallbacks(idleTimeout)
            mic.stop()
            player.stop()
            client.close()
            route.release()
        }

        private fun onEvent(event: Event) {
            when (event) {
                is Event.Audio -> player.enqueue(event.base64Pcm)
                Event.Interrupted -> {
                    player.interrupt()
                    onMain { newExchange = true }
                }
                Event.Ready -> onMain { setPhase(Phase.Listening) }
                Event.TurnComplete -> onMain { newExchange = true }
                is Event.UserText -> onMain { appendText(user = event.text) }
                is Event.AssistantText -> onMain { appendText(assistant = event.text) }
                else -> Unit
            }
        }

        private fun appendText(user: String = "", assistant: String = "") {
            touch()
            var current = state.value
            if (newExchange && user.isNotEmpty()) {
                current = current.copy(userText = "", assistantText = "")
                newExchange = false
            }
            state.set(current.copy(userText = current.userText + user, assistantText = current.assistantText + assistant))
        }

        private fun setPhase(phase: Phase) {
            touch()
            if (state.value.phase != Phase.Idle) state.set(state.value.copy(phase = phase))
        }

        /** Any activity pushes the idle shutdown back. */
        private fun touch() {
            main.removeCallbacks(idleTimeout)
            main.postDelayed(idleTimeout, LiveConfig.IDLE_TIMEOUT_MS)
        }

        private fun onMain(block: () -> Unit) = main.post { if (isCurrent) block() }
    }
}
