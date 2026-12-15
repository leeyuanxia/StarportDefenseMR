package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.engine.BattleSimulation.Companion.BLADE_WIDTH
import com.starport.defense.mr.domain.engine.BattleSimulation.Companion.SKILL_PROJECTILE_SPEED_SCALE
import com.starport.defense.mr.domain.engine.BattleSimulation.Companion.SPAWN_Z
import com.starport.defense.mr.domain.engine.BattleSimulation.Companion.WALL_Z
import com.starport.defense.mr.domain.engine.BattleSimulation.EffectKind
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveBullet
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveCrawler
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveDrone
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEffect
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.BattleSimulation.LivePool
import com.starport.defense.mr.domain.model.ControlType
import com.starport.defense.mr.domain.model.ElementType
import kotlin.math.*

private fun LiveEnemy.near(x: Float, z: Float, radius: Float): Boolean =
    hp > 0f && !burrowed && revivingSec <= 0f && hypot(this.x - x, this.z - z) <= radius + hitRadius

// PULL normally moves along the lane. These effects attract in two dimensions, but must
// still respect the shared immunity, shield, phase armour and wall-root checks.
internal fun BattleSimulation.pullToPoint(e: LiveEnemy, x: Float, z: Float, distance: Float) {
    val dx = x - e.x
    val dz = z - e.z
    val r = hypot(dx, dz)
    if (r < .001f || distance <= 0f) return
    val old = e.z
    val travel = minOf(distance, r)
    if (applyControl(e, ControlType.PULL, travel)) {
        e.x = (e.x + travel * dx / r).coerceIn(-.90f, .90f)
        e.z = (old + travel * dz / r).coerceIn(e.wallStopZ, SPAWN_Z)
    }
}

/** Secondary area hits never advance their own counters or trigger skin chains. */
internal fun BattleSimulation.bladeShockwave(x: Float, z: Float, damage: Float) {
    val frost = "blade_frost_wave" in takenEntryIds
    val radius = .30f
    emitCoalescedBoom(x, z, radius, if (frost) 0xFF70CBFF else 0xFF37E8C3, .32f)
    for (e in enemies) {
        if (!e.near(x, z, radius)) continue
        if (applyDamage(e, SecondaryDamage.blast(damage) * (if (frost) 1.5f else 1f), ElementType.WIND, "vibro_blade",
                allowProc = false, triggerSkillHit = false) == 0f) continue
        pullToPoint(e, x, z, .18f)
        if (frost) applyIceFreeze(e, 1f)
    }
}

internal fun BattleSimulation.expireIceField(p: LivePool) {
    if ("zero_end_boom" in takenEntryIds) {
        emitCoalescedBoom(p.x, p.z, p.radius, 0xFF8BE7FF, .35f)
        for (e in enemies) {
            if (e.aboveGround || !e.near(p.x, p.z, p.radius)) continue
            applyDamage(e, SecondaryDamage.blast(p.dps), ElementType.ICE, "zero_field", allowProc = false,
                triggerSkillHit = false, explosion = true)
        }
    }
    if ("zero_shards" !in takenEntryIds) return
    val level = skillLevels["zero_field"] ?: 1
    val pierce = if ("zero_shard_pierce" in takenEntryIds) 5 else 1
    val speed = 1.6f * (1f + bonuses.skillSpeedBonus)
    repeat(4) { i ->
        val angle = i * 1.5707964f
        emitSkinShot(LiveBullet(
            skinEffectId(), p.x, p.z, .12f, cos(angle) * speed, sin(angle) * speed,
            damage = SecondaryDamage.iceShard(effectiveAtk()) * if ("cryo_mini_dmg" in takenEntryIds) 1.8f else 1f,
            element = ElementType.ICE, colorHex = 0xFF7DD3FC, pierceLeft = pierce, canSplit = false,
            sourceSkill = "zero_field", life = .7f, isSplitChild = true, fragment = true,
            skillMetaLv = level, cryoConeFragment = true, visualScale = .72f,
        ))
    }
}

internal fun BattleSimulation.thunderArc(p: LivePool, dt: Float) {
    p.thunderIn -= dt
    if (p.thunderIn > .00001f) return
    p.thunderIn += .5f
    var count = 0
    var pick: LiveEnemy? = null
    for (e in enemies) {
        if (e.near(p.x, p.z, p.radius * 1.6f) && skinRoll() * ++count < 1f) pick = e
    }
    val target = pick ?: return
    if (applyDamage(target, p.dps * .5f, ElementType.ELECTRIC, "singularity",
            allowProc = false, triggerSkillHit = false) == 0f) return
    effects.add(LiveEffect(skinEffectId(), EffectKind.BEAM, p.x, p.z, target.x, target.z,
        .035f, 0xFF9C9AFF, .14f, .14f))
    applyControl(target, ControlType.PARALYZE, 1f)
}

internal fun BattleSimulation.crawlerBlast(x: Float, z: Float, damage: Float) {
    val radius = .31f
    emitCoalescedBoom(x, z, radius, 0xFFFFBA65, .28f)
    for (e in enemies) {
        if (!e.aboveGround && e.near(x, z, radius)) applyDamage(e, damage, ElementType.PHYSICAL,
            "crawler", allowProc = false, triggerSkillHit = false, explosion = true)
    }
}

internal fun BattleSimulation.bombard(c: LiveCrawler, dt: Float) {
    c.barrageIn -= dt
    if (c.barrageIn > .00001f) return
    c.barrageIn += .75f
    var target: LiveEnemy? = null
    var nearest = Float.POSITIVE_INFINITY
    for (e in enemies) {
        if (e.aboveGround || e.burrowed || e.hp <= 0f || e.revivingSec > 0f) continue
        val distance = hypot(e.x - c.x, e.z - c.z)
        if (distance < nearest) {
            nearest = distance
            target = e
        }
    }
    target ?: return
    effects.add(LiveEffect(skinEffectId(), EffectKind.MISSILE_ARC, c.x, c.z, target.x, target.z,
        .09f, 0xFFFFC568, .18f, .18f))
    crawlerBlast(target.x, target.z, c.damagePerSec)
}

/** The unmodified slash has the base blade coefficient, width and penetration.
 * Secondary shots cannot produce more blades or advance the drone hit counter. */
internal fun BattleSimulation.droneBlade(d: LiveDrone, target: LiveEnemy) {
    val dx = target.x - d.x
    val dz = target.z - d.z
    val r = hypot(dx, dz)
    val speed = 2.35f * SKILL_PROJECTILE_SPEED_SCALE
    emitSkinShot(LiveBullet(
        skinEffectId(), d.x, d.z, .14f,
        if (r > .001f) speed * dx / r else 0f,
        if (r > .001f) speed * dz / r else speed,
        damage = effectiveSkillAtk(ElementType.WIND) * .66f, element = ElementType.WIND,
        colorHex = 0xFF2DD4BF, pierceLeft = 5, canSplit = false, sourceSkill = "vibro_blade",
        life = 1.05f / SKILL_PROJECTILE_SPEED_SCALE, isSplitChild = true, hitWidth = BLADE_WIDTH * .5f,
    ))
}

internal fun BattleSimulation.releaseSaws(d: LiveDrone, level: Int) {
    val scale = if (level >= 10) 2f else 1f
    val damage = effectiveSkillAtk(ElementType.PHYSICAL) * .34f * d.damageMultiplier
    repeat(2) { i ->
        val angle = d.angle + i * 3.1415927f
        emitSkinShot(LiveBullet(
            skinEffectId(), d.x, d.z, .13f, cos(angle) * .95f, sin(angle) * .95f,
            damage = damage, element = ElementType.PHYSICAL, colorHex = 0xFF71E8FF,
            pierceLeft = 5, canSplit = false, sourceSkill = "swarm_drone", life = 1.5f,
            hitWidth = .075f * scale, visualScale = scale, isSplitChild = true, fragment = true,
        ).also { it.sawSpin = 4.18879f })
    }
}
