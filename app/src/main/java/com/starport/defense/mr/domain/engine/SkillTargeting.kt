package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import kotlin.math.abs
import kotlin.math.min

/** One selection per volley, shared by its extra casts. No per-enemy sorting or random rolls. */
internal class SkillTargeting(private val sim: BattleSimulation) {
    private val cells = IntArray(8 * 12)
    private val candidates = ArrayList<LiveEnemy>()
    private val assigned = ArrayList<LiveEnemy>()
    private var previousX = 0f
    private var previousZ = 0f
    private var previousTime = Float.NEGATIVE_INFINITY
    private var skill = ""
    private var origin = 0f
    private var range = 0f
    private var air = true
    private var firstPick = true
    var first: LiveEnemy? = null
        private set

    fun reset() {
        first = null
        previousTime = Float.NEGATIVE_INFINITY
        candidates.clear()
        assigned.clear()
    }

    private fun cell(e: LiveEnemy) = ((e.x + 1f) * 4).toInt().coerceIn(0, 7) +
        e.z.times(4).toInt().coerceIn(0, 11) * 8

    private fun eligible(e: LiveEnemy) = e.hp > 0f && !e.burrowed && e.revivingSec <= 0f &&
        (air || !e.aboveGround) && BattleSimulation.isWithinArcRange(e.x, e.z, origin, range)

    fun begin(skillId: String, originX: Float, fixed: LiveEnemy? = null): LiveEnemy? {
        skill = skillId
        origin = originX
        range = BattleSimulation.engagementRangeZ(skill)
        if (skill == "vibro_blade" && "blade_chaos" in sim.takenEntryIds) {
            range = BattleSimulation.WALL_Z + (range - BattleSimulation.WALL_Z) * .70f
        }
        air = StarportCatalog.skillMap[skill]?.hitsFlying != false
        assigned.clear()
        candidates.clear()
        cells.fill(0)
        firstPick = true
        for (e in sim.enemies) {
            if (!eligible(e)) continue
            candidates.add(e)
            cells[cell(e)]++
        }
        first = fixed?.also { assigned.add(it); firstPick = false } ?: next()
        return first
    }

    /** Exhaust distinct live targets first. Re-use a target only when there is no other choice. */
    fun next(): LiveEnemy? {
        val bx = sim.aimBeaconX
        val bz = sim.aimBeaconZ
        var best: LiveEnemy? = null
        var bestScore = Float.NEGATIVE_INFINITY
        var bestHp = 0f
        val pinned = bx != null && bz != null && firstPick
        for (i in candidates.indices) {
            val e = candidates[i]
            if (!firstPick && !eligible(e)) continue
            var distance = Float.POSITIVE_INFINITY
            for (j in assigned.indices) {
                val other = assigned[j]
                if (other === e) { distance = -1f; break }
                val dx = e.x - other.x
                val dz = e.z - other.z
                distance = min(distance, dx * dx + dz * dz)
            }
            if (distance < 0f) continue
            val score = if (pinned) {
                val dx = e.x - bx!!
                val dz = e.z - bz!!
                -(dx * dx + dz * dz)
            } else {
                // Favour packs in the middle of the reachable lane. Cap density so a pile at
                // the wall cannot monopolise every area skill while the next wave approaches.
                val c = cell(e)
                var nearby = 2 * cells[c]
                if (c % 8 != 0) nearby += cells[c - 1]
                if (c % 8 != 7) nearby += cells[c + 1]
                if (c >= 8) nearby += cells[c - 8]
                if (c < cells.size - 8) nearby += cells[c + 8]
                var weight = min(nearby, 10).toFloat() - 2f * abs(e.z / range - .62f)
                if (e.z <= e.wallStopZ + .10f) weight -= 9f
                if (skill == "swarm_drone" && e.aboveGround) weight += 24f
                if (distance.isFinite()) weight += 12f * min(1f, distance / .36f)
                if (firstPick && sim.elapsedSec - previousTime < 1f) {
                    val dx = e.x - previousX
                    val dz = e.z - previousZ
                    if (dx * dx + dz * dz < .16f) weight -= 7f
                }
                weight
            }
            // The tracking laser retains its advertised highest-HP lock, with density breaking ties.
            val hp = if (!pinned && skill == "orbital_laser") e.maxHp else 0f
            if (hp > bestHp || hp == bestHp && score > bestScore) {
                bestHp = hp
                bestScore = score
                best = e
            }
        }
        if (best == null && assigned.isNotEmpty()) {
            assigned.clear()
            return next()
        }
        if (best != null) {
            assigned.add(best)
            if (firstPick) {
                previousX = best.x
                previousZ = best.z
                previousTime = sim.elapsedSec
            }
            firstPick = false
        }
        return best
    }
}
