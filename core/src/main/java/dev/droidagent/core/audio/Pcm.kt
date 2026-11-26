package dev.droidagent.core.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

internal object Pcm {
    const val BAND_COUNT = 7

    /** Center frequencies (Hz) spanning speech fundamentals, formants, and sibilance. */
    private val BAND_FREQS = floatArrayOf(140f, 280f, 520f, 920f, 1600f, 2700f, 4400f)
    private val BAND_GAINS = floatArrayOf(3.8f, 4.2f, 4.8f, 5.4f, 6.2f, 7.2f, 8.5f)

    /** RMS of 16-bit little-endian PCM, normalized and lightly boosted into 0..1 for visuals. */
    fun level(bytes: ByteArray, length: Int = bytes.size): Float {
        val samples = length / 2
        if (samples == 0) return 0f
        var sum = 0.0
        var i = 0
        while (i + 1 < length) {
            val s = ((bytes[i + 1].toInt() shl 8) or (bytes[i].toInt() and 0xFF)).toShort().toDouble()
            sum += s * s
            i += 2
        }
        val rms = sqrt(sum / samples) / Short.MAX_VALUE
        return (rms * LEVEL_GAIN).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Lightweight Goertzel energy across [BAND_COUNT] vocal frequency bands (0..1 each).
     * Runs in microseconds on 20–40 ms PCM frames with zero heap allocations.
     */
    fun spectrum(bytes: ByteArray, length: Int, sampleRate: Int, out: FloatArray) {
        val samples = length / 2
        if (samples < 8 || out.size < BAND_COUNT) {
            for (b in 0 until minOf(out.size, BAND_COUNT)) out[b] = 0f
            return
        }
        val invScale = 1.0 / (Short.MAX_VALUE * samples * 0.5)
        for (b in 0 until BAND_COUNT) {
            val freq = BAND_FREQS[b].toDouble()
            if (freq >= sampleRate * 0.48) {
                out[b] = 0f
                continue
            }
            val omega = 2.0 * PI * freq / sampleRate
            val coeff = 2.0 * cos(omega)
            var q1 = 0.0
            var q2 = 0.0
            var i = 0
            while (i + 1 < length) {
                val sample = ((bytes[i + 1].toInt() shl 8) or (bytes[i].toInt() and 0xFF)).toShort().toDouble()
                val q0 = coeff * q1 - q2 + sample
                q2 = q1
                q1 = q0
                i += 2
            }
            val power = (q1 * q1 + q2 * q2 - q1 * q2 * coeff).coerceAtLeast(0.0)
            val mag = sqrt(power) * invScale
            out[b] = (sqrt(mag) * BAND_GAINS[b]).toFloat().coerceIn(0f, 1f)
        }
    }

    private const val LEVEL_GAIN = 4.0
}
