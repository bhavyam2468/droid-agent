package dev.droidagent.ui

import android.animation.ValueAnimator
import dev.droidagent.core.Assistant
import dev.droidagent.core.Phase
import kotlin.math.PI
import kotlin.math.sin

/**
 * The assistant's current energy, smoothed against real time. Every animated surface owns one
 * and steps it once per frame; because they share the same physics, they move as one.
 *
 * @param voice where the raw voice level comes from (the engine by default; previews fake it).
 */
class Presence(private val voice: (Phase) -> Float = DEFAULT_VOICE) {
    var phase: Phase = Phase.Idle

    /** Smoothed voice level, 0..1. */
    val level: Float get() = levelSpring.value

    /** 1 while a session is alive, 0 when idle. */
    val energy: Float get() = energySpring.value

    /** 1 while it speaks. */
    val speaking: Float get() = speakingSpring.value

    /** 1 while connecting. */
    val connecting: Float get() = connectingSpring.value

    /** 0..1, a slow breath used while connecting. */
    val breath: Float get() = connectingSpring.value * (0.5f - 0.5f * sin(time / Tokens.Motion.BREATH_PERIOD * 2 * PI.toFloat()))

    /** Smoothed per-band vocal energy (length = [Assistant.SPECTRUM_BANDS], each 0..1). */
    val bands = FloatArray(Assistant.SPECTRUM_BANDS)

    /** Seconds since creation, and the length of the last frame. */
    var time = 0f
        private set
    var dt = 0f
        private set

    /** False when the user has turned animations off: surfaces should stay still. */
    val motion: Boolean get() = ValueAnimator.areAnimatorsEnabled()

    private val useEngineSpectrum = voice === DEFAULT_VOICE
    private val envelope = Envelope(Tokens.Motion.ATTACK, Tokens.Motion.RELEASE)
    private val levelSpring = Spring(Tokens.Motion.WAVE_STIFFNESS)
    private val energySpring = Spring(Tokens.Motion.STATE_STIFFNESS)
    private val speakingSpring = Spring(Tokens.Motion.STATE_STIFFNESS)
    private val connectingSpring = Spring(Tokens.Motion.STATE_STIFFNESS)
    private val bandEnvelopes = Array(Assistant.SPECTRUM_BANDS) {
        Envelope(Tokens.Motion.ATTACK * (0.85f + 0.08f * it), Tokens.Motion.RELEASE * (1.15f - 0.06f * it))
    }
    private val bandSprings = Array(Assistant.SPECTRUM_BANDS) {
        Spring(Tokens.Motion.WAVE_STIFFNESS * (0.85f + 0.07f * it))
    }
    private var lastNanos = 0L

    /** Advance to now. Returns true while anything is still moving. */
    fun step(): Boolean {
        val now = System.nanoTime()
        dt = if (lastNanos == 0L) 0f else ((now - lastNanos) / 1e9f).coerceAtMost(MAX_DT)
        lastNanos = now
        time += dt

        val vocal = phase == Phase.Listening || phase == Phase.Speaking
        val raw = if (vocal) voice(phase) else 0f
        levelSpring.step(envelope.step(raw, dt), dt)
        energySpring.step(if (phase == Phase.Idle) 0f else 1f, dt)
        speakingSpring.step(if (phase == Phase.Speaking) 1f else 0f, dt)
        connectingSpring.step(if (phase == Phase.Connecting) 1f else 0f, dt)

        val sourceBands = if (vocal && useEngineSpectrum) {
            if (phase == Phase.Speaking) Assistant.speechBands else Assistant.micBands
        } else {
            null
        }
        var bandsMoving = false
        for (i in 0 until Assistant.SPECTRUM_BANDS) {
            val target = when {
                !vocal -> 0f
                sourceBands != null -> sourceBands[i].coerceAtLeast(raw * 0.45f)
                else -> {
                    // Synthesized expressive harmonic bands for live previews.
                    val wave = 0.55f + 0.45f * sin(time * (2.2f + i * 0.65f) + i * 1.1f)
                    (raw * wave * 1.15f).coerceIn(0f, 1f)
                }
            }
            val value = bandSprings[i].step(bandEnvelopes[i].step(target, dt), dt)
            bands[i] = value
            if (value > SETTLE || !bandSprings[i].settled) bandsMoving = true
        }

        return phase != Phase.Idle || level > SETTLE || energy > SETTLE ||
            bandsMoving || !energySpring.settled || !levelSpring.settled
    }

    /** Call when a surface stops drawing, so the next frame doesn't see a huge time jump. */
    fun pause() {
        lastNanos = 0L
    }

    private companion object {
        val DEFAULT_VOICE: (Phase) -> Float = ::engineLevel
        const val MAX_DT = 1f / 20f
        const val SETTLE = 0.002f
    }
}

private fun engineLevel(phase: Phase): Float =
    if (phase == Phase.Speaking) Assistant.speechLevel else Assistant.micLevel
