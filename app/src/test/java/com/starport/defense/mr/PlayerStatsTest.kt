package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.*
import com.starport.defense.mr.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class PlayerStatsTest {
    @Test fun starterPowerUsesOnlyActivePreset() {
        val fresh = StarportCatalog.freshStarterSaveState(0L)
        assertEquals(10, StarportCatalog.computePower(fresh))
        // Same grade histogram as the stage-3 save. Its previous linear score was 9,365.
        val grades = listOf(3, 3, 2, 3, 2, 3, 2, 3, 3, 3, 4)
        val gems = grades.mapIndexed { i, grade ->
            val slot = EquipSlot.entries[i % 6]
            GemItem("test$i", slot, i / 6, grade, "crit_rate", "", "", 0.01f)
        }
        val save = fresh.copy(
            commanderLevel = 3, selectedStageId = 3, gunResearchLevel = 15,
            skillLevels = mapOf("gun" to 2, "thermo" to 3, "cryo" to 2, "arc" to 2),
            activePreset = 1, gemPresets = listOf(emptyMap(), gems.groupBy { it.slot }),
        )
        val score = StarportCatalog.powerBreakdown(save)
        assertEquals(940, score.gems)
        assertEquals(900, score.skills)
        assertEquals(350, score.research)
        assertEquals(10, score.gunSkins)
        assertEquals(2200, score.total)
        assertEquals(score.total, StarportCatalog.computeBonuses(save).playerPower)
        assertEquals(score.total - score.gems, StarportCatalog.computePower(save.copy(activePreset = 0)))
        assertEquals(2600, StarportCatalog.recommendedPowerForStage(3))
    }

    @Test fun previewMatchesBattleAtGunMilestonesWithNoTemporaryEffects() {
        val stats = CombatBonuses(
            atkFlat = 92, atkPct = 0.25f, gunAtkFlat = 68, physicalSkillAtkFlat = 500,
            gunDmgBonus = 0.18f, gunCoeffBonus = 0.18f, gunResearchBonus = 0.20f,
            gunCollectionDmgBonus = 0.10f, perSkillCoreDmgBonus = mapOf("gun" to 0.15f),
            gunVolleyDmgDelta = -0.10f, physDmgBonus = 0.12f, fireDmgBonus = 0.42f,
        )
        assertEquals(115f, stats.panelAttack(), 0f)
        assertEquals(825f, stats.gunAttack(), 0f)
        for (level in listOf(1, 13, 14, 22, 31)) {
            val sim = BattleSimulation(7L)
            sim.start(StarportCatalog.stageMap.getValue(3), stats, mapOf("gun" to level), coop = false)
            val scaling = 0.24f * (1f + (level - 1) * 0.045f) * (if (level >= 14) 1.20f else 1f) * 1.30f
            val base = 825f * scaling
            assertEquals(base * 1.35f, stats.gunShotBase(stats.gunAttack(), level), 0.001f)
            val fireAttack = stats.gunAttack(gunElement = ElementType.FIRE)
            assertEquals(200f, fireAttack, .001f)
            assertEquals(200f * scaling * 1.47f, stats.gunShotBase(fireAttack, level, ElementType.FIRE), .001f)
            assertEquals(stats.gunShotBase(stats.gunAttack(), level), sim.computeGunShotBaseDamage(), 0.001f)
            assertEquals(base * 1.35f * .4f * (if (level >= 22) 1.25f else 1f), sim.computeGunShotBaseDamage(true), 0.001f)
        }
    }

    @Test fun allSixElementsAndSkillBonusesStaySeparate() {
        val stats = CombatBonuses(
            physDmgBonus = 0.09f, fireDmgBonus = 0.12f, iceDmgBonus = 0.16f,
            electricDmgBonus = 0.22f, windDmgBonus = 0.33f, energyDmgBonus = 0.44f,
            perSkillGemDmgBonus = mapOf("arc" to 0.25f), perSkillSkinDmgBonus = mapOf("arc" to 0.5f),
            perSkillCoreDmgBonus = mapOf("arc" to 0.4f),
        )
        assertEquals(listOf(0.09f, 0.12f, 0.16f, 0.22f, 0.33f, 0.44f), ElementType.entries.map(stats::elementDamageBonus))
        assertEquals(1.15f * 1.045f * 1.63f, stats.activeSkillScale("arc", 2), 0.0001f)
        assertEquals(1.15f, stats.activeSkillScale("thermo", 1), 0.0001f)
    }

    @Test fun permanentAttackExcludesCommanderResearchCoreAndMercenaryProgress() {
        val fresh = StarportCatalog.freshStarterSaveState(0L)
        val start = StarportCatalog.computeBonuses(fresh)
        val progressed = fresh.copy(
            commanderLevel = 40, gunResearchLevel = 150, skillLevels = mapOf("gun" to 31),
            cosmeticStars = fresh.cosmeticStars + mapOf("core_cryo" to 5, "merc_iron" to 5),
            mercAdvanceLevels = mapOf("merc_iron" to 11),
        )
        val bonus = StarportCatalog.computeBonuses(progressed)
        assertTrue(bonus.mercCodexAtk > start.mercCodexAtk)
        assertTrue(bonus.gunResearchBonus > start.gunResearchBonus)
        assertTrue(bonus.playerPower > start.playerPower)
        assertEquals(64f, bonus.panelAttack(), 0f)
        assertEquals(start.gunAttack(), bonus.gunAttack(), 0f)
        val skin = progressed.copy(cosmeticStars = progressed.cosmeticStars + ("cmd_crimson" to 3))
        val helmet = EquipSlot.HELMET
        val gear = skin.copy(equipSlots = skin.equipSlots + (helmet to EquipSlotState(helmet, 0, 0, 2)))
        assertEquals(102f, StarportCatalog.computeBonuses(skin).panelAttack(), 0f)
        assertEquals(106f, StarportCatalog.computeBonuses(gear).panelAttack(), 0f)
        val equipped = gear.copy(equippedCoreGroups = listOf(SkillCosmeticSlotGroup("cryo", listOf("core_cryo"))))
        val active = StarportCatalog.computeBonuses(equipped)
        assertEquals(106f, active.panelAttack(), 0f)
        assertEquals(600, StarportCatalog.powerBreakdown(equipped).effects)
        assertEquals(StarportCatalog.computePower(equipped), active.playerPower)
    }

    @Test fun damageAndGemCapIgnoreRatingAndTemporaryAttack() {
        fun hit(power: Int, attack: Int, cap: Float, relic: Float): Float {
            val sim = BattleSimulation(91L)
            sim.start(StarportCatalog.stageMap.getValue(1),
                CombatBonuses(atkFlat = attack, critRate = 0f, playerPower = power, gunAtkFlat = 555,
                    pctHpGeneric = 0.04f, instantKillChance = if (cap > 0) 1f else 0f, instantKillAtkCapMul = cap),
                emptyMap(), coop = false, battleMode = BattleModeConfig(mazeRelicAtkBonus = relic))
            val enemy = BattleSimulation.LiveEnemy(101, StarportCatalog.enemyMap.getValue("sw_grub"),
                0f, 1.4f, 0f, 1_000_000f, 1_000_000f, 0f, 0f, 0)
            return sim.applyDamage(enemy, 10f, ElementType.ICE, "cryo")
        }
        val base = hit(0, 64, 0f, 0f)
        assertEquals(base, hit(999_999, 64, 0f, 0.18f), 0.001f)
        assertEquals(3f * 64f, hit(1, 128, 0f, 0.18f) - base, 0.01f)
        for (multiplier in listOf(2500f, 5000f, 10000f)) {
            assertEquals(64f * multiplier, hit(999_999, 64, multiplier, 0.18f), 0.1f)
        }
        assertEquals(100_000f, BattleSimulation.AIRSTRIKE_GEM_CAP, 0f)
        assertEquals(150_000f, BattleSimulation.L2_PERCENT_ATK_CAP_MUL, 0f)
    }

    @Test fun everySlotHasDurationAndItDoesNotRaiseDamageVsDebuffedTargets() {
        val fresh = StarportCatalog.freshStarterSaveState(0L)
        fun bonuses(gem: GemItem) = StarportCatalog.computeBonuses(
            fresh.copy(gemPresets = listOf(mapOf(gem.slot to listOf(gem)))))
        val ext = StarportCatalog.affixPool.filter { it.key.startsWith("cc_ext") }
        assertEquals(EquipSlot.entries.toSet(), ext.map { it.slot }.toSet())
        for (template in ext) for (rarity in 3..7) {
            val gem = StarportCatalog.createGemFromTemplate(template, rarity, "duration")
            assertTrue(gem.displayLabel.startsWith("负面延长"))
            val b = bonuses(gem)
            assertEquals((rarity - 2) * 0.1f, b.ccDurationBonus, 0.0001f)
            assertEquals(0f, b.statusDmgBonus, 0f)
        }
        val damage = StarportCatalog.createGemFromTemplate(StarportCatalog.affixPool.first { it.key == "status_dmg_ag" }, 3, "damage")
        assertEquals("异常增伤+18%", damage.displayLabel)
        assertEquals(0f, bonuses(damage).ccDurationBonus, 0f)
        assertEquals(0.18f, bonuses(damage).statusDmgBonus, 0.0001f)
    }
}
