package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.engine.BattleSimulation.EffectKind
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.domain.model.EnemyTier
import kotlin.math.abs
import kotlin.math.sin

internal enum class ChildRole { MINION, CRATE, COVER }

internal data class Reinforcement(
    val enemyId: String,
    val x: Float,
    val z: Float,
    val hpShare: Float = 1f,
    val lifetime: Float = 0f,
    val role: ChildRole = ChildRole.MINION,
    val fromCrystal: Boolean = false,
    val sourceWave: Int? = null,
)

/**
 * Per-unit actions for the campaign roster. Only queue spawns here: the simulation owns the
 * enemy iterator. Timers use simulation seconds, including at accelerated game speeds.
 */
internal class EnemyTactics(private val sim: BattleSimulation) {
    private companion object {
        const val WARN = 0xFFFF9838L
        const val SUPPORT = 0xFF62F6A1L
        const val ICE = 0xFF6BE8FFL
        const val WEAK = 0xFFFFDD51L
        val NON_REVIVABLE = setOf("N26", "N36", "N37", "N38")
        const val CONTACT = BattleSimulation.WALL_CONTACT_Z
    }

    private var fallenId: String? = null
    private var fallenWave = 1
    private var revivedAlly = false

    fun reset() {
        fallenId = null
        revivedAlly = false
    }

    private fun ring(e: LiveEnemy, color: Long, duration: Float = .55f, radius: Float = .24f) {
        sim.signal(e, EffectKind.SHOCKWAVE, color, radius, duration)
    }

    private fun link(e: LiveEnemy, ally: LiveEnemy, color: Long = SUPPORT) {
        sim.signal(e, EffectKind.BEAM, color, .035f, .45f, endX = ally.x, endZ = ally.z)
    }

    private fun mark(e: LiveEnemy, seconds: Float, x: Float, z: Float) {
        sim.signal(e, EffectKind.PING, WARN, if (e.isBoss) .23f else .14f, seconds, x, z)
        sim.signal(e, EffectKind.BEAM, WARN, .023f, seconds, endX = x, endZ = z)
    }

    private fun expose(e: LiveEnemy, seconds: Float) {
        e.vulnerableTimer = maxOf(e.vulnerableTimer, seconds)
        e.vulnerablePct = maxOf(e.vulnerablePct, .25f)
        ring(e, WEAK)
    }

    private fun heal(e: LiveEnemy, ratio: Float) {
        e.healHp(e.maxHp * ratio * e.healingMultiplier())
    }

    /** A destroyed wreck is the original unit's only death. No extra kill, XP or split. */
    fun leaveWreck(e: LiveEnemy): Boolean {
        if (e.auxiliary || e.phaseStep != 0 || e.noSplit ||
            (e.spec.codexId != "N26" && e.spec.codexId != "E21")) return false
        e.phaseStep = 1
        e.revivingSec = 4f
        e.preciseHp = e.preciseMaxHp * .12
        e.preciseShield = 0.0
        e.channel = 0f
        e.windupTimer = 0f
        e.attackCooldown = e.spec.attackIntervalSec
        ring(e, SUPPORT, 1f)
        return true
    }

    fun onDeath(e: LiveEnemy) {
        if (e.auxiliary) return
        if (!e.noSplit && e.spec.tier == EnemyTier.NORMAL &&
            e.spec.codexId !in NON_REVIVABLE && e.spec.splitCount == 0
        ) {
            fallenId = e.spec.id
            fallenWave = e.sourceWave
        }
        when (e.spec.codexId) {
            "N07" -> sim.lightOil(e, .23f)
            "E05" -> if (e.phaseStep == 2) sim.lightOil(e, .55f)
            "N27" -> {
                ring(e, WARN, .4f, .38f)
                if (e.z < CONTACT + .38f) sim.specialImpact(e, .65f)
            }
            "N28" -> if (!e.noSplit) {
                sim.queueReinforcement(Reinforcement(e.spec.id, e.x, e.z, .28f, 4f, ChildRole.COVER, sourceWave = e.sourceWave))
            }
        }
    }

    /** Crates and barricades are live targets; destroying one cancels the pending action. */
    fun expired(e: LiveEnemy, dt: Float): Boolean {
        if (e.lifetime <= 0f || e.hp <= 0f) return false
        e.lifetime = maxOf(0f, e.lifetime - dt)
        if (e.objectRole == ChildRole.CRATE) {
            e.y = .36f * (e.lifetime / 2.6f).coerceIn(0f, 1f)
            if (e.lifetime <= 0f) {
                ring(e, WARN, .45f, .44f)
                sim.specialImpact(e, 1f)
            }
        }
        return e.lifetime <= 0f
    }

    fun damageMultiplier(e: LiveEnemy, element: ElementType, frontalProjectile: Boolean): Float {
        val fire = element == ElementType.FIRE
        val phase = when (e.spec.codexId) {
            "N10" -> if (e.channel > 0f && fire) 1.50f else 1f
            "N14" -> if (e.phaseArmor > 0f && frontalProjectile) .55f else 1f
            "N16", "E07" -> {
                if (fire && e.phaseArmor > 0f) {
                    e.phaseArmor = maxOf(0f, e.phaseArmor - .5f)
                    if (e.phaseArmor == 0f) ring(e, WEAK)
                }
                1f
            }
            "E05" -> {
                if (fire && e.phaseStep == 1) {
                    e.phaseStep = 2
                    ring(e, WARN, .4f, .55f)
                }
                1f
            }
            "E09" -> if (e.phaseArmor > 0f && fire) .45f else 1f
            "E17" -> if (e.phaseArmor > 0f) .75f else 1f
            "B07" -> if ((e.phaseStep % 2 == 0) == (element == ElementType.PHYSICAL)) .65f else 1f
            "B09" -> if (element == ElementType.ELECTRIC) .60f else 1f
            "B11" -> {
                val x = sim.aimBeaconX
                val z = sim.aimBeaconZ
                val side = if (e.phaseStep % 2 == 0) -1f else 1f
                if (e.vulnerableTimer > 0f && x != null && z != null &&
                    abs(z - e.z) <= e.hitRadius && abs(x - e.x - side * .15f) <= .12f) 1.20f else 1f
            }
            "B12" -> if (e.phaseArmor > 0f) .7f else 1f
            else -> 1f
        }
        return phase * if (e.coverSec > 0f && frontalProjectile) .70f else 1f
    }

    private fun cover(e: LiveEnemy) {
        for (ally in sim.enemies) {
            if (ally.id == e.id || ally.hp <= 0f || ally.spec.tier != EnemyTier.NORMAL ||
                ally.z < e.z || ally.z - e.z > .50f || abs(e.x - ally.x) > .20f) continue
            if (ally.coverSec <= 0f) link(e, ally, ICE)
            ally.coverSec = .55f
        }
    }

    private fun cleanse(e: LiveEnemy, front: Boolean) {
        var target: LiveEnemy? = null
        var best = Float.MAX_VALUE
        for (ally in sim.enemies) {
            if (ally.id == e.id || ally.hp <= 0f || ally.revivingSec > 0f ||
                ally.objectRole != ChildRole.MINION || (!front && ally.spec.tier != EnemyTier.NORMAL)) continue
            if (!(ally.burnTimer > 0f || ally.permanentBurn || ally.elecBurnTimer > 0f ||
                ally.thermoBurnTimer > 0f || ally.windBurnTimer > 0f || ally.bleedTimer > 0f || ally.slowTimer > 0f ||
                ally.freezeTimer > 0f || ally.grievousTimer > 0f)) continue
            val score = if (front) ally.z else abs(e.x - ally.x) + abs(e.z - ally.z)
            if ((!front && score > .68f) || score >= best) continue
            target = ally
            best = score
        }
        target?.let { it.purgeOneDebuff(); link(e, it) }
    }

    private fun launchPair(e: LiveEnemy, flying: Boolean) {
        if (e.auxiliary) return
        repeat(2) { offset ->
            sim.queueReinforcement(Reinforcement(if (flying) "ae_drone" else "sw_grub",
                e.x + (if (offset == 0) -.15f else .15f), e.z + .08f, .45f,
                lifetime = if (e.spec.codexId == "N20") 8f else 0f, sourceWave = e.sourceWave))
        }
    }

    private fun begin(e: LiveEnemy, seconds: Float, cooldown: Float, rush: Boolean = false) {
        e.channel = seconds
        e.abilityCd = cooldown
        e.attackAnim = .55f
        if (rush) {
            e.markX = if (e.spec.codexId == "E10" && e.phaseStep == 1)
                e.x + if (e.x >= 0f) -.50f else .50f else e.x
            mark(e, seconds, e.markX, maxOf(e.wallStopZ, e.z - .42f))
        } else ring(e, WARN, seconds)
    }

    private fun complete(e: LiveEnemy) {
        val code = e.spec.codexId
        when (code) {
            "N10", "N22", "N32", "E10", "E24" -> {
                e.phaseStep++
                e.dashSec = if (code == "N10") 1.8f else 1.05f
                if (code == "E10") e.x = e.markX
            }
            "N20", "E04", "E14", "E16" -> {
                e.phaseStep++
                launchPair(e, flying = code != "E16")
            }
            "N25" -> { heal(e, .13f); ring(e, SUPPORT) }
            "N30", "E22" -> {
                val x = if (e.x < 0f) -.40f else .40f
                sim.queueReinforcement(Reinforcement("n30", x, CONTACT + .10f, .24f, 2.6f, ChildRole.CRATE, sourceWave = e.sourceWave))
                sim.signal(e, EffectKind.MISSILE_ARC, WARN, .14f, .45f, endX = x, endZ = CONTACT)
            }
            "E18" -> {
                e.phaseStep = 1
                e.attackScale = 1.6f
                e.dashSec = 1.2f
            }
            "E20" -> {
                val id = fallenId ?: return
                if (!revivedAlly) {
                    revivedAlly = true
                    sim.queueReinforcement(Reinforcement(id, e.x, e.z, .45f, sourceWave = fallenWave))
                    ring(e, SUPPORT)
                }
            }
            "B02" -> {
                val victim = sim.enemies.firstOrNull {
                    it.spec.tier == EnemyTier.NORMAL && it.hp > 0f && it.revivingSec <= 0f &&
                        it.objectRole == ChildRole.MINION && abs(e.z - it.z) + abs(e.x - it.x) < .62f
                } ?: return
                link(e, victim, WARN)
                victim.noSplit = true
                victim.preciseHp = 0.0
                heal(e, .035f)
            }
            "B08" -> {
                sim.specialImpact(e, .65f)
                sim.signal(e, EffectKind.BEAM, WARN, .14f, .45f, -.88f, CONTACT, .88f, CONTACT)
                expose(e, 2.5f)
            }
        }
    }

    private fun surface(e: LiveEnemy) {
        e.burrowed = false
        e.y = 0f
        e.pauseSec = 1.1f
        e.phaseStep++
        e.abilityCd = 3f
        ring(e, WARN)
    }

    private fun tunnel(e: LiveEnemy, seconds: Float) {
        if (sim.elapsedSec < e.revealUntil) return
        e.burrowed = true
        e.y = -.02f
        e.abilityCd = seconds
        mark(e, seconds, e.x, maxOf(e.wallStopZ, e.z - .18f))
    }

    private fun moveAcross(e: LiveEnemy, arc: Float) {
        e.x = (e.homeX + sin(e.spawnAge * 1.3f) * arc).coerceIn(-.88f, .88f)
    }

    /** True consumes this frame's move/strike. The caller handles hard CC first. */
    fun advance(e: LiveEnemy, dt: Float): Boolean {
        if (e.revivingSec > 0f) {
            val before = e.revivingSec.toInt()
            e.revivingSec = maxOf(0f, e.revivingSec - dt)
            if (e.revivingSec <= 0f) {
                heal(e, .23f)
                ring(e, SUPPORT)
            } else if (e.revivingSec.toInt() != before && before < 4) ring(e, SUPPORT, .8f)
            return true
        }
        val code = e.spec.codexId
        if (e.abilityCd > 0f) e.abilityCd = maxOf(0f, e.abilityCd - dt)
        if (e.coverSec > 0f) e.coverSec = maxOf(0f, e.coverSec - dt)
        if (e.hasteSec > 0f) e.hasteSec = maxOf(0f, e.hasteSec - dt)
        if (e.dashSec > 0f) e.dashSec = maxOf(0f, e.dashSec - dt)
        if (e.objectRole != ChildRole.MINION) {
            if (e.objectRole == ChildRole.COVER && e.abilityCd <= 0f) {
                cover(e)
                e.abilityCd = .45f
            }
            return true
        }
        if (e.auxiliary || code.isEmpty()) return false
        if (e.phaseArmor > 0f && code != "N16") {
            if (code == "B05") {
                val active = minOf(dt, e.phaseArmor)
                // Sand blocks healing completely. A wound halves only the unblocked portion.
                val available = maxOf(0f, active - e.blockedHealingSeconds)
                val wounded = minOf(available, maxOf(0f, 2f * (dt - e.blockedHealingSeconds - e.healingSeconds)))
                e.healHp(e.maxHp * .01f * (available - wounded * .5f))
            }
            e.phaseArmor = maxOf(0f, e.phaseArmor - dt)
            if (e.phaseArmor == 0f && code == "E09") expose(e, 2.5f)
        }
        if (e.pauseSec > 0f) {
            e.pauseSec = maxOf(0f, e.pauseSec - dt)
            return true
        }
        if (e.channel > 0f) {
            e.channel = maxOf(0f, e.channel - dt)
            if (e.channel == 0f) complete(e)
            return true
        }
        if (e.windupTimer > 0f) return false
        val ready = e.abilityCd <= 0f
        when (code) {
            "N02" -> if (e.phaseStep == 0 && e.hp <= e.maxHp * .50f) {
                e.phaseStep++
                e.pauseSec = .38f
                ring(e, WEAK, .34f, .14f)
            }
            "N05" -> if (ready && (e.burnTimer > 0f || e.permanentBurn ||
                e.elecBurnTimer > 0f || e.thermoBurnTimer > 0f || e.windBurnTimer > 0f)) {
                e.pauseSec = .55f
                e.abilityCd = 3.3f
            }
            "N10" -> if (ready && e.z > e.wallStopZ) begin(e, .75f, 7f, rush = true)
            "N14" -> if (ready) {
                e.phaseArmor = 2f
                e.abilityCd = 6f
                ring(e, ICE, .65f)
            }
            "N20", "E04", "E14", "E16" -> if (ready && e.phaseStep < (if (code == "E16") 2 else 1)) {
                if (code == "E04") { e.y = .05f; e.dashSec = 1.1f }
                begin(e, 1.1f, 7f)
            }
            "N21", "E17" -> {
                moveAcross(e, .25f)
                if (ready) {
                    // Direction changes expose the belly before the next guarded pass.
                    e.abilityCd = 2.42f
                    e.phaseArmor = 0f
                    e.phaseStep = 0
                    expose(e, .85f)
                } else if (code == "E17" && e.abilityCd <= 1.55f - .45f * e.phaseStep) {
                    e.phaseArmor = e.abilityCd
                    cover(e)
                    e.phaseStep++
                }
            }
            "N22", "N32" -> if (ready && e.phaseStep == 0 && e.hp < .4f * e.maxHp &&
                e.z > e.wallStopZ) begin(e, .68f, 4f, rush = true)
            "N23" -> if (ready) {
                if (e.y > .10f) {
                    e.y = .04f
                    e.pauseSec = 2f
                    e.abilityCd = 2f
                    ring(e, WEAK)
                } else {
                    e.y = .24f
                    e.abilityCd = 4f
                }
            }
            "N24" -> when {
                e.burrowed && ready -> surface(e)
                !e.burrowed && e.phaseStep == 0 && e.preciseHp < e.preciseMaxHp -> tunnel(e, 1.3f)
            }
            "N30", "E22" -> if (ready) begin(e, 1.25f, if (code == "N30") 12f else 8f)
            "N31", "E23" -> if (ready) {
                cleanse(e, code == "E23")
                e.abilityCd = if (code == "N31") 7f else 4.5f
            }
            "N39" -> if (ready) {
                e.x += if (e.x < 0f) .26f else -.26f
                e.abilityCd = 4.5f
                expose(e, 1f)
            }
            "E05" -> when {
                e.phaseStep == 2 -> {
                    // Defer insertion until updateEnemies. Damage may come from a live pool iterator.
                    e.phaseStep++
                    sim.lightOil(e, .55f)
                }
                e.phaseStep == 0 && e.hp < .38f * e.maxHp -> {
                    e.phaseStep++
                    ring(e, WARN, 1f, .55f)
                }
            }
            "E06" -> if (ready) {
                for (ally in sim.enemies) {
                    if (ally.hp > 0f && !ally.isBoss && abs(e.x - ally.x) < .24f) ally.hasteSec = 2.5f
                }
                sim.signal(e, EffectKind.BEAM, ICE, .09f, .7f, endZ = CONTACT)
                e.abilityCd = 8f
            }
            "E07", "E09" -> if (ready) {
                e.phaseArmor = 3.5f
                e.abilityCd = 9f
                ring(e, if (code == "E07") ICE else WARN)
            }
            "E10", "E24" -> if (ready && e.phaseStep < (if (code == "E24") 3 else 2) &&
                e.z > e.wallStopZ) begin(e, .8f, 2.3f, rush = true)
            "E18" -> if (ready && e.phaseStep == 0 && e.hp <= .50f * e.maxHp) {
                begin(e, 1.5f, 7f, rush = true)
                expose(e, 1.5f)
            }
            "E19" -> when {
                e.burrowed && ready -> surface(e)
                !e.burrowed && e.phaseStep == 1 && ready -> tunnel(e, 1.7f)
                e.burrowed && e.phaseStep == 0 && e.spawnAge <= dt -> mark(e, 3.5f, e.x, e.z - .32f)
            }
            "E20" -> if (ready && !revivedAlly && fallenId != null) begin(e, 1.5f, 8f)
            "B02" -> if (ready && e.preciseHp < e.preciseMaxHp) begin(e, 1.3f, 9f)
            "B05" -> if (ready) {
                e.phaseArmor = 3f
                ring(e, SUPPORT, 1f, .58f)
                e.abilityCd = 12f
            }
            "B07", "B11" -> if (ready) {
                e.phaseStep++
                e.abilityCd = 5f
                val side = if (e.phaseStep % 2 == 0) -1f else 1f
                if (code == "B11") {
                    sim.signal(e, EffectKind.PING, WEAK, .14f, 1.5f, x = e.x + .15f * side)
                    expose(e, 1.5f)
                } else ring(e, if (side < 0f) WARN else ICE, 1f, .48f)
            }
            "B08" -> if (ready) {
                begin(e, 1.8f, 12f)
                mark(e, 1.8f, 0f, CONTACT)
            }
            "B09" -> {
                moveAcross(e, .50f)
                if (ready) {
                    e.pauseSec = 1.2f
                    e.abilityCd = 4.84f
                    sim.signal(e, EffectKind.BEAM, ICE, .09f, .45f, -.88f, e.z, .88f, e.z)
                }
            }
            "B12" -> if (e.phaseStep < 3 && e.phaseArmor <= 0f &&
                e.hp <= (1f - e.phaseStep / 3f) * e.maxHp) {
                e.phaseArmor = 2.5f
                e.phaseStep++
                ring(e, ICE, .8f, .48f)
                if (e.phaseStep == 3) launchPair(e, true)
            }
        }
        return e.channel > 0f || e.pauseSec > 0f
    }

    fun windup(e: LiveEnemy): Float {
        val code = e.spec.codexId
        val second = e.attackCount % 2 == 1
        val seconds = e.nextWindupSeconds()
        if (seconds > 0f) {
            e.markX = when {
                code == "B06" -> if (second) .43f else -.43f
                e.attacksAtRange -> e.x * .45f
                else -> e.x
            }
            mark(e, seconds, e.markX, CONTACT)
        }
        return seconds
    }

    fun followUpPending(e: LiveEnemy): Boolean = when (e.spec.codexId) {
        "N08", "N13", "E02", "E08", "B06" -> e.attackCount % 2 == 1
        else -> false
    }

    fun afterStrike(e: LiveEnemy): Float {
        e.attackCount++
        e.attackScale = 1f
        if (followUpPending(e)) return .08f
        return when (e.spec.codexId) {
            "N25" -> {
                if (e.hp > 0f && !e.auxiliary) begin(e, .84f, 1f)
                e.spec.attackIntervalSec
            }
            "N32" -> e.spec.attackIntervalSec * .72f
            else -> e.spec.attackIntervalSec
        }
    }
}

/** Shared by simulation and animation. Looking ahead must never place a second warning marker. */
internal fun LiveEnemy.nextWindupSeconds(): Float {
    val code = spec.codexId
    val second = attackCount % 2 == 1
    return when (code) {
        "N08", "N13", "E02", "E08" -> if (second) .38f else spec.attackWindupSec
        "E03" -> if (second) spec.attackWindupSec else 0f
        "B06" -> if (second) .65f else spec.attackWindupSec
        else -> if (enraged) 0f else spec.attackWindupSec
    }
}
