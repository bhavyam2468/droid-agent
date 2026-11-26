package dev.droidagent.core.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Base64
import dev.droidagent.core.live.LiveConfig
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Plays the model's 24 kHz PCM as it streams in. Decoding and writing happen on a
 * dedicated thread so the socket reader never blocks on audio.
 */
internal class SpeechPlayer(
    private val onSpeaking: (Boolean) -> Unit,
    private val onLevel: (Float, FloatArray) -> Unit,
) {
    private val queue = LinkedBlockingQueue<String>()
    @Volatile private var running = false
    @Volatile private var generation = 0
    private var thread: Thread? = null

    fun start() {
        val minBuffer = AudioTrack.getMinBufferSize(
            LiveConfig.OUTPUT_SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(LiveConfig.OUTPUT_SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setBufferSizeInBytes(minBuffer * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()

        running = true
        thread = Thread({ loop(track) }, "speech-player").also { it.start() }
    }

    fun enqueue(base64Pcm: String) {
        queue.offer(base64Pcm)
    }

    /** Barge-in: drop everything queued or buffered, immediately. */
    fun interrupt() {
        queue.clear()
        generation++
    }

    fun stop() {
        running = false
        queue.clear()
        thread = null
    }

    private fun loop(track: AudioTrack) {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
        track.play()
        var seenGeneration = generation
        var framesWritten = 0L
        var speaking = false
        val bands = FloatArray(Pcm.BAND_COUNT)
        val silentBands = FloatArray(Pcm.BAND_COUNT)

        while (running) {
            if (seenGeneration != generation) {
                seenGeneration = generation
                track.pause()
                track.flush()
                track.play()
                framesWritten = 0
            }
            val chunk = queue.poll(IDLE_POLL_MS, TimeUnit.MILLISECONDS)
            if (chunk == null) {
                val drained = (track.playbackHeadPosition.toLong() and 0xFFFFFFFFL) >= framesWritten
                if (speaking && (drained || seenGeneration != generation)) {
                    speaking = false
                    onLevel(0f, silentBands)
                    onSpeaking(false)
                }
                continue
            }
            val pcm = Base64.decode(chunk, Base64.DEFAULT)
            if (!speaking) {
                speaking = true
                onSpeaking(true)
            }
            Pcm.spectrum(pcm, pcm.size, LiveConfig.OUTPUT_SAMPLE_RATE, bands)
            onLevel(Pcm.level(pcm), bands)
            val written = track.write(pcm, 0, pcm.size)
            if (written > 0) framesWritten += written / 2
        }
        track.stop()
        track.release()
        if (speaking) onSpeaking(false)
    }

    private companion object {
        const val IDLE_POLL_MS = 60L
    }
}
