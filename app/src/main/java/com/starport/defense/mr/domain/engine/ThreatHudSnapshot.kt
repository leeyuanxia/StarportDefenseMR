package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.model.EnemyDebuff.*
import com.starport.defense.mr.domain.model.EnemyDebuff
import com.starport.defense.mr.domain.model.EnemyDebuffHud
import com.starport.defense.mr.domain.model.ThreatHud
import kotlin.math.ceil

/** Render path: read only live, applied states. No lists, labels or timestamps per frame. */
internal fun LiveEnemy.debuffMask(): Int {
    if (!isBoss && !isElite) return 0
    return appliedDebuffs()
}

/** Shared by tabletop VFX for ordinary enemies and the elite/boss ribbon. */
internal fun LiveEnemy.appliedDebuffs(): Int {
    if (hp <= 0f) return 0
    var mask = 0
    if (isDeepFrozen) mask = mask or DEEP_FREEZE.bit
    if (fearTimer > 0f) mask = mask or FEAR.bit
    if (!isCcImmune) {
        if (!isDeepFrozen && freezeTimer > 0f) mask = mask or FREEZE.bit
        if (paralyzeTimer > 0f) mask = mask or PARALYZE.bit
        if (stunTimer > 0f) mask = mask or STUN.bit
        if (slowTimer > 0f || frostTrailSlow) mask = mask or SLOW.bit
    }
    if (grievousTimer > 0f) mask = mask or GRIEVOUS.bit
    if (shockTimer > 0f) mask = mask or SHOCK.bit
    if ((vulnerableTimer > 0f && vulnerablePct > 0f) || bladeWoundTimer > 0f ||
        coralStacks > 0 || coralAftershock > 0f) mask = mask or VULNERABLE.bit
    if (brokenTimer > 0f) mask = mask or BROKEN.bit
    if (frostbiteTimer > 0f && frostbiteStacks > 0) mask = mask or FROSTBITE.bit
    if (permanentBurn || burnTimer > 0f || windBurnTimer > 0f) mask = mask or BURN.bit
    if (elecBurnTimer > 0f) mask = mask or ELECTRIC_BURN.bit
    if (thermoBurnTimer > 0f) mask = mask or THERMAL_BURN.bit
    if (bleedTimer > 0f) mask = mask or BLEED.bit
    if (noSplit && spec.splitCount > 0 && spec.splitChildId != null) mask = mask or NO_SPLIT.bit
    return mask
}

private fun LiveEnemy.debuffDetails(freezeDecay: Float): List<EnemyDebuffHud> {
    var mask = debuffMask()
    if (mask == 0) return emptyList()
    val result = ArrayList<EnemyDebuffHud>(Integer.bitCount(mask))
    while (mask != 0) {
        val kind = EnemyDebuff.entries[Integer.numberOfTrailingZeros(mask)]
        val duration = when (kind) {
            DEEP_FREEZE -> deepFreezeTimer
            FREEZE -> freezeTimer / freezeDecay
            FEAR -> fearTimer
            PARALYZE -> paralyzeTimer
            STUN -> stunTimer
            SLOW -> slowTimer.takeIf { it > 0f }
            GRIEVOUS -> grievousTimer
            SHOCK -> shockTimer
            VULNERABLE -> maxOf(vulnerableTimer, bladeWoundTimer, coralAftershock).takeIf { it > 0f }
            BROKEN -> brokenTimer
            FROSTBITE -> frostbiteTimer
            BURN -> if (permanentBurn) null else maxOf(burnTimer, windBurnTimer)
            ELECTRIC_BURN -> elecBurnTimer
            THERMAL_BURN -> thermoBurnTimer
            BLEED -> bleedTimer
            NO_SPLIT -> null
        }
        val stacks = when (kind) {
            FROSTBITE -> frostbiteStacks
            VULNERABLE -> coralStacks
            else -> 0
        }
        result.add(EnemyDebuffHud(kind, duration?.let { ceil(it).toInt() }, stacks))
        mask = mask and (mask - 1)
    }
    return result
}

/** A campaign can have one elite and two simultaneous bosses. In endless runs
 * give bosses priority on the ribbon. Every live elite still has tabletop badges. */
internal fun threatHud(
    enemies: List<LiveEnemy>,
    elapsedSec: Float,
    endless: Boolean,
    freezeDecay: Float,
): List<ThreatHud> {
    var targets: ArrayList<LiveEnemy>? = null
    for (i in enemies.indices) {
        val e = enemies[i]
        if ((!e.isBoss && !e.isElite) || e.hp <= 0f) continue
        val list = targets ?: ArrayList<LiveEnemy>(3).also { targets = it }
        if (list.size < 3) list.add(e)
        else if (e.isBoss) {
            val lastElite = list.indexOfLast { it.isElite }
            if (lastElite >= 0) {
                // Preserve arrival order among bosses for the primary boss fields.
                list.removeAt(lastElite)
                list.add(e)
            }
        }
    }
    return targets?.map { e ->
        val left = when {
            !e.isBoss || e.enraged -> 0f
            endless -> 300f - e.spawnAge
            else -> BattleSimulation.BOSS_ENRAGE_TIME_SEC - elapsedSec
        }
        ThreatHud(
            e.id, e.spec.name, e.isBoss, (e.hp / e.maxHp.coerceAtLeast(1f)).coerceIn(0f, 1f),
            e.enraged, ceil(left.coerceAtLeast(0f)).toInt(), e.debuffDetails(freezeDecay),
            when {
                e.revivingSec > 0f -> "重组 ${ceil(e.revivingSec).toInt()}s"
                e.channel > 0f -> "蓄力 ${ceil(e.channel).toInt()}s"
                e.phaseArmor > 0f -> when (e.spec.codexId) {
                    "B05" -> "再生中"
                    "E07", "E09", "E17", "B12" -> "装甲强化"
                    else -> null
                }
                else -> null
            },
        )
    } ?: emptyList()
}
