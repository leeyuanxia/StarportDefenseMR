package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.SkillFragmentDrops
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.RewardRules
import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.domain.model.PlayerSaveState
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillFragmentDropsTest {
    private val late = PlayerSaveState(commanderLevel = 100, stageStars = mapOf(99 to 3))

    @Test
    fun deferredChapterClaimsUseEachChaptersOwnTierInPreviewSingleAndBatch() {
        val save = late.copy(stageStars = (1..150).associateWith { 3 })
        var total = 0
        for (chapter in 1..30) {
            val tier = (chapter - 1) / 2 + 1
            for (chest in StarportCatalog.chapterStarChests) {
                val expected = chest.manuals * (4 + 3 * tier)
                total += expected
                assertEquals(expected, SkillFragmentDrops.chapterCount(save, chapter, chest))
                val drop = SkillFragmentDrops.rollChapter(save, chapter, chest, Random(chapter))
                assertEquals(expected, drop.values.sum())
            }
        }
        val claimed = StarportCatalog.claimAllChapterChests(save, Random(43))
        assertEquals(90, claimed.chapterChestCount)
        assertEquals(26_040, total)
        assertEquals(total, claimed.skillFragmentsGained.values.sum())
        val bronze = StarportCatalog.chapterStarChests.first()
        assertEquals(42, SkillFragmentDrops.chapterCount(PlayerSaveState(), 30, bronze))
        assertEquals(42, SkillFragmentDrops.chapterCount(save, 1, bronze))
    }

    @Test
    fun deferredChapterBatchAndGlobalClaimsHonorEarlierChestStock() {
        val save = late.copy(
            stageStars = (1..5).associateWith { 3 } + (150 to 3),
            skillLevels = StarportCatalog.skills.associate { it.id to if (it.id == "gun") 30 else 31 },
            skillFragments = mapOf("gun" to 947),
        )
        val first = StarportCatalog.chapterStarChests.first()
        val drop = SkillFragmentDrops.rollChapter(save, 1, first)
        assertEquals(mapOf("gun" to 42), drop)
        val updated = save.copy(skillFragments = SkillFragmentDrops.add(save.skillFragments, drop))
        assertEquals(11, SkillFragmentDrops.chapterCount(updated, 1, StarportCatalog.chapterStarChests[1]))
        val batch = StarportCatalog.claimAllChapterChests(save)
        val global = StarportCatalog.claimAllAvailableRewards(save)
        for (receipt in listOf(batch, global)) {
            assertEquals(3, receipt.chapterChestCount)
            assertEquals(mapOf("gun" to 53), receipt.skillFragmentsGained)
            assertEquals(1000, receipt.updatedSave.skillFragments.getValue("gun"))
            assertEquals(31, receipt.manualsGain)
            assertEquals(0, SkillFragmentDrops.count(receipt.updatedSave, 1))
        }
    }

    @Test
    fun missingStockLimitsRollsAndRedistributesExcessAcrossAdditionalTargets() {
        val skills = StarportCatalog.skills
        val save = late.copy(
            skillLevels = skills.associate { it.id to 30 },
            skillFragments = skills.associate { it.id to if (it.id == "gun") 1200 else 999 },
        )
        // One manual normally picks two skills, but both fill with only one fragment each.
        val expected = skills.filter { it.id != "gun" }.associate { it.id to 1 }
        assertEquals(expected.size, SkillFragmentDrops.count(save, 1))
        val drops = SkillFragmentDrops.roll(save, 1, rng = Random(82))
        assertEquals(expected, drops)
        val filled = save.copy(skillFragments = SkillFragmentDrops.add(save.skillFragments, drops))
        assertEquals(1200, filled.skillFragments.getValue("gun"))
        assertTrue(SkillFragmentDrops.roll(filled, 25).isEmpty())
    }

    @Test
    fun trialsPrioritizeOnlyTheElementThatStillNeedsFragments() {
        val ice = StarportCatalog.skills.first { it.element == ElementType.ICE }.id
        val save = late.copy(
            skillLevels = StarportCatalog.skills.associate { it.id to 30 },
            skillFragments = StarportCatalog.skills.filter { it.element == ElementType.ICE }
                .associate { it.id to if (it.id == ice) 999 else 1000 },
        )
        repeat(20) { seed ->
            val drops = SkillFragmentDrops.roll(save, 1, ElementType.ICE, Random(seed))
            assertEquals(1, drops.getValue(ice))
            assertEquals(2, drops.size)
            assertEquals(34, drops.values.sum())
        }
    }

    @Test
    fun onlyUnlockedSkillsCanDropAtEachCommanderLevelIncludingGun() {
        for (lv in 1..15) {
            val save = PlayerSaveState(commanderLevel = lv)
            val unlocked = StarportCatalog.skills.filter { it.unlockLevel <= lv }.map { it.id }.toSet()
            val drops = SkillFragmentDrops.roll(save, 25, rng = Random(lv))
            assertEquals(unlocked, drops.keys)
            assertTrue("gun" in drops)
            assertEquals(RewardRules.skillFragmentCount(save, 25), drops.values.sum())
        }
    }

    @Test
    fun previewsAndActualYieldsAgreeAcrossTiersAndRewardSizes() {
        for (tier in 1..15) {
            val save = late.copy(stageStars = mapOf((tier * 10 - 1) to 3))
            val sources = listOf(
                1, RewardRules.victoryManuals(tier),
                RewardRules.quickPatrol(tier).manuals, RewardRules.trial(ElementType.ICE, tier).manuals,
            )
            for (manuals in sources) {
                val drops = SkillFragmentDrops.roll(save, manuals, rng = Random(tier))
                assertEquals(minOf(StarportCatalog.skills.size, 2 + manuals / 2), drops.size)
                assertTrue(drops.values.all { it > 0 })
                assertEquals(RewardRules.skillFragmentCount(save, manuals), drops.values.sum())
            }
        }
        assertEquals(21, RewardRules.skillFragmentCount(PlayerSaveState(), RewardRules.victoryManuals(1)))
        val end = late.copy(stageStars = mapOf(150 to 3))
        assertEquals(392, RewardRules.skillFragmentCount(end, RewardRules.victoryManuals(15)))
        assertEquals(204, RewardRules.skillFragmentCount(late, RewardRules.victoryManuals(10)))
        assertEquals(850, RewardRules.skillFragmentCount(late, RewardRules.trial(ElementType.ICE, 10).manuals))
    }

    @Test
    fun reducedTierPreviewsMatchTrainingAndEarlierStageDrops() {
        val endgame = late.copy(stageStars = mapOf(150 to 3))
        for (tier in listOf(1, 9, 10, 11, 15)) {
            val manuals = RewardRules.victoryManuals(tier)
            val preview = RewardRules.skillFragmentCount(endgame, manuals, tier)
            assertEquals(manuals * (4 + 3 * tier), preview)
            val drops = SkillFragmentDrops.roll(endgame, manuals, rng = Random(10), dropTier = tier)
            assertEquals(preview, drops.values.sum())
        }
    }

    @Test
    fun cappedSkillsAreSkippedAndOneRemainingSkillReceivesTheEntireDrop() {
        val maxed = late.copy(skillLevels = StarportCatalog.skills.associate { it.id to 31 })
        assertEquals(0, RewardRules.skillFragmentCount(maxed, 25))
        assertTrue(SkillFragmentDrops.roll(maxed, 25).isEmpty())
        for (id in StarportCatalog.skillMap.keys) {
            val save = maxed.copy(skillLevels = maxed.skillLevels + (id to 30))
            assertEquals(mapOf(id to 204), SkillFragmentDrops.roll(save, 6))
        }
    }

    @Test
    fun trialsIncludeTheElementOnlyWhenUnlocked() {
        for (element in RewardRules.trialElements) {
            for (seed in 1..10) {
                val drops = SkillFragmentDrops.roll(late, 13, element, Random(seed))
                assertTrue(drops.keys.any { StarportCatalog.skillMap.getValue(it).element == element })
            }
        }
        val rookie = PlayerSaveState()
        val drops = SkillFragmentDrops.roll(rookie, 13, ElementType.WIND, Random(1))
        assertTrue(drops.keys.none { StarportCatalog.skillMap.getValue(it).element == ElementType.WIND })
        assertEquals(91, drops.values.sum())
    }

    @Test
    fun patrolDoesNotMultiplyDropsByClaimFrequencyOrByStoredManuals() {
        val save = late.copy(patrolStartEpochSec = 0, manuals = 500)
        var cursor = save
        var earned = 0
        repeat(10) {
            val now = cursor.patrolStartEpochSec + 360
            val patrol = RewardRules.patrol(cursor, now)
            val drops = SkillFragmentDrops.roll(cursor, patrol.goods.manuals, rng = Random(it))
            if (patrol.goods.manuals == 0) assertTrue(drops.isEmpty())
            earned += drops.values.sum()
            cursor = cursor.copy(patrolStartEpochSec = now, patrolClaimedCycleSec = patrol.nextCycleSec)
        }
        assertEquals(68, earned)
        assertEquals(RewardRules.skillFragmentCount(save, RewardRules.patrol(save, 3600).goods.manuals), earned)
    }

    @Test
    fun chapterAndGlobalClaimsCreditNewDropsJustOnceAndPreserveExistingStock() {
        val save = late.copy(
            stageStars = (1..5).associateWith { 3 },
            skillFragments = mapOf("gun" to 27, "thermo" to 5),
        )
        val chapter = StarportCatalog.claimAllChapterChests(save, Random(98))
        val all = StarportCatalog.claimAllAvailableRewards(save, Random(98))
        assertEquals(3, chapter.chapterChestCount)
        assertEquals(31, chapter.manualsGain)
        assertEquals(31 * 7, chapter.skillFragmentsGained.values.sum())
        assertEquals(chapter.skillFragmentsGained, all.skillFragmentsGained)
        for (result in listOf(chapter, all)) {
            val updated = result.updatedSave
            for ((id, quantity) in result.skillFragmentsGained) {
                assertEquals((save.skillFragments[id] ?: 0) + quantity, updated.skillFragments[id])
            }
            val again = StarportCatalog.claimAllAvailableRewards(updated, Random(1))
            assertTrue(again.skillFragmentsGained.isEmpty())
            assertEquals(updated.skillFragments, again.updatedSave.skillFragments)
        }
    }
}
