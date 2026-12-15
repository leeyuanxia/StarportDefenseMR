package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.catalog.CoralMark
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy

/** One detonation per charged monster. Never share a charge counter between enemies. */
internal class CoralMarks(private val sim: BattleSimulation, private val star: Int) {
    val perLayer = CoralMark.vulnerability(star)
    private val layers = CoralMark.layers(star)
    private val multiplier = CoralMark.multiplier(star)
    private val centers = ArrayList<LiveEnemy>()

    // A negative return value from applyDamage is a critical hit, not a miss.
    fun hit(target: LiveEnemy, physical: Float, heat: Float = 0f) {
        if (physical != 0f) charge(target, layers)
        if (heat != 0f) charge(target, layers)
    }

    private fun charge(target: LiveEnemy, amount: Int) {
        target.coralStacks += amount
        if (target.coralStacks < CoralMark.LIMIT) return
        target.coralStacks = 0
        centers.add(target)
    }

    private fun LiveEnemy.available() = hp > 0f && !burrowed && revivingSec <= 0f

    /** Death transfers only the unspent charge. Wrecks awaiting revival are not dead. */
    fun transfer(dead: LiveEnemy) {
        val amount = dead.coralStacks
        if (amount == 0) return
        dead.coralStacks = 0
        var nearest: LiveEnemy? = null
        var priority = false
        var best = Float.MAX_VALUE
        for (other in sim.enemies) {
            if (other === dead || !other.available() || other.objectRole != ChildRole.MINION) continue
            val special = other.isElite || other.isBoss
            if (priority && !special) continue
            val dx = other.x - dead.x
            val dz = other.z - dead.z
            val distance = dx * dx + dz * dz
            if (special != priority || distance < best) {
                nearest = other
                priority = special
                best = distance
            }
        }
        nearest?.let { charge(it, amount) }
    }

    val pending: Boolean get() = centers.isNotEmpty()

    /** Collect a whole bomb's triggers before resolving any. A simultaneous lethal hit
     * or teleport must not cancel a neighbour's blast or change the overlap count. */
    fun resolve(physicalBase: Float) {
        if (!pending) return
        val power = physicalBase * multiplier
        val radius = CoralMark.RADIUS
        val points = FloatArray(centers.size * 2)
        for (i in centers.indices) {
            val src = centers[i]
            points[2 * i] = src.x
            points[2 * i + 1] = src.z
            sim.emitCoalescedBoom(src.x, src.z, radius, CoralMark.TINT, .38f)
        }
        centers.clear()
        for (enemy in sim.enemies) {
            if (!enemy.available()) continue
            val x = enemy.x
            val z = enemy.z
            val reach = radius + enemy.hitRadius
            var hit = false
            for (i in points.indices step 2) {
                val dx = x - points[i]
                val dz = z - points[i + 1]
                if (dx * dx + dz * dz > reach * reach) continue
                if (sim.coralBurstHit(enemy, power)) hit = true
                if (enemy.hp <= 0f) break
            }
            // A simultaneous set of impacts grants one timed debuff, never one per blast.
            if (star == 5 && hit && enemy.hp > 0f) {
                enemy.coralAftershock = maxOf(enemy.coralAftershock, sim.negativeDuration(enemy, 10f))
            }
        }
    }
}
