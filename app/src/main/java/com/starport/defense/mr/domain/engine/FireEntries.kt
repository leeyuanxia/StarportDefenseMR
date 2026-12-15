package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.catalog.StarportSkillData
import com.starport.defense.mr.domain.engine.BattleSimulation.CastEffect
import com.starport.defense.mr.domain.engine.BattleSimulation.EffectKind
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEffect
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.model.ElementType
import kotlin.math.hypot

internal fun thermoBodyScale(superThermo: Boolean): Float = if (superThermo) 1.20f else .78f

/** Only queried by the component named on the card, after the cast's common multiplier. */
internal fun BattleSimulation.fireEntryDamage(id: String): Float =
    if (id in takenEntryIds) StarportSkillData.entryById.getValue(id).dmgAdd else 0f

/** One aftershock sequence per cast. The small bombs cannot schedule another rain. */
internal class BarrageRain(
    time: Float, private val origin: Float, private val damage: Float, private val radius: Float,
) : CastEffect() {
    private var next = time + .5f
    private var remaining = 6
    val finished get() = remaining == 0

    fun step(sim: BattleSimulation, aim: SkillTargeting) {
        if (sim.elapsedSec + .0001f < next) return
        next += .5f
        remaining--
        val target = aim.begin("star_barrage", origin) ?: return
        val x = target.x
        val z = target.z
        sim.effects.add(LiveEffect(sim.skinEffectId(), EffectKind.METEOR, x, z, radius = radius,
            colorHex = 0xFFFFA340, life = .32f, maxLife = .32f))
        sim.emitCoalescedBoom(x, z, radius, 0xFFFF7933, .25f, .8f)
        for (enemy in sim.enemies) {
            if (!enemy.hp.isFinite() || enemy.hp <= 0f || enemy.burrowed || enemy.revivingSec > 0f) continue
            if (hypot(enemy.x - x, enemy.z - z) > radius + enemy.hitRadius) continue
            sim.applyDamage(enemy, damage, ElementType.PHYSICAL, "star_barrage", allowProc = false)
        }
    }
}

internal fun BattleSimulation.deathBlast(victim: LiveEnemy, skill: String, damage: Float, radius: Float) {
    emitCoalescedBoom(victim.x, victim.z, radius, 0xFFFF7040, .35f)
    for (enemy in enemies) {
        if (enemy === victim || enemy.hp <= 0f || enemy.burrowed || enemy.revivingSec > 0f) continue
        if (hypot(enemy.x - victim.x, enemy.z - victim.z) <= radius + enemy.hitRadius)
            applyDamage(enemy, damage, ElementType.FIRE, skill, allowProc = false, explosion = true)
    }
}
