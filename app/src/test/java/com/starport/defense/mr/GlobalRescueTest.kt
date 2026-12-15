package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.DailyForge
import com.starport.defense.mr.domain.catalog.SortieRoute
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.GlobalRescue
import com.starport.defense.mr.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class GlobalRescueTest {
    private fun result(wave: Int, win: Boolean = true) = BattleResultSummary(
        victory = win, stageName = "", isCoop = false, stars = if (win) 1 else 0,
        hpPercent = 50, kills = 100, durationSec = 180, reachedWave = wave,
        maxWaves = wave, dpsBreakdown = emptyList(), rewardGold = 0, rewardDiamonds = 0,
        rewardPotions = 0, rewardGems = 0, serverValidated = false,
    )

    private fun finish(s: PlayerSaveState, wave: Int, win: Boolean = true, practice: Boolean = false) =
        GlobalRescue.finish(s, s.dailyForge.battleId, result(wave, win), practice, Random(17))

    @Test fun eachRescueRequiresItsOwnNormalAndEliteClear() {
        val fresh = StarportCatalog.freshStarterSaveState()
        assertFalse(GlobalRescue.canChallengeElite(fresh, 1))
        assertFalse(GlobalRescue.unlocked(fresh, 1))
        assertFalse(GlobalRescue.unlocked(fresh, 16))
        for (d in 1..15) {
            val id = (d - 1) * 10 + 1
            val normal = fresh.copy(stageStars = mapOf(id to 1, id + 1 to 3), selectedStageId = id)
            assertTrue(GlobalRescue.canChallengeElite(normal, id))
            assertFalse(GlobalRescue.canChallengeElite(normal, id + 1))
            assertFalse(GlobalRescue.unlocked(normal, d))
            val start = DailyForge.beginBattle(normal, SortieMode.ELITE, id)
            assertNull(finish(start, 16, win = false).opened)
            assertNull(finish(start, 16, practice = true).opened)
            assertNull(finish(start, 15).opened)
            val elite = finish(start, 16)
            assertEquals(d, elite.opened)
            assertNull(elite.gear)
            assertEquals(normal.spareGear, elite.save.spareGear)
            assertEquals(setOf(id), elite.save.eliteClearedStages)
            assertEquals(listOf(d), (1..15).filter { GlobalRescue.unlocked(elite.save, it) })
            assertEquals(normal.stageStars, elite.save.stageStars)
            assertEquals(SortieRoute(id, d, false), SortieRoute.select(normal, SortieMode.ELITE, true))
            val lobby = elite.save.copy(selectedStageId = 99)
            assertEquals(SortieRoute(id, d, false), SortieRoute.select(lobby, SortieMode.RESCUE, true, d))
            assertEquals(99, lobby.selectedStageId)
        }
    }

    @Test fun rescuePaysOncePerWonRunAndDoesNotCreditRegularStageRewards() {
        for (d in 1..15) {
            val id = GlobalRescue.checkpoint(d)
            val base = StarportCatalog.freshStarterSaveState().copy(
                stageStars = mapOf(id to 2), eliteClearedStages = setOf(id),
                skillLevels = mapOf("gun" to 31), commanderLevel = 1,
            )
            val start = DailyForge.beginBattle(base, SortieMode.RESCUE, id)
            val receipt = finish(start, 10)
            val next = receipt.save
            assertEquals(d + 1, receipt.gearTier)
            assertEquals(1, next.spareGear.getValue(requireNotNull(receipt.gear)).getValue(d + 1))
            assertEquals(d + 2, next.forgeStones)
            assertEquals(setOf(d), next.rescueCleared)
            assertEquals(2, next.gemBag.size)
            assertEquals(2, next.gemBag.distinctBy { it.uid }.size)
            assertEquals(8 + 6 * d, receipt.fragments.values.sum())
            assertEquals(GlobalRescue.fragmentCount(base, d), receipt.fragments.values.sum())
            assertTrue(receipt.fragments.keys.all { it != "gun" && StarportCatalog.isSkillUnlocked(1, it) })
            assertEquals(base.stageStars, next.stageStars)
            assertEquals(base.claimedFirstClearStages, next.claimedFirstClearStages)
            assertEquals(base.manuals, next.manuals)
            assertEquals(base.gold, next.gold)
            assertEquals(8, next.dailyForge.today.elite)
            assertNull(next.dailyForge.battle)
            assertEquals(next, finish(next, 10).save)
            val repeated = finish(DailyForge.beginBattle(next, SortieMode.RESCUE, id), 10)
            assertEquals(2, repeated.save.spareGear.values.sumOf { it.values.sum() })
            assertEquals(4, repeated.save.gemBag.distinctBy { it.uid }.size)
            assertEquals(next.forgeStones * 2, repeated.save.forgeStones)
        }
    }

    @Test fun noLootForMissingPrerequisitesFailedStaleCoopOrShortRuns() {
        val normal = PlayerSaveState(stageStars = mapOf(1 to 1))
        val start = DailyForge.beginBattle(normal.copy(eliteClearedStages = setOf(1)), SortieMode.RESCUE, 1)
        val losses = listOf(
            finish(DailyForge.beginBattle(normal, SortieMode.RESCUE, 1), 10),
            finish(start, 10, win = false), finish(start, 9), finish(start, 10, practice = true),
            GlobalRescue.finish(start, start.dailyForge.battleId - 1, result(10), false),
            GlobalRescue.finish(start, start.dailyForge.battleId, result(10).copy(isCoop = true), false),
            finish(DailyForge.retreat(start), 10),
        )
        for (receipt in losses) {
            assertNull(receipt.gear)
            assertTrue(receipt.save.spareGear.isEmpty())
            assertTrue(receipt.save.rescueCleared.isEmpty())
            assertTrue(receipt.save.gemBag.isEmpty())
            assertEquals(0, receipt.save.forgeStones)
            assertTrue(receipt.fragments.isEmpty())
        }
    }

    @Test fun onlyFinalRescueAfterStage150AwardsTier17OncePerRun() {
        for (d in 1..15) {
            val id = GlobalRescue.checkpoint(d)
            val base = PlayerSaveState(
                stageStars = mapOf(id to 1, 150 to 1), eliteClearedStages = setOf(id),
            )
            val win = finish(DailyForge.beginBattle(base, SortieMode.RESCUE, id), 10)
            val tier = if (d == 15) 17 else d + 1
            assertEquals(tier, win.gearTier)
            assertEquals(mapOf(requireNotNull(win.gear) to mapOf(tier to 1)), win.save.spareGear)
            assertEquals(win.save, finish(win.save, 10).save)
        }
        val noElite = PlayerSaveState(stageStars = mapOf(141 to 1, 150 to 1))
        assertNull(finish(DailyForge.beginBattle(noElite, SortieMode.RESCUE, 141), 10).gear)
    }

    @Test fun campaignNeverDropsGearOnFirstWinOrReplay() {
        val base = PlayerSaveState(spareGear = mapOf(EquipSlot.BOOTS to mapOf(2 to 3)))
        for (id in 1..150) {
            val s = DailyForge.beginBattle(base, SortieMode.CAMPAIGN, id)
            val win = finish(s, 20)
            assertNull(win.gear)
            assertEquals(0, win.gearTier)
            assertEquals(base.spareGear, win.save.spareGear)
            assertEquals(win.save, finish(win.save, 20).save)
            val cleared = win.save.copy(stageStars = mapOf(id to 1), claimedFirstClearStages = setOf(id))
            val replay = finish(DailyForge.beginBattle(cleared, SortieMode.CAMPAIGN, id), 20)
            assertNull(replay.gear)
            assertEquals(0, replay.gearTier)
            assertEquals(base.spareGear, replay.save.spareGear)
            assertNull(finish(s, 20, win = false).gear)
            assertNull(finish(s, 20, practice = true).gear)
            assertNull(GlobalRescue.finish(s, s.dailyForge.battleId, result(20).copy(isCoop = true), false).gear)
        }
        for (mode in SortieMode.entries.filter { it.supportsPractice }) {
            assertNull(finish(DailyForge.beginBattle(PlayerSaveState(), mode, 1), 20).gear)
        }
    }

    @Test fun independentGemTicketsAndMaxLevelSkills() {
        assertEquals(mapOf(1 to 600, 2 to 300, 3 to 99, 5 to 1), (0..999).groupingBy(GlobalRescue::gemRarity).eachCount())
        val s = PlayerSaveState(
            stageStars = mapOf(1 to 3), eliteClearedStages = setOf(1),
            skillLevels = StarportCatalog.skills.associate { it.id to 31 },
        )
        assertEquals(0, GlobalRescue.fragmentCount(s, 1))
        assertTrue(finish(DailyForge.beginBattle(s, SortieMode.RESCUE, 1), 10).fragments.isEmpty())
    }

    @Test fun rescueStartsTenWavesAndDoesNotInheritMainlinePrizes() {
        val sim = BattleSimulation(23L)
        sim.start(StarportCatalog.stageMap.getValue(21), CombatBonuses(), mapOf("gun" to 1), false,
            battleMode = BattleModeConfig(SortieMode.RESCUE))
        assertEquals(10, sim.maxWaves)
        assertEquals(60f, sim.eliteSpawnTimeSec(), 0f)
        assertEquals(120f, sim.bossSpawnTimeSec(), 0f)
        sim.finish(false)
        val summary = requireNotNull(sim.snapshot().result)
        assertEquals("环球救援 · 难度 3", summary.stageName)
        assertEquals(0, summary.rewardGold + summary.rewardDiamonds + summary.rewardPotions + summary.rewardGems)
    }
}
