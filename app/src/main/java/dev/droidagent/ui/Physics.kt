package dev.droidagent.ui

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * A critically damped spring: reaches its target as fast as possible without overshooting
 * or wobbling. Integrates real elapsed time, so it behaves the same at 60 Hz and 120 Hz.
 */
class Spring(private val stiffness: Float, var value: Float = 0f) {
    private var velocity = 0f
    private val damping = 2f * sqrt(stiffness)

    fun step(target: Float, dt: Float): Float {
        // Sub-step long frames so a dropped frame can't destabilise it.
        var remaining = dt
        while (remaining > 0f) {
            val h = minOf(remaining, MAX_STEP)
            val accel = stiffness * (target - value) - damping * velocity
            velocity += accel * h
            value += velocity * h
            remaining -= h
        }
        return value
    }

    val settled: Boolean get() = abs(velocity) < SETTLE

    private companion object {
        const val MAX_STEP = 1f / 120f
        const val SETTLE = 0.001f
    }
}

/**
 * Follows a jumpy signal (like mic loudness) the way a VU meter does: rises quickly,
 * falls slowly, so speech reads as phrases rather than flickering syllables.
 */
class Envelope(private val attack: Float, private val release: Float) {
    var value = 0f
        private set

    fun step(input: Float, dt: Float): Float {
        val tau = if (input > value) attack else release
        value += (input - value) * (1f - exp(-dt / tau))
        return value
    }
}
