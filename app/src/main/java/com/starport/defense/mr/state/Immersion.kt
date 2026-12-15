package com.starport.defense.mr.state

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * PICO angle_sensor reports 3,600 counts per revolution. Keep fractional samples
 * between updates, restart from a new slider position, and discard excess at stops.
 */
internal class SkyDial {
    private var value = 0.0
    private var last = -1

    fun advance(current: Int, ticks: Double): Int {
        if (!ticks.isFinite()) return current
        if (current != last) value = current.toDouble()
        value = (value + ticks / 36.0).coerceIn(0.0, 100.0)
        last = value.roundToInt()
        return last
    }
}

/** Return a normalised value only when the platform actually reports a dial range. */
internal fun dialPercent(level: Int, minimum: Int, maximum: Int): Int? {
    if (minimum !in 0..100 || maximum !in 0..100 || maximum <= minimum) return null
    val raw = level.coerceIn(minimum, maximum)
    return ((raw - minimum) * 100f / (maximum - minimum)).roundToInt()
}

/**
 * Run once per ECS frame. Follow small dial samples quickly but limit large jumps
 * to a fixed slew rate. The exponential tail joins the ramp at equal velocity.
 * Integrating both pieces analytically keeps the result independent of refresh rate.
 */
internal class SkyTransition(initialPercent: Int = 0) {
    var amount = initialPercent.coerceIn(0, 100) / 100f
        private set

    fun advance(percent: Int, elapsedSeconds: Float): Float {
        val target = percent.coerceIn(0, 100) / 100f
        if (amount == target || !elapsedSeconds.isFinite() || elapsedSeconds <= 0f) return amount
        // A skipped frame, load hitch or resume must never seek straight to the endpoint.
        val dt = elapsedSeconds.coerceAtMost(1f / 30f)
        val gap = abs(target - amount)
        val speed = 1.05f
        val tau = .055f
        val ramp = ((gap - speed * tau) / speed).coerceIn(0f, dt)
        val left = (gap - speed * ramp) * exp(-(dt - ramp) / tau)
        amount = when {
            left < .0004f -> target
            target > amount -> (target - left).coerceIn(amount, target)
            else -> (target + left).coerceIn(target, amount)
        }
        return amount
    }
}
