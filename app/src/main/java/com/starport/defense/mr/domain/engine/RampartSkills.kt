package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.catalog.WallTuning
import com.starport.defense.mr.domain.engine.BattleSimulation.*
import com.starport.defense.mr.domain.model.ControlType
import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.domain.model.WallCooldownHud
import kotlin.math.ceil

/** One clock for the team. Time advances only while the solo battle is running. */
internal class EngineerRepair(private val sim: BattleSimulation) {
    private var equipped = false
    private var clock = 0.0
    private var next = 45.0
    private var end = 0.0
    private var remaining = 0
    var applied = 0f
        private set
    var pulses = 0
        private set
    val visibleSeconds: Int get() = ceil(end - clock - 0.00001).toInt().coerceIn(0, 15)

    fun reset() {
        equipped = !sim.isCoop && (sim.bonuses.mercLeftId == "merc_iron" || sim.bonuses.mercRightId == "merc_iron")
        clock = 0.0
        next = 45.0
        end = 0.0
        remaining = 0
        applied = 0f
        pulses = 0
    }

    fun step(dt: Float) {
        if (!equipped || dt <= 0f || sim.hp <= 0f) return
        clock += dt
        while (clock + .00001 >= next) {
            if (remaining == 0) {
                remaining = 15
                end = next + 15.0
                sim.onFeedbackEvent?.invoke("工程师维修中 · 每秒恢复 2% 防线耐久，持续 15 秒")
            }
            val previous = sim.hp
            sim.healWall(sim.maxHp * .02f)
            applied += sim.hp - previous
            pulses++
            sim.effects.add(LiveEffect(sim.skinEffectId(), EffectKind.SHOCKWAVE, 0f, BattleSimulation.WALL_Z + .04f,
                radius = .48f, colorHex = 0xFF63F593, life = .42f, maxLife = .42f))
            // First pulse on activation (45..59), next activation at 90, independently of missing HP.
            remaining--
            next = if (remaining == 0) end + 30.0 else next + 1.0
        }
    }
}

/** The two exclusives share one slot. Only the combat loadout controls their effects. */
internal class PrismaticWalls(private val sim: BattleSimulation) {
    private var sun = 0
    private var festival = 0
    private var castSun = false
    private var nextShow = 0.0
    private var now = 0.0
    private val audience = ArrayList<LiveEnemy>()
    private val stageZ = BattleSimulation.WALL_CONTACT_Z + .25f
    private fun period() = sim.wallCooldown(240.0)
    fun cooldownHud(id: String): WallCooldownHud? =
        if (id != "wall_festival" || festival == 0) null
        else WallCooldownHud(id, (nextShow - now).coerceAtLeast(0.0).toFloat(), period().toFloat())

    fun refund(factor: Float) {
        if (nextShow > now) nextShow = now + (nextShow - now) * factor
    }
    private fun LiveEnemy.targetable() = hp > 0f && revivingSec <= 0f && !burrowed

    fun reset() {
        sun = sim.bonuses.wallStar("wall_sunmountain")
        festival = sim.bonuses.wallStar("wall_festival")
        castSun = false
        nextShow = 0.0
        now = 0.0
        audience.clear()
    }

    fun watching(e: LiveEnemy) = festival > 0 && e.festivalUntil > now && !e.isCcImmune
    fun cannotHit(e: LiveEnemy) = watching(e) || (sun > 0 && e.goldenBlindUntil > now && !e.isCcImmune)
    fun immobilized(e: LiveEnemy) = sun > 0 && e.goldenRootUntil > now && !e.isCcImmune
    fun showDamageScale(e: LiveEnemy) = if (festival >= 3 && watching(e)) 1f + .2f * (festival - 1) else 1f

    fun step(dt: Float) {
        if ((sun == 0 && festival == 0) || dt <= 0f) return
        now += dt
        // No repeat interval is listed for 金顶凝光. Use one cast on the first advance.
        if (sun > 0 && !castSun && sim.enemies.any { it.targetable() && it.z <= BattleSimulation.WALL_CONTACT_Z + WallTuning.SUN_DEPTH }) {
            castSun = true
            sim.addWallShield(sim.maxHp * .15f)
            for (e in sim.enemies) if (e.targetable()) {
                if (sim.canApplyControl(e, ControlType.STUN)) {
                    e.goldenBlindUntil = now.toFloat() + sim.negativeDuration(e, if (sun >= 3) 8f else 6f)
                    if (sun >= 3) e.goldenRootUntil = now.toFloat() + sim.negativeDuration(e, (sun - 1).toFloat())
                }
                sim.applyDamage(e, sim.effectiveAtk() * (55 + 5 * sun), ElementType.ENERGY, "wall_sunmountain", allowProc = false)
            }
            sim.emitCoalescedBoom(0f, 1.24f, 1.64f, 0xFFFFDB66, .65f)
            sim.onFeedbackEvent?.invoke("金顶凝光 · 全场闪耀，防线获得 15% 护盾")
        }
        if (festival == 0) return
        for (i in audience.lastIndex downTo 0) {
            val e = audience[i]
            if (!e.targetable() || e.isCcImmune || e.festivalUntil <= now + .00001) {
                audience.removeAt(i)
                e.festivalUntil = 0f
                if (e.targetable() && !e.isCcImmune) {
                    sim.applyDamage(e, sim.effectiveAtk() * (15 + 5 * festival), ElementType.PHYSICAL, "wall_festival", allowProc = false)
                    sim.emitCoalescedBoom(e.x, e.z, .26f, 0xFFFF6A49, .36f)
                }
            } else if (sim.canApplyControl(e, ControlType.PULL)) {
                val travel = 2f * dt
                e.z += (stageZ - e.z).coerceIn(-travel, travel)
            }
        }
        if (now + .00001 >= nextShow && sim.enemies.any { it.targetable() && it.z <= 1.5f && sim.canApplyControl(it, ControlType.STUN) }) {
            startShow()
            nextShow = now + period()
        }
    }

    /** The lethal save can force a show even during recharge, without duplicating the audience. */
    fun encore() {
        if (festival > 0) {
            startShow()
            if (nextShow <= now) nextShow = now + period()
        }
    }

    private fun startShow() {
        for (e in sim.enemies) if (e.targetable() && sim.canApplyControl(e, ControlType.STUN)) {
            if (!watching(e)) audience.add(e)
            e.festivalUntil = now.toFloat() + 10f
            e.windupTimer = 0f
            e.channel = 0f
        }
        sim.effects.add(LiveEffect(sim.skinEffectId(), EffectKind.SHOCKWAVE, 0f, stageZ,
            radius = 1.12f, colorHex = 0xFFFFAE48, life = .9f, maxLife = .9f))
    }
}
