package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ElementType

/** Shared by the console preview and live combat. Guns use a separate conversion rule. */
internal fun CombatBonuses.elementDamageBonus(element: ElementType): Float = when (element) {
    ElementType.PHYSICAL -> physDmgBonus
    ElementType.FIRE -> fireDmgBonus
    ElementType.ICE -> iceDmgBonus
    ElementType.ELECTRIC -> electricDmgBonus
    ElementType.WIND -> windDmgBonus
    ElementType.ENERGY -> energyDmgBonus
}

/** Permanent panel attack only. Temporary mode, weapon and skill bonuses never lift gem ceilings. */
internal fun CombatBonuses.panelAttack(): Float = atkFlat * (1f + atkPct)

@JvmOverloads
internal fun CombatBonuses.gunAttack(
    relicBonus: Float = 0f,
    gunElement: ElementType = ElementType.PHYSICAL,
): Float {
    val physicalAttack = if (gunElement == ElementType.PHYSICAL) physicalSkillAtkFlat else 0
    return (atkFlat + gunAtkFlat + physicalAttack) * (1f + atkPct + relicBonus)
}

internal fun CombatBonuses.gunShotBase(
    attack: Float,
    level: Int,
    gunElement: ElementType = ElementType.PHYSICAL,
    isSplitChild: Boolean = false,
    gunSplitDmgBoost: Boolean = false,
    gunDmgMul: Float = 1f,
    gunAllDmgBoost: Boolean = false,
): Float {
    val primary = BattleSimulation.GUN_MAIN_COEFF
    val gunLv = level.coerceAtLeast(1)
    val gunLv14Mul = if (gunLv >= 14) 1.20f else 1.0f
    val lvScale = 1f + (gunLv - 1) * 0.045f
    val zoneA = 1f + gunResearchBonus + gunCollectionDmgBonus
    // Only physical bullets stack ordinary gun damage with their matching element.
    val zoneBStat = if (gunElement == ElementType.PHYSICAL) gunDmgBonus + physDmgBonus
        else elementDamageBonus(gunElement)
    val allDmgBonus = if (gunAllDmgBoost) 1.0f else 0f
    val gemGunTradeoff = gunPierceDmgDelta + gunVolleyDmgDelta
    // An explicit weapon group supersedes the legacy single-core fallback.
    val gunCore = perSkillCoreDmgBonus["gun"] ?: if (equippedCoreStars.isEmpty()) coreStarDmgBonus else 0f
    val zoneB = (1f + zoneBStat + gunCore + (gunDmgMul - 1f) + allDmgBonus + gemGunTradeoff).coerceAtLeast(0.45f)
    val damage = attack * primary * lvScale * gunLv14Mul * zoneA * zoneB
    return if (isSplitChild) SecondaryDamage.split(damage, gunLv, gunSplitDmgBoost) else damage
}

/** Active-skill multiplier before element, skill-specific mechanics, crit and target modifiers. */
internal fun CombatBonuses.activeSkillScale(
    id: String, level: Int, tier: Int = 1, entryDmgMul: Float = 1f,
): Float {
    val lvMul = (1f + (level.coerceAtLeast(1) - 1) * 0.045f) * 1.15f
    val tierBonus = (tier - 1) * (BattleSimulation.SKILL_TIER_DAMAGE_PERCENT / 100f)
    val zone = 1f + tierBonus + (entryDmgMul - 1f) +
        (perSkillCoreDmgBonus[id] ?: 0f) * 0.45f + (perSkillSkinDmgBonus[id] ?: 0f) * 0.40f +
        (perSkillGemDmgBonus[id] ?: 0f)
    return lvMul * zone.coerceAtLeast(0.05f)
}
