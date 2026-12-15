package com.starport.defense.mr.scene

import com.starport.defense.mr.domain.engine.BattleSimulation.LiveBullet
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEffect
import com.starport.defense.mr.domain.engine.BattleSimulation.ShotEmitter
import java.util.IdentityHashMap
import kotlin.math.hypot
import kotlin.math.min

/**
 * A projectile is stepped before its first render. Pin that first sample to the displayed
 * socket, then let it meet the gameplay path by the near edge of the target. Only the
 * positions used for drawing are adjusted. Never follow a turning actor after release.
 */
internal class ShotProjection {
    class Offset(val x: Float, val y: Float, val z: Float) {
        internal var start = 0f
        var weight = 1f
            private set
        var slope = 0f
            private set

        private var progress = 0f
        private var rate = 0f
        private fun falloff(t: Float) = (1f - t) * (1f - t) * (1f + t)

        /** A negative sample would put a detached trail behind the release point. */
        fun trailWeight(secondsAgo: Float): Float? {
            val t = progress - rate * secondsAgo
            return if (t < 0f) null else falloff(t)
        }

        fun update(distance: Float, end: Float, speed: Float) {
            val span = (end - start).coerceAtLeast(.0001f)
            val t = ((distance - start) / span).coerceIn(0f, 1f)
            // Cubic with zero residual offset and derivative where both paths meet.
            progress = t
            rate = speed / span
            weight = falloff(t)
            slope = (3f * t * t - 2f * t - 1f) * rate
        }
    }

    // LiveBullet includes mutable fields. Identity keys also distinguish individual
    // pellets within a volley. Reuse the same two maps and drop unseen references.
    private var previous = IdentityHashMap<Any, Offset>(32)
    private var visible = IdentityHashMap<Any, Offset>(32)
    private val missed = Offset(0f, 0f, 0f)

    fun clear() {
        previous.clear()
        visible.clear()
    }

    fun beginFrame() {
        val next = previous
        previous = visible
        visible = next
        visible.clear()
    }

    // A prop may be streaming in at the instant of release. Keep that shot on its
    // original path instead of pulling it back to the actor after the asset loads.
    private inline fun remember(key: Any, at: Float, create: () -> Offset?): Offset? {
        val result = previous[key] ?: create()?.apply { start = at } ?: missed
        visible[key] = result
        return if (result === missed) null else result
    }

    inline fun arc(fx: LiveEffect, progress: Float, capture: (ShotEmitter) -> Offset?): Offset? {
        val source = fx.emitter ?: return null
        return remember(fx, progress) { capture(source) }
    }

    fun current(b: LiveBullet): Offset? = visible[b]?.takeUnless { it === missed }

    inline fun sample(b: LiveBullet, capture: (ShotEmitter) -> Offset?): Offset? {
        val launch = b.launch ?: return null
        if (b.isSplitChild || b.hitIds.isNotEmpty()) return null
        val distance = hypot(b.x - launch.x, b.z - launch.z)
        val end = min(.86f, launch.distanceToEdge - b.hitWidth)
        if (distance >= end) return null
        val correction = remember(b, distance) { capture(launch.emitter) } ?: return null
        correction.update(distance, end, hypot(b.vx, b.vz))
        return correction
    }

    companion object {
        // Centre of the front rim shared by the 50 display props in normalized GLB space.
        const val TIP_X = .0011f
        const val TIP_Y = .0384f
    }
}
