package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.CampaignHp
import com.starport.defense.mr.domain.engine.Reinforcement
import com.starport.defense.mr.domain.model.BattleOverlay
import com.starport.defense.mr.domain.model.BattleModeConfig
import com.starport.defense.mr.domain.model.SortieMode
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ControlType
import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.domain.model.EnemyTier
import com.starport.defense.mr.domain.model.StageMutator
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.pow

class CampaignDirectorTest {
    private fun battle(
        stage: Int = 1,
        coop: Boolean = false,
        mode: SortieMode = SortieMode.CAMPAIGN,
    ) = BattleSimulation(150L).apply {
        start(StarportCatalog.stageMap.getValue(stage),
            CombatBonuses(atkFlat = 1, critRate = 0f, wallMaxHp = 5_000_000),
            mapOf("gun" to 1), coop = coop, battleMode = BattleModeConfig(mode = mode))
        activeSkills.clear()
        cooldowns["gun"] = 9_999f
    }

    private fun BattleSimulation.actor(id: String): LiveEnemy =
        LiveEnemy(800 + enemies.size, StarportCatalog.enemyMap.getValue(id), 0f, 2f, 0f,
            100_000f, 100_000f, 0f, 0f, 0).also { enemies.add(it) }

    @Test fun everyAttackCurveGrowsAndSideModesKeepTheContinuousLateHealthBase() {
        assertEquals(.118f * .8f, BattleSimulation.BASE_MARCH_SPEED, .000001f)
        for ((id, ranged) in listOf("sw_grub" to false, "si_frost" to true, "sw_acid" to false,
            "sw_brood" to false, "sw_boss_queen" to false)) {
            val tier = StarportCatalog.enemyMap.getValue(id).tier
            fun damage(stage: Int) = BattleSimulation.computeEnemyAttackDamage(tier, id, ranged, stage)
            for (stage in 2..150) assertTrue("$id $stage", damage(stage) > damage(stage - 1))
            assertTrue(damage(11) >= damage(10) * 1.01f)
            assertEquals(1.012f.pow(50), damage(150) / damage(100), .0001f)
        }
        for (stage in 101..150) {
            val basic = BattleSimulation.stageScaleFor(stage) / BattleSimulation.stageScaleFor(100)
            val major = basic * BattleSimulation.eliteBossHpBoostForStage(stage) /
                BattleSimulation.eliteBossHpBoostForStage(100)
            assertEquals(1.012f.pow(stage - 100), basic, .0001f)
            assertEquals(1.016f.pow(stage - 100), major, .0001f)
        }
    }

    @Test fun soloOpeningAdvancesHpWhenTheNextWaveArrivesAfterFourSeconds() {
        val openingHp = CampaignHp.forStage(1).normal
        for (stage in 1..5) {
            val sim = battle(stage)
            assertEquals(3, sim.enemies.size)
            sim.enemies.forEach { assertEquals(openingHp, it.maxHp, 0f) }
            sim.enemies.clear()
            repeat(79) { sim.step(.05f) }
            assertTrue(sim.enemies.isEmpty())
            assertEquals(1, sim.wave)
            sim.step(.05f)
            assertEquals(2, sim.wave)
            assertEquals(openingHp * 1.1f, sim.enemies.single().maxHp, 0f)
        }
    }

    @Test fun occupiedSoloFieldUsesTwentySecondsThroughWaveTenThenFifteen() {
        val sim = battle(150)
        assertEquals(0f, sim.waveStartTimeSec(1), 0f)
        for (w in 1..19) {
            assertEquals("After wave $w", if (w < 10) 20f else 15f, sim.waveIntervalAfter(w), 0f)
        }
        assertEquals(180f, sim.waveStartTimeSec(10), 0f)
        assertEquals(195f, sim.waveStartTimeSec(11), 0f)
        assertEquals(330f, sim.waveStartTimeSec(20), 0f)
    }

    @Test fun fullSoloFieldStillDeploysEveryWaveAndMilestoneOnTime() {
        for (id in listOf(5, 11, 150)) {
            val sim = battle(id)
            val starts = FloatArray(21) { sim.waveStartTimeSec(it) }
            val milestones = sim.stage.eliteIds + sim.stage.bossIds
            val deadlines = floatArrayOf(90f, 210f, 330f)
            val crowd = List(128) { i ->
                LiveEnemy(10_000 + i, StarportCatalog.enemyMap.getValue("sw_grub"), 0f, 2f, 0f,
                    1_000_000f, 1_000_000f, 0f, 0f, 0, stunTimer = 999f)
            }
            var nextEvent = 0
            var scheduled = sim.waveMinionCount(1, false)
            for (frame in 1..6_900) {
                // Keep wave two crowded through its final portal burst. For later
                // waves, only add the extra actors at wave and milestone deadlines.
                val at = sim.elapsedSec + .05f
                val waveDue = sim.wave < 20 && at >= starts[sim.wave + 1]
                val eventDue = nextEvent < milestones.size && at >= deadlines[nextEvent]
                val deployingSecond = sim.wave == 2 && sim.waveSpawned < sim.waveTotalSpawn
                sim.enemies.clear()
                if (waveDue || eventDue || deployingSecond) sim.enemies.addAll(crowd) else sim.enemies.add(crowd.first())
                val before = sim.wave
                val deployed = sim.totalSpawnedMonsters
                sim.step(.05f)
                assertEquals("Stage $id at $at", if (waveDue) before + 1 else before, sim.wave)
                if (eventDue) {
                    assertEquals(milestones[nextEvent++], sim.enemies.single { it.isElite || it.isBoss }.spec.id)
                }
                if (waveDue) {
                    assertEquals("Stage $id wave ${sim.wave}", starts[sim.wave], sim.elapsedSec, .051f)
                    assertTrue("Stage $id wave ${sim.wave} was blocked", sim.waveSpawned > 0)
                    assertEquals(scheduled, sim.totalSpawnedMonsters - sim.waveSpawned)
                    scheduled += sim.waveMinionCount(sim.wave, false)
                    val hud = sim.snapshot()
                    assertEquals(sim.enemies.size, hud.activeEnemyCount)
                    assertEquals(scheduled - sim.totalSpawnedMonsters, hud.queuedMinions)
                    assertTrue(hud.queuedMinions > 0)
                }
                if (deployingSecond && sim.totalSpawnedMonsters != deployed) {
                    assertEquals(sim.waveTotalSpawn - sim.waveSpawned, sim.snapshot().queuedMinions)
                }
                if (sim.totalSpawnedMonsters == sim.totalRunMonsters) break
            }
            assertEquals(20, sim.wave)
            assertEquals(milestones.size, nextEvent)
            assertEquals(1_000, sim.totalSpawnedMonsters)
            assertEquals(100, sim.waveTotalSpawn)
            assertEquals(sim.waveTotalSpawn, sim.waveSpawned)
            assertEquals(0, sim.snapshot().queuedMinions)
            assertTrue("Stage $id wave 20 should finish deploying by 345s", sim.elapsedSec <= 345f)
        }
    }

    @Test fun soloReinforcementsJoinImmediatelyAboveTheFormerLimits() {
        for (id in listOf(5, 150)) {
            val sim = battle(id)
            repeat(100) { sim.actor("sw_grub") }
            val before = sim.enemies.size
            sim.queueReinforcement(Reinforcement("ae_drone", 0f, 2f))
            sim.queueReinforcement(Reinforcement("sw_grub", .3f, 2f), required = true)
            sim.step(.05f)
            assertEquals(before + 2, sim.enemies.size)
            assertEquals(listOf("ae_drone", "sw_grub"), sim.enemies.filter { it.auxiliary }.map { it.spec.id })
            assertEquals(3, sim.totalSpawnedMonsters)
        }
    }

    @Test fun coopAndSideModeCrowdsStillHoldBackRegularSpawnsUntilThereIsSpace() {
        for (mode in SortieMode.entries) {
            val coop = mode == SortieMode.CAMPAIGN
            val sim = battle(150, coop, mode)
            val cap = if (coop) BattleSimulation.MAX_ACTIVE_COOP else BattleSimulation.MAX_ACTIVE_SOLO
            sim.enemies.clear()
            val guard = sim.actor("sw_grub").apply { stunTimer = 99f }
            repeat(398) {
                sim.enemies.removeAll { it !== guard }
                sim.step(.05f)
            }
            val opening = sim.totalSpawnedMonsters
            assertEquals(sim.waveMinionCount(1, coop), opening)
            repeat(cap - 1) { sim.actor("sw_grub") }
            repeat(8) { sim.step(.05f) }
            assertEquals(mode.name, 2, sim.wave)
            assertEquals(mode.name, cap, sim.enemies.size)
            assertEquals(mode.name, opening, sim.totalSpawnedMonsters)
            assertEquals(mode.name, 0, sim.waveSpawned)
            // One slot may be reserved for an elite or boss in non-endless modes.
            repeat(2) { sim.enemies.removeAt(sim.enemies.lastIndex) }
            sim.step(.05f)
            assertEquals(mode.name, opening + 1, sim.totalSpawnedMonsters)
            assertEquals(mode.name, 1, sim.waveSpawned)
        }
    }

    @Test fun coopAndSideModesKeepTheirGraduallyShorteningIntervals() {
        for (mode in SortieMode.entries) {
            val sim = battle(150, coop = mode == SortieMode.CAMPAIGN, mode = mode)
            val span = if (mode == SortieMode.ENDLESS) 15 else sim.maxWaves - 2
            for (w in 1..span + 1) {
                assertEquals("$mode after wave $w", 20f - 5f * (w - 1) / span, sim.waveIntervalAfter(w), .00001f)
            }
        }
    }

    @Test fun coopAndEliteModeKeepTheOriginalOpeningMinionCurve() {
        val references = listOf(47.52f, 53f, 59f, 65f, 66f)
        for (stage in 1..5) {
            val sim = battle(stage, coop = true)
            for (unit in sim.enemies) {
                assertEquals(BattleSimulation.openingMinionHp(stage, unit.spec, 1), unit.maxHp, 0f)
            }
            for (unit in battle(stage, mode = SortieMode.ELITE).enemies) {
                assertEquals(BattleSimulation.openingMinionHp(stage, unit.spec, 1) * 1.32f, unit.maxHp, 0f)
            }
            val roster = sim.stage
            var weightedHits = 0
            for ((index, id) in roster.minions.withIndex()) {
                for (wave in 1..20) {
                    val spec = StarportCatalog.enemyMap.getValue(id)
                    val hp = BattleSimulation.openingMinionHp(stage, spec, wave)
                    val unit = LiveEnemy(99, spec, 0f, 1.5f, 0f, hp, hp, 0f, 0f, 0)
                    var shots = 0
                    while (unit.hp > 0f && shots < 10) {
                        sim.applyDamage(unit, references[stage - 1] / BattleSimulation.GUN_BASE_FIREPOWER_MUL,
                            ElementType.PHYSICAL, "gun", allowProc = false, isProjectile = true)
                        shots++
                    }
                    assertTrue("stage $stage wave $wave $id: $shots", shots in 4..5)
                    weightedHits += shots * roster.minionWeights[index]
                }
            }
            if (stage == 5) assertEquals(4.2f, weightedHits / 2000f, .0001f)
        }
    }

    @Test fun tutorialAndSurgeStagesReachTwentyThenEarnEightHundredXpInTheFinalWave() {
        for (stage in listOf(1, 2, 11)) {
            val sim = battle(stage)
            val surge = stage == 11
            assertEquals(surge, StageMutator.SWARM_SURGE in sim.stage.mutators)
            val expectedKillsAtTwenty = if (surge) 901 else 900
            var sawPartialXp = false
            for (frame in 1..9_000) {
                when (sim.overlay) {
                    BattleOverlay.DRAFT -> sim.pickDraft(0)
                    BattleOverlay.AIRDROP -> sim.claimAirdrop()
                    BattleOverlay.RESULT -> break
                    else -> {
                        val level = sim.level
                        val cost = sim.xpNeed
                        sim.enemies.forEach { it.hp = 0f }
                        sim.step(.05f)
                        if (sim.level > level) {
                            assertEquals(level + 1, sim.level)
                            val expected = sim.waveMinionCount(level, false) * 8f + if (level >= 10) 6f else 0f
                            assertEquals("Stage $stage level $level", expected, cost, 0f)
                            if (sim.level == 20) {
                                assertEquals(19, sim.wave)
                                assertEquals(expectedKillsAtTwenty, sim.kills)
                                assertEquals(0f, sim.xp, 0f)
                                assertEquals(800f, sim.xpNeed, 0f)
                            }
                        } else if (level == 20 && sim.kills in (expectedKillsAtTwenty + 1) until (expectedKillsAtTwenty + 100)) {
                            assertEquals(20, sim.wave)
                            assertEquals((sim.kills - expectedKillsAtTwenty) * 8f, sim.xp, 0f)
                            if (!sawPartialXp) {
                                val hud = sim.snapshot()
                                assertEquals(20, hud.level)
                                assertEquals(sim.xp, hud.xp, 0f)
                                assertEquals(800f, hud.xpNeed, 0f)
                                sawPartialXp = true
                            }
                        }
                    }
                }
            }
            assertTrue(sim.lastResult?.victory == true)
            assertTrue("Stage $stage skipped partial XP at level 20", sawPartialXp)
            assertEquals(20, sim.level)
            assertEquals(800f, sim.xp, 0f)
            assertEquals(800f, sim.xpNeed, 0f)
            assertEquals(1_000, sim.totalSpawnedMonsters)
            assertEquals(expectedKillsAtTwenty + 100, sim.kills)
            assertEquals(surge, sim.eliteSpawnedThisRun)
            assertFalse(sim.bossSpawnedThisRun)
            assertEquals((sim.stage.minions + sim.stage.eliteIds).toSet(), sim.encounteredEnemyIds)
        }
    }

    @Test fun secondBossWaitsForTheFirstEvenPastItsDeadline() {
        val sim = battle(150)
        while (sim.running && sim.elapsedSec < 332f) {
            sim.enemies.removeAll { !it.isBoss }
            sim.step(.05f)
            assertTrue(sim.enemies.count { it.isBoss } <= 1)
        }
        val first = sim.enemies.single { it.isBoss }
        assertEquals(sim.stage.bossIds.first(), first.spec.id)
        assertFalse(sim.encounteredEnemyIds.contains(sim.stage.bossIds.last()))
        assertEquals(sim.maxWaves, sim.wave)
        sim.enemies.clear()
        assertEquals(4, sim.snapshot().nextWaveCountdown)
        repeat(79) { sim.step(.05f) }
        assertTrue(sim.enemies.none { it.isBoss })
        assertEquals(1, sim.snapshot().nextWaveCountdown)
        sim.step(.05f)
        assertEquals(0, sim.snapshot().nextWaveCountdown)
        val second = sim.enemies.single { it.isBoss }
        assertEquals(sim.stage.bossIds.last(), second.spec.id)
        assertEquals(CampaignHp.forStage(sim.stage.id).boss, first.maxHp, 0f)
        assertEquals(first.maxHp, second.maxHp, 0f)
        assertTrue(sim.running)
        assertEquals(0f, second.grievousTimer, 0f)
    }

    @Test fun siegeIsExclusiveToTheLastFiveSoloCampaignStagesAndResetsBetweenRuns() {
        val sim = battle(146)
        for (id in 145..150) {
            for (mode in SortieMode.entries) for (coop in listOf(false, true)) {
                sim.start(StarportCatalog.stageMap.getValue(id), CombatBonuses(), mapOf("gun" to 1),
                    coop, battleMode = BattleModeConfig(mode = mode))
                if (!coop && id >= 146 && mode == SortieMode.CAMPAIGN) {
                    assertEquals(1800, sim.siegeSecondsLeft)
                } else assertNull(sim.siegeSecondsLeft)
            }
        }
    }

    @Test fun siegeUsesRealDefenseAndOnlyLosingTheWallEndsTheRun() {
        val sim = battle(146)
        sim.start(sim.stage, CombatBonuses(atkFlat = 1, wallMaxHp = 10_000,
            wallDamageReduce = .20f, wallBlocks = 1, wallShieldLv = 10,
            mercLeftId = ""), mapOf("gun" to 1), false)
        sim.enemies.clear()
        sim.cooldowns["gun"] = 99_999f
        sim.activeSkills.clear()
        val sentinel = sim.actor("sw_grub").apply { stunTimer = 10_000f }
        fun tick(n: Int) {
            repeat(n) {
                sim.enemies.removeAll { it !== sentinel }
                sim.step(.05f)
            }
        }
        val shield = sim.shieldHp
        tick(35_999)
        assertEquals(1, sim.siegeSecondsLeft)
        assertEquals(1, sim.wallBlocksLeft)
        sim.pauseBattle()
        tick(100)
        assertEquals(1, sim.siegeSecondsLeft)
        sim.resumeBattle()
        tick(1)
        assertEquals(0, sim.siegeSecondsLeft)
        assertEquals(0, sim.wallBlocksLeft)
        assertEquals(shield, sim.shieldHp, .01f)
        tick(19)
        assertEquals(shield, sim.shieldHp, .01f)
        tick(1)
        assertEquals(shield - 80f, sim.shieldHp, .01f)
        assertEquals(sim.maxHp, sim.hp, .01f)
        assertTrue(sim.running)
        tick(20 * 180)
        assertEquals(0f, sim.hp, .01f)
        assertTrue(sim.lastResult?.victory == false)
    }

    @Test fun regenerationCapIsAppliedBeforeWoundsAndDoesNotAffectEarlyMonsters() {
        for (wounded in listOf(false, true)) {
            val sim = battle(146)
            sim.enemies.clear()
            val target = sim.actor("sw_grub")
            val giant = target.copy(id = 801, maxHp = 2_000_000_000f, hp = 10_000_000f)
            sim.enemies.add(giant)
            target.hp = 50_000f
            if (wounded) sim.enemies.forEach { sim.applyGrievous(it, 2f) }
            repeat(20) { sim.step(.05f) }
            assertEquals(if (wounded) 250f else 500f, target.hp - 50_000f, 1f)
            assertEquals(if (wounded) 500_000f else 1_000_000f, giant.hp - 10_000_000f, 10f)
        }
    }

    @Test fun deepFreezeGemNeedsZeroFieldDamageEvenAgainstImmuneOrEnragedTargets() {
        val sim = battle()
        sim.start(sim.stage, CombatBonuses(deepFreezeChance = 1f), mapOf("gun" to 1), coop = false)
        val e = sim.actor("vd_boss_lord").apply { enraged = true }
        assertFalse(sim.applyIceFreeze(e, 1f))
        assertFalse(e.isDeepFrozen)
        sim.applyDamage(e, 100f, ElementType.ICE, "cryo")
        assertFalse(e.isDeepFrozen)
        sim.applyDamage(e, 100f, ElementType.ICE, "zero_field")
        assertTrue(e.isDeepFrozen)
        e.deepFreezeTimer = 0f
        assertTrue(sim.applyIceFreeze(e, 1f, bonusDeepChance = 1f))
        assertTrue(e.isDeepFrozen)
    }

    @Test fun revivalIsInterruptibleAndNeverAwardsTwice() {
        for (destroy in listOf(true, false)) {
            val sim = battle()
            sim.enemies.clear()
            val wreck = sim.actor("n26")
            wreck.hp = 0f
            sim.step(.05f)
            assertEquals(4f, wreck.revivingSec, .01f)
            assertEquals(0, sim.kills)
            assertEquals(0f, sim.xp, .00001f)
            assertEquals(0f, wreck.healingMultiplier(), 0f)
            if (!destroy) {
                repeat(81) { sim.step(.05f) }
                assertEquals(0f, wreck.revivingSec, .0001f)
                assertTrue(wreck.hp > .30f * wreck.maxHp)
            }
            wreck.hp = 0f
            sim.step(.05f)
            assertTrue(sim.enemies.isEmpty())
            assertEquals(1, sim.kills)
            assertEquals(8f, sim.xp, .00001f)
        }
    }

    @Test fun summoningIsInterruptibleAndReinforcementsAwardNoExperience() {
        val sim = battle()
        sim.enemies.clear()
        val caster = sim.actor("n20")
        caster.abilityCd = 0f
        sim.step(.05f)
        assertTrue(caster.channel > 0f)
        assertTrue(sim.applyControl(caster, ControlType.DEEP_FREEZE, .25f))
        assertEquals(0f, caster.channel, 0f)
        repeat(24) { sim.step(.05f) }
        assertEquals(1, sim.enemies.size)
        caster.abilityCd = 0f
        repeat(25) { sim.step(.05f) }
        assertEquals(2, sim.enemies.count { it.auxiliary && it.spec.id == "ae_drone" })
        sim.enemies.forEach { it.hp = 0f }
        sim.step(.05f)
        assertEquals(8f, sim.xp, .001f)
        assertEquals(1, sim.kills)
        assertTrue("ae_drone" in sim.encounteredEnemyIds)
    }

    @Test fun dualEliteStagesKeepOnlyOneExperienceAward() {
        val sim = battle(16)
        val elites = mutableListOf<String>()
        for (frame in 1..8_000) {
            sim.enemies.removeAll { it.spec.tier == EnemyTier.NORMAL }
            for (unit in sim.enemies) {
                assertTrue(unit.isElite)
                elites.add(unit.spec.id)
                unit.hp = 0f
            }
            when (sim.overlay) {
                BattleOverlay.RESULT -> break
                BattleOverlay.DRAFT -> sim.pickDraft(0)
                BattleOverlay.AIRDROP -> sim.claimAirdrop()
                else -> sim.step(.05f)
            }
        }
        assertEquals(sim.stage.eliteIds, elites)
        assertEquals(1, sim.kills)
        assertTrue(sim.lastResult?.victory == true)
    }
}
