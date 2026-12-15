package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.engine.BattleSimulation.Companion.SPAWN_Z
import com.starport.defense.mr.domain.engine.BattleSimulation.Companion.WALL_Z
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveBullet
import kotlin.math.abs

private const val SIDE = .96f
private const val EPSILON = .000001f

/** Trace only outbound crossings. Some projectiles start behind the rampart and enter the field. */
private fun crossing(position: Float, velocity: Float, low: Float, high: Float): Float = when {
    velocity > 0f && position <= high -> (high - position) / velocity
    velocity < 0f && position >= low -> (low - position) / velocity
    else -> Float.POSITIVE_INFINITY
}

private fun BattleSimulation.fly(shot: LiveBullet, seconds: Float, elapsed: Float) {
    if (shot.sourceSkill == "cryo") layFrostCircle(shot, seconds, elapsed)
    shot.x += shot.vx * seconds
    shot.z += shot.vz * seconds
    shot.y = (shot.y + shot.vy * seconds).coerceIn(.06f, .42f)
    shot.life -= seconds
}

/** Preserve the remainder of the frame after each contact, including a second wall near a corner. */
internal fun BattleSimulation.advanceFieldShot(shot: LiveBullet, dt: Float) {
    var remaining = dt
    while (remaining > 0f && shot.life > 0f) {
        val returning = shot.reboundLeft > 0 && shot.sourceSkill == "cryo"
        if (!returning && shot.wallBounceLeft <= 0) break

        val tx = crossing(shot.x, shot.vx, -SIDE, SIDE)
        val tz = crossing(shot.z, shot.vz, WALL_Z, SPAWN_Z)
        val contact = minOf(tx, tz)
        if (contact > remaining + EPSILON || contact > shot.life) break
        val x = shot.x + shot.vx * contact
        val z = shot.z + shot.vz * contact
        // An intersection on the extension of a wall lies outside the playable rectangle.
        if (abs(x) > SIDE + EPSILON || z < WALL_Z - EPSILON || z > SPAWN_Z + EPSILON) break

        val travel = minOf(contact, remaining)
        fly(shot, travel, dt - remaining)
        remaining -= travel
        val hitX = tx <= contact + EPSILON
        val hitZ = tz <= contact + EPSILON
        if (hitX) shot.x = if (shot.vx > 0f) SIDE else -SIDE
        if (hitZ) shot.z = if (shot.vz > 0f) SPAWN_Z else WALL_Z
        if (returning) {
            // Level 22 cones retrace the entire path and can touch the same enemy again.
            shot.vx = -shot.vx
            shot.vz = -shot.vz
            shot.hitIds.clear()
            shot.reboundLeft--
        } else {
            if (hitX) shot.vx = -shot.vx
            if (hitZ) shot.vz = -shot.vz
            shot.wallBounceLeft--
        }
        // Keep the reflected leg alive up to its next edge even on slow heavy cones.
        // Wall and enemy contacts still have independent, finite budgets.
        val nextEdge = minOf(
            crossing(shot.x, shot.vx, -SIDE, SIDE),
            crossing(shot.z, shot.vz, WALL_Z, SPAWN_Z),
        )
        if (nextEdge.isFinite()) shot.life = maxOf(shot.life, nextEdge + .05f)
    }
    if (remaining > 0f && shot.life > 0f) fly(shot, remaining, dt - remaining)
}
