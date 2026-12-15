package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.CampaignHp
import com.starport.defense.mr.domain.model.BattleModeConfig
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.EnemyTier
import com.starport.defense.mr.domain.model.SortieMode
import com.starport.defense.mr.domain.model.StageMutator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FinalChapterAndTrainingTest {
    private fun start(
        id: Int,
        mode: SortieMode,
        coop: Boolean = false,
        sim: BattleSimulation = BattleSimulation(613L),
    ) = sim.apply {
        start(
            StarportCatalog.stageMap.getValue(id),
            CombatBonuses(atkFlat = 1, wallMaxHp = 5_000_000),
            mapOf("gun" to 1),
            coop = coop,
            battleMode = BattleModeConfig(mode = mode),
        )
        cooldowns["gun"] = 9999f
    }

    private val audited = (95..100) + (146..150)

    private fun assertShield(id: Int, unit: BattleSimulation.LiveEnemy) {
        val regen = StageMutator.REGEN_SHIELD in StarportCatalog.stageMap.getValue(id).mutators
        val ratio = if (regen) maxOf(.35f, unit.spec.shieldRatio) else unit.spec.shieldRatio
        assertEquals("Stage $id shield on ${unit.spec.id}", ratio, unit.maxShield / unit.maxHp, 0.00001f)
    }

    @Test
    fun soloLateCampaignAdjustmentsStayOutOfSideModesAndCoop() {
        for (id in audited) {
            val solo = start(id, SortieMode.CAMPAIGN)
            val hp = CampaignHp.forStage(id)
            for (wave in 1..5) {
                reachWave(solo, wave)
                val minions = solo.enemies.filter { it.spec.tier == EnemyTier.NORMAL && !it.auxiliary }
                assertTrue("Stage $id wave $wave had no minions", minions.isNotEmpty())
                for (enemy in minions) {
                    assertEquals(wave, enemy.sourceWave)
                    assertEquals("Stage $id wave $wave", hp.spawnHp(EnemyTier.NORMAL, wave), enemy.maxHp, 0f)
                    assertEquals(enemy.maxHp, enemy.hp, 0f)
                    assertShield(id, enemy)
                }
            }
            val base = start(id, SortieMode.TRIAL)
            val multipliers = mapOf(
                SortieMode.RESCUE to 1f,
                SortieMode.ELITE to 1.32f,
                SortieMode.FOG_MAZE to 1.18f,
                SortieMode.ENDLESS to 1f,
            )
            // Endless mode picks random species. Compare the same wave and remove the archetype
            // factor instead of requiring its random draws to match the fixed campaign schedule.
            val reference = base.enemies.first()
            val referenceUnit = reference.maxHp / reference.spec.hpFactor
            assertEquals(1f, referenceUnit / (110f * BattleSimulation.stageScaleFor(id)), .00001f)
            for ((mode, ratio) in multipliers) {
                val sim = start(id, mode)
                assertEquals(3, sim.enemies.size)
                for (enemy in sim.enemies) {
                    assertTrue(enemy.spec.id in sim.stage.minions)
                    val unit = enemy.maxHp / enemy.spec.hpFactor
                    assertEquals("Stage $id $mode", ratio, unit / referenceUnit, 0.00001f)
                    assertEquals(enemy.maxHp, enemy.hp, 0f)
                    assertShield(id, enemy)
                    assertUnscaledAttack(sim, enemy)
                }
            }
            val coop = start(id, SortieMode.CAMPAIGN, coop = true)
            for (enemy in coop.enemies) {
                assertEquals(1f, enemy.maxHp / enemy.spec.hpFactor / referenceUnit, 0.00001f)
                assertUnscaledAttack(coop, enemy)
            }
        }
        assertTrue(StageMutator.RAPID_REGEN in StarportCatalog.stageMap.getValue(99).mutators)
        assertTrue(StageMutator.DUAL_BOSS in StarportCatalog.stageMap.getValue(100).mutators)
        assertFalse(StageMutator.RAPID_REGEN in StarportCatalog.stageMap.getValue(100).mutators)
    }

    private fun assertUnscaledAttack(sim: BattleSimulation, enemy: BattleSimulation.LiveEnemy) {
        val expected = BattleSimulation.computeEnemyAttackDamage(
            enemy.spec.tier, enemy.spec.id, enemy.attacksAtRange, sim.stage.id)
        assertEquals("Stage ${sim.stage.id} ${enemy.spec.id}", expected,
            sim.enemyAttackDamage(enemy, enemy.attacksAtRange), 0f)
    }

    @Test
    fun soloBossesEachGetFullHpWhileCoopAndEliteStillSplitTheTrialBudget() {
        fun timedSpawns(id: Int, mode: SortieMode, coop: Boolean = false): List<BattleSimulation.LiveEnemy> {
            val sim = start(id, mode, coop)
            val units = mutableListOf<BattleSimulation.LiveEnemy>()
            for (tick in 1..8_000) {
                sim.enemies.clear()
                sim.step(0.05f)
                sim.enemies.filterTo(units) { it.isElite || it.isBoss }
                if (!sim.running) break
            }
            assertTrue("Stage $id $mode did not finish", sim.lastResult?.victory == true)
            return units
        }
        for (id in audited) {
            val campaign = timedSpawns(id, SortieMode.CAMPAIGN)
            val reference = timedSpawns(id, SortieMode.TRIAL)
            val stage = StarportCatalog.stageMap.getValue(id)
            val trialBoss = reference.single { it.isBoss }
            val trialElite = reference.single { it.isElite }
            val hp = CampaignHp.forStage(id)
            assertEquals(stage.eliteIds + stage.bossIds, campaign.map { it.spec.id })
            for (unit in campaign) {
                val expected = if (unit.isElite) hp.elite else hp.boss
                assertEquals("Stage $id ${unit.spec.id}", expected, unit.maxHp, 0f)
                assertShield(id, unit)
            }
            if (stage.bossIds.size == 2) {
                val squad = campaign.filter { it.isBoss }
                assertFalse(squad.first().rewardEligible)
                assertTrue(squad.last().rewardEligible)
                for ((mode, scale) in listOf(SortieMode.CAMPAIGN to 1f, SortieMode.ELITE to 1.32f)) {
                    val units = timedSpawns(id, mode, coop = mode == SortieMode.CAMPAIGN)
                    assertEquals(stage.eliteIds + stage.bossIds, units.map { it.spec.id })
                    val bosses = units.filter { it.isBoss }
                    assertEquals(.45f * scale, bosses.first().maxHp / trialBoss.maxHp, .00001f)
                    assertEquals(.55f * scale, bosses.last().maxHp / trialBoss.maxHp, .00001f)
                    assertEquals(scale, units.single { it.isElite }.maxHp / trialElite.maxHp, .00001f)
                }
            }
        }
    }

    private fun reachWave(sim: BattleSimulation, target: Int) {
        repeat(4_000) {
            if (sim.wave == target) return
            sim.enemies.clear()
            sim.step(0.05f)
        }
        error("Did not reach wave $target")
    }

    @Test
    fun trainingPaysFailureRewardsOnceAndNeverCountsAsAnEndlessWin() {
        val sim = start(91, SortieMode.ENDLESS)
        var calls = 0
        sim.onBattleFinished = { calls++ }
        reachWave(sim, 5)
        sim.pauseBattle()
        sim.finishTraining()
        sim.finishTraining()
        val result = requireNotNull(sim.lastResult)
        assertEquals(1, calls)
        assertTrue(sim.trainingSettlement)
        assertFalse(result.victory)
        assertEquals(0, result.stars)
        assertEquals(0, result.rewardDiamonds)
        assertEquals(1, result.rewardGems)
        assertEquals(5, result.reachedWave)
        start(91, SortieMode.ENDLESS, sim = sim)
        assertFalse(sim.trainingSettlement)
        reachWave(sim, 5)
        sim.finish(victory = false)
        assertTrue(sim.lastResult!!.victory)
        assertEquals(50, sim.lastResult!!.rewardDiamonds)
    }

    @Test
    fun practiceRoutePaysExactlyTheBudgetedGoldAndRetreatPaysNothing() {
        for ((mode, wave, gold) in listOf(
            Triple(SortieMode.ELITE, 8, 2390),
            Triple(SortieMode.TRIAL, 6, 1750),
        )) {
            val sim = start(91, mode)
            reachWave(sim, wave)
            sim.finishTraining()
            assertEquals(gold, sim.lastResult!!.rewardGold)
            assertFalse(sim.lastResult!!.victory)
            start(91, mode, sim = sim)
            reachWave(sim, wave)
            sim.requestRetreatConfirm()
            sim.finishTraining()
            assertNull(sim.lastResult)
            sim.stopToLobby()
            sim.finishTraining()
            assertNull(sim.lastResult)
        }
    }
}
