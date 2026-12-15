package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.domain.model.StageMutator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LargeHealthPrecisionTest {
    private val huge = 1_000_000_000_000f
    private val stats = CombatBonuses(atkFlat = 100, critRate = 0f)
    private val spec = StarportCatalog.enemyMap.getValue("sw_grub").copy(weakElements = emptySet())

    private fun battle(bonuses: CombatBonuses = stats, mutators: List<StageMutator> = emptyList()) =
        BattleSimulation(127L).apply {
            start(StarportCatalog.stageMap.getValue(1).copy(mutators = mutators),
                bonuses, mapOf("gun" to 1), coop = false, customSeed = 127L)
            enemies.clear()
            cooldowns["gun"] = 999f
        }

    private fun target(health: Float = huge, shield: Float = 0f) =
        LiveEnemy(700, spec, 0f, BattleSimulation.SPAWN_Z, 0f, health, health, shield, shield, 0)

    @Test fun smallHitsStatusDamageAndHealingShareTheSameBalance() {
        val sim = battle()
        for (health in listOf(100_000_000_000f, huge, 3_000_000_000_000f)) {
            val e = target(health)
            repeat(1_200) {
                sim.applyDamage(e, 100f, ElementType.PHYSICAL, "test", allowProc = false)
                sim.applyNonGemPercent(e, 17f, ElementType.PHYSICAL, "test")
                e.bleedTimer = 1f
                e.bleedDps = 11f
                sim.tickNegativeDamage(e, 1f)
                e.healHp(3f)
            }
            assertEquals(150_000.0, health.toDouble() - e.preciseHp, .001)
            assertEquals(e.preciseHp.toFloat(), e.hp, 0f)
            assertTrue(e.hp < health)
        }
    }

    @Test fun tinyHitEndsTheFullHealthCriticalBonusUntilFullyHealed() {
        val sim = battle(stats.copy(fullHpGuaranteedCrit = true, critDmg = 2f))
        val e = target()
        fun hit() = sim.applyDamage(e, 10f, ElementType.PHYSICAL, "test")
        assertEquals(-20f, hit(), 0f)
        assertEquals(10f, hit(), 0f)
        e.healHp(29f)
        assertEquals(1f, e.missingHp, 0f)
        assertEquals(10f, hit(), 0f)
        e.healHp(12f)
        assertEquals(e.preciseMaxHp, e.preciseHp, 0.0)
        assertEquals(-20f, hit(), 0f)
    }

    @Test fun shieldDamageAndRestorationCarryThroughToTheBreakingHit() {
        val sim = battle()
        val e = target(shield = huge)
        repeat(1_000) {
            sim.applyDamage(e, 40f, ElementType.PHYSICAL, "test", allowProc = false)
            e.loseShield(5f)
            e.restoreShield(2f)
        }
        assertEquals(43_000.0, huge.toDouble() - e.preciseShield, 0.0)
        assertEquals(e.preciseMaxHp, e.preciseHp, 0.0)
        e.restoreShield(50_000f)
        assertEquals(huge.toDouble(), e.preciseShield, 0.0)
        e.preciseShield = 15.5
        sim.applyDamage(e, 20f, ElementType.ENERGY, "test", allowProc = false, neutral = true)
        assertEquals(0.0, e.preciseShield, 0.0)
        assertEquals(10f, e.missingHp, .001f)
    }

    @Test fun regenerationCapAppliesPerSecondAcrossFrameRatesAndWounds() {
        for (fps in listOf(20, 60, 90, 120)) {
            val sim = battle(mutators = listOf(StageMutator.RAPID_REGEN))
            val e = target().apply {
                preciseHp -= 2_000_000.0
                grievousTimer = .5f
                freezeTimer = 5f
            }
            sim.enemies.add(e)
            val before = e.preciseHp
            repeat(fps) { sim.step(1f / fps) }
            assertEquals("fps=$fps", BattleSimulation.REGEN_PER_SECOND_CAP * .75, e.preciseHp - before, 1.0)
        }
    }

    @Test fun loweringTheCeilingPreservesEarlierHitsAndLimitsLaterHealing() {
        val e = target()
        e.preciseHp -= 60.0
        e.reduceMaxHp(20.0, subtractHp = false)
        assertEquals(40f, e.missingHp, 0f)
        e.reduceMaxHp(50.0, subtractHp = true)
        assertEquals(40f, e.missingHp, 0f)
        e.healHp(100f)
        assertEquals(huge.toDouble() - 70.0, e.preciseHp, 0.0)
        e.reduceMaxHp(huge.toDouble(), subtractHp = false)
        assertEquals(1.0, e.preciseMaxHp, 0.0)
        assertEquals(1.0, e.preciseHp, 0.0)
    }
}
