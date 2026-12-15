package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.engine.BattleSimulation.LiveBullet
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.BattleSimulation.Companion.SPAWN_Z
import com.starport.defense.mr.domain.engine.BattleSimulation.Companion.WALL_Z
import com.starport.defense.mr.domain.model.ControlType
import kotlin.math.abs

/** One stationary patch laid down by a moving cryo cone. Delay is the sub-frame spawn offset. */
internal class FrostTrail(val x: Float, val z: Float, private var delay: Double = 0.0) {
    val radius = .42f
    private var remaining = 4.0
    val life get() = remaining.toFloat()
    var coveredSeconds = 0.0
        private set

    fun advance(dt: Float) {
        coveredSeconds = (dt - delay).coerceIn(0.0, remaining)
        delay = 0.0
        remaining -= coveredSeconds
        if (remaining < .000001) remaining = 0.0
    }

    fun contains(e: LiveEnemy): Boolean {
        val r = radius + e.hitRadius
        val dz = e.z - z
        if (abs(dz) > r) return false
        val dx = e.x - x
        return dx * dx + dz * dz <= r * r
    }
}

// Called before movement. Follow-ups and parallel cones each own a clock. No fields
// from shards, ally projectiles or static cast targets. A rebound keeps the original clock.
internal fun BattleSimulation.layFrostCircle(shot: LiveBullet, dt: Float, frameOffset: Float) {
    if (shot.sourceSkill != "cryo" || shot.fragment || shot.isSplitChild || shot.launch != null ||
        !hasSkin("skin_cryo_g4")) return
    val flight = minOf(dt, shot.life)
    val until = shot.iceCircleIn
    if (until <= flight + .000001) {
        val offset = until.coerceIn(0.0, flight.toDouble())
        val x = shot.x + shot.vx * offset.toFloat()
        val z = shot.z + shot.vz * offset.toFloat()
        if (abs(x) <= 1.18f && z in WALL_Z..(SPAWN_Z + .25f)) {
            frostTrails.add(FrostTrail(x, z, frameOffset + offset))
        }
        shot.iceCircleIn += .5
    }
    shot.iceCircleIn -= flight
}

internal fun BattleSimulation.checkFrostContact(e: LiveEnemy) {
    if (frostTrails.isEmpty() && !e.frostTrailSlow && e.frostExposure == 0.0) return
    var exposure = 0.0
    var inside = false
    if (e.hp > 0f && !e.burrowed && e.revivingSec <= 0f) {
        // All overlapping patches form one cold surface, with a single clock per monster.
        for (index in frostTrails.indices) {
            val circle = frostTrails[index]
            if (!circle.contains(e)) continue
            inside = true
            exposure = maxOf(exposure, circle.coveredSeconds)
        }
    }
    e.frostTrailSlow = inside && canApplyControl(e, ControlType.SLOW)
    if (!inside) {
        e.frostExposure = 0.0
        return
    }
    e.frostExposure += exposure
    if (e.frostExposure + .000001 >= .2) {
        e.frostExposure -= .2
        applyFrostbite(e, 2, 10f, fromTrail = true)
    }
}
