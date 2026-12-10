package dev.droidagent.core.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.util.Base64
import dev.droidagent.core.live.LiveConfig

/**
 * Streams 16 kHz mono PCM frames from the mic on a dedicated thread.
 * Uses the voice-communication source plus echo cancellation so the assistant's
 * own voice from the speaker doesn't count as the user barging in.
 */
internal class MicCapture(
    /** Called on the capture thread if the recorder dies mid-session (another app took the mic, etc). */
    private val onError: (String) -> Unit = {},
    private val onFrame: (base64Pcm: String, level: Float, bands: FloatArray) -> Unit,
) {
    @Volatile private var running = false
    private var thread: Thread? = null

    /** Throws SecurityException if RECORD_AUDIO is not granted. */
    @SuppressLint("MissingPermission")
    fun start() {
        val frameBytes = LiveConfig.INPUT_SAMPLE_RATE * LiveConfig.INPUT_FRAME_MS / 1000 * 2
        val minBuffer = AudioRecord.getMinBufferSize(
            LiveConfig.INPUT_SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            LiveConfig.INPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuffer, frameBytes * 4),
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IllegalStateException("Microphone unavailable")
        }
        val effects = listOfNotNull(
            if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(record.audioSessionId) else null,
            if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(record.audioSessionId) else null,
        ).onEach { it.enabled = true }

        running = true
        thread = Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
            val buffer = ByteArray(frameBytes)
            val bands = FloatArray(Pcm.BAND_COUNT)
            record.startRecording()
            while (running) {
                val read = record.read(buffer, 0, frameBytes)
                if (read == 0) continue
                if (read < 0) {
                    // An error code: the recorder won't recover, and retrying would spin a core.
                    if (running) onError("Microphone stopped (error $read)")
                    break
                }
                Pcm.spectrum(buffer, read, LiveConfig.INPUT_SAMPLE_RATE, bands)
                onFrame(Base64.encodeToString(buffer, 0, read, Base64.NO_WRAP), Pcm.level(buffer, read), bands)
            }
            record.stop()
            effects.forEach { it.release() }
            record.release()
        }, "mic-capture").also { it.start() }
    }

    fun stop() {
        running = false
        thread = null
    }
}
