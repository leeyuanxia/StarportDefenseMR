package com.starport.defense.mr.scene

import com.starport.defense.mr.domain.engine.BattleSimulation.DamageStyle
import com.starport.defense.mr.domain.engine.BattleSimulation.VfxEvent
import com.starport.defense.mr.domain.engine.BattleSimulation.VfxKind

/** Rendering only. The simulation keeps all events and effects until their normal expiry. */
internal class BattleRenderBudget {
    private var busyTime = 0f
    private var crowdTime = 0f
    private var swarmTime = 0f
    val busy: Boolean get() = busyTime > 0f
    val crowded: Boolean get() = crowdTime > 0f
    val swarm: Boolean get() = swarmTime > 0f

    val poseStride get() = when { swarm -> 5; crowded -> 3; busy -> 2; else -> 1 }
    val statusSlots get() = when { swarm -> 8; crowded -> 12; busy -> 16; else -> 32 }
    val trailSlots get() = when { swarm -> 1; crowded -> 2; else -> 5 }
    val contactSlots get() = when { swarm -> 1; crowded -> 2; busy -> 3; else -> 6 }

    private var impacts = 0
    private var criticals = 0
    private var deaths = 0
    private var spawns = 0
    private var bursts = 0
    private var wallHits = 0

    // Called once per rendered event, after damage and audio. Important notices do not
    // compete with ordinary sparks or death bursts, even in a large simultaneous kill.
    fun drawEvent(event: VfxEvent): Boolean {
        if (!busy || event.damageStyle != DamageStyle.STANDARD) return true
        return when (event.kind) {
            VfxKind.HIT, VfxKind.SHIELD_HIT -> impacts++ < contactSlots * 2
            VfxKind.CRIT_HIT -> !crowded || criticals++ < contactSlots
            VfxKind.DEATH -> event.scale > 1f || deaths++ < (if (crowded) contactSlots else 5)
            VfxKind.SPAWN -> event.scale > 1f || !crowded || (!swarm && spawns++ == 0)
            VfxKind.EXPLOSION, VfxKind.LIGHTNING, VfxKind.ICE_SHATTER -> !crowded || bursts++ < contactSlots
            VfxKind.WALL_HIT -> !crowded || wallHits++ < contactSlots
            else -> true
        }
    }

    fun update(dt: Float, enemies: Int, bullets: Int, effects: Int, events: Int, transientUsed: Int) {
        impacts = 0
        criticals = 0
        deaths = 0
        spawns = 0
        bursts = 0
        wallHits = 0
        // Hold reduced decoration across short gaps between volleys.
        val step = dt.coerceAtLeast(0f)
        crowdTime = if (enemies >= 72) .35f else (crowdTime - step).coerceAtLeast(0f)
        swarmTime = if (enemies >= 144) .35f else (swarmTime - step).coerceAtLeast(0f)
        busyTime = when {
            enemies >= 36 || bullets >= 24 || effects >= 16 || events >= 16 || transientUsed >= 128 -> .35f
            else -> (busyTime - step).coerceAtLeast(0f)
        }
    }

    fun reset() {
        busyTime = 0f
        crowdTime = 0f
        swarmTime = 0f
    }

    // Keep small death bursts from crowding active skills out of the 20 visible slots.
    val visible = IntArray(20)
    private val minor = IntArray(5)

    private val ordinary = IntArray(visible.size)

    inline fun selectEffects(
        size: Int,
        isWarning: (Int) -> Boolean = { false },
        isMinor: (Int) -> Boolean,
    ): Int {
        if (!busy) {
            val count = minOf(size, visible.size)
            for (i in 0 until count) visible[i] = i
            return count
        }
        val limit = when { swarm -> 10; crowded -> 14; else -> visible.size }
        val minorLimit = when { swarm -> 0; crowded -> 2; else -> minor.size }
        var count = 0
        var regularCount = 0
        var smallCount = 0
        for (i in 0 until size) {
            when {
                isWarning(i) -> {
                    visible[count++] = i
                    if (count == visible.size) return count
                }
                isMinor(i) -> if (smallCount < minorLimit) minor[smallCount++] = i
                regularCount < limit -> ordinary[regularCount++] = i
            }
        }
        for (i in 0 until minOf(regularCount, limit - count)) visible[count++] = ordinary[i]
        for (i in 0 until minOf(smallCount, limit - count)) visible[count++] = minor[i]
        return count
    }
}

/**
 * Retain native mesh and material bindings when a projectile expires or draw order changes.
 * Swap only inside the unclaimed, still-enabled suffix. Bound the search for unique effects.
 */
internal inline fun <T> ArrayList<T>.takeRenderSlot(index: Int, previousUsed: Int, matches: (T) -> Boolean): T {
    val current = this[index]
    if (matches(current)) return current
    for (i in index + 1 until minOf(previousUsed, index + 13)) {
        val candidate = this[i]
        if (matches(candidate)) {
            this[i] = current
            this[index] = candidate
            return candidate
        }
    }
    return current
}
