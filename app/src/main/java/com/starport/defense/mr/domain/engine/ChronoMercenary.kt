package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.BattleSimulation.ShotEmitter

/** Three independent channels share a cast window, never a target or a death timer. */
internal class ChronoMercenary(private val sim: BattleSimulation) {
    companion object {
        const val ID = "merc_chrono"
        private const val COOLDOWN = 20.0
        private const val DURATION = 4.0
        private const val MARK = 3.0
        private const val INTERVAL = .5
        private const val EPS = .00001
    }

    private class Channel {
        var enemy: LiveEnemy? = null
        var pulseAt = 0.0
        var executeAt = Double.POSITIVE_INFINITY
        fun clear() {
            enemy = null
            executeAt = Double.POSITIVE_INFINITY
        }
    }

    private val channels = Array(3) { Channel() }
    private var clock = 0.0
    private var readyAt = COOLDOWN
    private var until = 0.0
    private var shots = 0
    var emitter: ShotEmitter? = null
        private set
    val activeSeconds: Float get() = if (until <= clock + EPS) 0f else (until - clock).toFloat()

    fun target(index: Int): LiveEnemy? =
        if (activeSeconds > 0f) channels[index].enemy?.takeIf { it.alive() && !it.burrowed } else null

    fun markedTarget(index: Int): LiveEnemy? =
        if (markSeconds(index) > 0f) channels[index].enemy else null

    fun markSeconds(index: Int): Float {
        val lane = channels[index]
        if (!lane.executeAt.isFinite() || lane.enemy?.alive() != true) return 0f
        return (lane.executeAt - clock).coerceIn(0.0, MARK).toFloat()
    }

    fun reset() {
        emitter = when {
            sim.isCoop -> null
            sim.bonuses.mercLeftId == ID -> ShotEmitter.LEFT
            sim.bonuses.mercRightId == ID -> ShotEmitter.RIGHT
            else -> null
        }
        clock = 0.0
        until = 0.0
        readyAt = COOLDOWN
        shots = 0
        for (lane in channels) lane.clear()
    }

    /** Count launched basic attacks, including misses. Laser pulses never advance the counter. */
    fun nextShotPushes(side: ShotEmitter): Boolean {
        if (side != emitter) return false
        shots = (shots + 1) % 4
        return shots == 0
    }

    private fun LiveEnemy.alive() = hp > 0f && revivingSec <= 0f

    private fun acquire(): LiveEnemy? {
        var best: LiveEnemy? = null
        // Scan only an empty channel. The closest free threat wins, including flying enemies.
        for (candidate in sim.enemies) {
            if (!candidate.alive() || candidate.burrowed || candidate.objectRole != ChildRole.MINION) continue
            if (best != null && candidate.z >= best.z) continue
            if (channels.any { it.enemy === candidate }) continue
            best = candidate
        }
        return best
    }

    fun step(dt: Float) {
        val side = emitter ?: return
        if (dt <= 0f || sim.hp <= 0f) return
        clock += dt
        if (clock + EPS >= readyAt) {
            until = readyAt + DURATION
            for (lane in channels) lane.pulseAt = readyAt
            readyAt += COOLDOWN
        }
        val firing = activeSeconds > 0f
        val source = if (side == ShotEmitter.LEFT) "merc_left" else "merc_right"
        for (lane in channels) {
            val old = lane.enemy
            if (old != null) {
                if (!old.alive()) {
                    lane.clear()
                } else if (clock + EPS >= lane.executeAt) {
                    sim.finishChronoMark(old, source)
                    lane.clear()
                } else if (!firing && !lane.executeAt.isFinite()) {
                    lane.clear()
                }
            }
            if (!firing) continue
            if (lane.enemy == null) {
                val next = acquire() ?: continue
                lane.enemy = next
                // A later pulse never refreshes the first hit's deadline.
                if (!next.isBoss && !next.isElite) lane.executeAt = clock + MARK
            }
            val enemy = lane.enemy ?: continue
            if (clock + EPS < lane.pulseAt || enemy.burrowed) continue
            // Lock and mark immediately on retarget. A beam has a fixed pulse cadence even
            // if every tick kills its victim. Never bank extra pulses while a lane is empty.
            do { lane.pulseAt += INTERVAL } while (lane.pulseAt <= clock + EPS)
            sim.chronoPulse(enemy, source)
        }
    }
}

