package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.CollectionBoxes
import com.starport.defense.mr.domain.engine.RewardRules
import com.starport.defense.mr.domain.engine.RewardRules.ChestRoll
import com.starport.defense.mr.domain.engine.RewardRules.PatrolGoods
import com.starport.defense.mr.domain.model.CosmeticCategory
import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.domain.model.PlayerSaveState
import com.starport.defense.mr.ui.battle.damageShares
import com.starport.defense.mr.ui.battle.formatDamage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RewardRulesTest {
    private val start = 1_700_000_000L
    private val oldSave = PlayerSaveState(patrolStartEpochSec = start)
    private val zero = PatrolGoods(0, 0, 0, 0)
    private val first = PatrolGoods(200, 1, 1, 2)
    private val hour = PatrolGoods(1450, 1, 2, 2)
    private val full = PatrolGoods(17400, 6, 24, 18)

    @Test
    fun patrolClaimsRequireSixMinutesAndPreserveTheFirstMinimum() {
        assertEquals(0, oldSave.patrolClaimedCycleSec)
        for (elapsed in listOf(-20, 0, 359)) {
            val preview = RewardRules.patrol(oldSave, start + elapsed)
            assertFalse(preview.ready)
            assertEquals(zero, preview.goods)
            assertEquals(0, preview.nextCycleSec)
        }
        val preview = RewardRules.patrol(oldSave, start + 360)
        assertTrue(preview.ready)
        assertEquals(first, preview.goods)
        assertEquals(360, preview.nextCycleSec)
        val save = oldSave.copy(patrolStartEpochSec = start + 360, patrolClaimedCycleSec = preview.nextCycleSec)
        assertEquals(zero, RewardRules.patrol(save, start + 719).goods)
        assertEquals(PatrolGoods(90, 0, 0, 0), RewardRules.patrol(save, start + 720).goods)
        for (invalid in listOf(-1, 43200, Int.MAX_VALUE)) {
            assertEquals(first, RewardRules.patrol(oldSave.copy(patrolClaimedCycleSec = invalid), start + 360).goods)
        }
    }

    private fun collect(vararg intervals: Int): PatrolGoods {
        var save = oldSave
        var sum = zero
        for (seconds in intervals) {
            val now = save.patrolStartEpochSec + seconds
            val preview = RewardRules.patrol(save, now)
            assertTrue(preview.ready)
            sum += preview.goods
            save = save.copy(patrolStartEpochSec = now, patrolClaimedCycleSec = preview.nextCycleSec)
        }
        return sum
    }

    @Test
    fun sixMinuteClaimsAndIrregularClaimsHaveNoAdvantage() {
        assertEquals(hour, collect(3600))
        assertEquals(hour, collect(*IntArray(10) { 360 }))
        assertEquals(hour, collect(361, 719, 961, 1559))
        assertEquals(full, collect(*IntArray(120) { 360 }))
        assertEquals(full + full, collect(*IntArray(240) { 360 }))
        assertEquals(full, collect(43200))
        assertEquals(full, collect(86400))
    }

    @Test
    fun cycleWrapAndOfflineCapCarryTheCorrectProgress() {
        // Five minutes before the boundary, claim six minutes and carry the extra minute forward.
        val save = oldSave.copy(patrolClaimedCycleSec = 42900)
        val preview = RewardRules.patrol(save, start + 360)
        assertEquals(60, preview.nextCycleSec)
        assertEquals(full, collect(42900, 360))
        assertEquals(full + first, collect(42900, 360, 360))
        assertEquals(full + hour, collect(42900, 360, 3540))
        assertEquals(full + hour, collect(3600, 86400))
        assertEquals(42900, RewardRules.patrol(save, start + 86400).nextCycleSec)
    }

    @Test
    fun quickPatrolUsesCampaignTierSeparately() {
        assertEquals(PatrolGoods(6200, 3, 7, 6), RewardRules.quickPatrol(1))
        assertEquals(PatrolGoods(18800, 3, 16, 15), RewardRules.quickPatrol(10))
        val advanced = oldSave.copy(stageStars = mapOf(100 to 3), quickPatrolLeft = 0)
        assertEquals(hour, RewardRules.patrol(advanced, start + 3600).goods)
    }

    @Test
    fun everyTrialPaysOneExtraWaterAndActualTierManuals() {
        val expected = setOf(ElementType.FIRE, ElementType.ICE, ElementType.ELECTRIC, ElementType.WIND)
        assertEquals(expected, RewardRules.trialElements.toSet())
        for (element in expected) {
            assertEquals(RewardRules.Trial(13, 1), RewardRules.trial(element, 1))
            assertEquals(RewardRules.Trial(25, 1), RewardRules.trial(element, 10))
            for (tier in 1..15) assertEquals(1, RewardRules.trial(element, tier).potions)
        }
    }

    @Test
    fun campaignAndEndlessKeepExistingBattleRewards() {
        assertEquals(3700, RewardRules.campaignVictoryGold(1))
        assertEquals(92800, RewardRules.campaignVictoryGold(100))
        assertEquals(5, RewardRules.campaignVictoryBlueprints(1))
        assertEquals(10, RewardRules.campaignVictoryBlueprints(10))
        assertEquals(6, RewardRules.victoryManuals(10))
        assertEquals(0, RewardRules.eliteBonusPotions(4))
        assertEquals(1, RewardRules.eliteBonusPotions(5))
        assertEquals(
            listOf(0, 15, 15, 50, 85, 365),
            listOf(2, 3, 4, 5, 10, 50).map(RewardRules::endlessDiamonds),
        )
    }

    @Test
    fun nonGemDrawsRespectTheirCountersAndHigherDropsResetLowerPity() {
        assertTrue(RewardRules.acceptsBrilliantKey("gem"))
        assertTrue(RewardRules.acceptsBrilliantKey("skin"))
        assertFalse(RewardRules.acceptsBrilliantKey("gear"))
        val gem = RewardRules.pullChest(98, 172, brilliant = true) { .99f }
        assertEquals(ChestRoll(4, 99, 173), gem)
        val gear = RewardRules.pullChest(gem.pityLegendary, gem.pityMythic, brilliant = false) { .9f }
        assertEquals(ChestRoll(5, 0, 174), gear)
        assertEquals(ChestRoll(6, 0, 0), RewardRules.pullChest(99, 299, false) { .9f })
        assertEquals(ChestRoll(7, 0, 0), RewardRules.pullChest(12, 233, true) { .001f })
        assertEquals(ChestRoll(6, 0, 0), RewardRules.pullChest(12, 233, false) { .001f })
        assertEquals(ChestRoll(5, 0, 234), RewardRules.pullChest(12, 233, true) { .012f })
        assertEquals(ChestRoll(4, 13, 234), RewardRules.pullChest(12, 233, false) { .012f })
    }

    @Test
    fun shardProgressUsesCurrentStarAndIncludesPriorPulls() {
        val id = "gun_koi"
        for ((stars, required) in listOf(10, 15, 25, 40, 60).withIndex()) {
            val save = oldSave.copy(cosmeticStars = mapOf(id to stars), cosmeticShards = mapOf(id to 3))
            assertTrue(RewardRules.shardProgress(save, id, 15).endsWith("18/$required"))
        }
        val maxed = oldSave.copy(cosmeticStars = mapOf(id to 5))
        assertTrue(RewardRules.shardProgress(maxed, id, 10).contains("已满"))
    }

    @Test
    fun milestoneTargetsIncludeDefaultAndLatePagesWithoutChangingLimits() {
        val targets = RewardRules.milestoneTargets
        assertTrue(targets.size > 6)
        assertFalse(targets.any { it.id in setOf("cmd_dawn", "core_cryo", "wall_titan") })
        assertEquals(setOf(CosmeticCategory.GUN), targets.map { it.category }.toSet())
        assertTrue(targets.all { it.unit == 10 })
        assertEquals(50, targets.count { it.category == CosmeticCategory.GUN })
        val id = targets.last { it.category == CosmeticCategory.GUN }.id
        val save = oldSave.copy(stageStars = mapOf(100 to 3), claimedMilestoneChests = setOf(10, 20))
        val result = StarportCatalog.claimAllMilestoneChests(save, id)
        assertEquals(8, result.milestoneCount)
        assertEquals(80, result.updatedSave.cosmeticShards[id])
        assertEquals(0, StarportCatalog.claimAllMilestoneChests(result.updatedSave, id).milestoneCount)
    }

    @Test
    fun milestoneTicketsAreSeparateFromActivityAndCanBeMixedWithShardClaims() {
        val save = StarportCatalog.freshStarterSaveState(start).copy(stageStars = mapOf(30 to 3),
            treasureTickets = 17, treasurePity = 199, redCrystals = 4)
        val id = RewardRules.TICKET_ID
        val single = StarportCatalog.claimMilestoneChests(save, id, 20)
        assertEquals(50, single.treasureTicketGain)
        assertEquals(67, single.updatedSave.treasureTickets)
        assertEquals(0, single.shardsGained)
        assertEquals(setOf(20), single.updatedSave.claimedMilestoneChests)
        assertEquals(single.updatedSave, StarportCatalog.claimMilestoneChests(single.updatedSave, id, 20).updatedSave)
        val gun = StarportCatalog.claimMilestoneChests(single.updatedSave, "gun_koi", 10)
        assertEquals(10, gun.shardsGained)
        assertEquals(0, gun.treasureTicketGain)
        val next = StarportCatalog.claimAllMilestoneChests(gun.updatedSave, id).updatedSave
        assertEquals(117, next.treasureTickets)
        assertEquals(199, next.treasurePity)
        assertEquals(4, next.redCrystals)
        assertEquals(save.dailyForge, next.dailyForge)
        assertEquals(save.cosmeticCopies, next.cosmeticCopies)
        assertEquals(save.cosmeticStars, next.cosmeticStars)
        assertEquals(setOf(10,20,30), next.claimedMilestoneChests)
        assertEquals(mapOf("gun_koi" to 10), next.cosmeticShards)
    }

    @Test fun milestonesRejectEveryOldItemAndBoxIdAndPreserveClaimsOnOverflow() {
        val save = StarportCatalog.freshStarterSaveState(start).copy(stageStars = mapOf(150 to 3))
        for (box in CollectionBoxes.boxes) {
            for (id in listOf(box.id) + box.items.map { it.id }) {
                assertEquals(id, save, StarportCatalog.claimAllMilestoneChests(save, id).updatedSave)
            }
        }
        for (wall in StarportCatalog.activeCosmetics.filter { it.category == CosmeticCategory.WALL }) {
            assertEquals(wall.id, 0, RewardRules.milestoneBoxLimit(save, wall.id))
            assertEquals(wall.id, save, StarportCatalog.claimAllMilestoneChests(save, wall.id).updatedSave)
        }
        val id = RewardRules.TICKET_ID
        assertEquals(750, StarportCatalog.claimAllMilestoneChests(save, id).treasureTicketGain)
        val almost = save.copy(treasureTickets = Int.MAX_VALUE - 50)
        val limited = StarportCatalog.claimAllMilestoneChests(almost, id)
        assertEquals(1, limited.milestoneCount)
        assertEquals(Int.MAX_VALUE, limited.updatedSave.treasureTickets)
        assertEquals(14, StarportCatalog.claimableMilestoneStages(limited.updatedSave).size)
        assertEquals(0, StarportCatalog.claimAllMilestoneChests(limited.updatedSave, id).claimedCount)
        assertEquals(Int.MAX_VALUE, StarportCatalog.claimMilestoneChests(almost, id, 10).updatedSave.treasureTickets)
    }

    @Test fun fullCollectionStillReceivesMilestoneResourcesExactlyOnce() {
        val fresh = StarportCatalog.freshStarterSaveState(start).copy(stageStars = mapOf(20 to 3))
        val id = RewardRules.TICKET_ID
        val full = fresh.copy(cosmeticStars = StarportCatalog.activeCosmetics.associate { it.id to 5 })
        val claim = StarportCatalog.claimAllMilestoneChests(full, id)
        assertEquals(2, claim.milestoneCount)
        assertEquals(360, claim.diamondGain)
        assertEquals(2, claim.brilliantKeysGain)
        assertEquals(4, claim.potionsGain)
        assertEquals(100, claim.treasureTicketGain)
        assertEquals(full.cosmeticShards, claim.updatedSave.cosmeticShards)
        assertEquals(0, StarportCatalog.claimAllMilestoneChests(claim.updatedSave, id).claimedCount)
    }

    @Test
    fun milestoneTargetMustBeExplicitEligibleAndBelowMaxStock() {
        val save = StarportCatalog.freshStarterSaveState(start).copy(
            stageStars = mapOf(20 to 3), claimedMilestoneChests = setOf(10),
            cosmeticStars = mapOf("gun_nova" to 5, "gun_koi" to 4),
            cosmeticShards = mapOf("gun_koi" to 60, "core_cryo" to 150),
        )
        for (id in listOf("", "gone", "cmd_dawn", "wall_titan", "merc_iron", "gun_nova", "gun_koi", "core_cryo")) {
            assertEquals(id, 0, RewardRules.milestoneBoxLimit(save, id))
            assertEquals(id, save, StarportCatalog.claimAllMilestoneChests(save, id).updatedSave)
            assertEquals(id, save, StarportCatalog.claimMilestoneChests(save, id, 20).updatedSave)
        }
        for (stage in listOf(10, 19, 30)) {
            assertEquals(save, StarportCatalog.claimMilestoneChests(save, "gun_cat", stage).updatedSave)
        }
    }

    @Test
    fun singleAndBatchMilestonesKeepSurplusBoxesAndPriorStock() {
        val save = StarportCatalog.freshStarterSaveState(start).copy(
            stageStars = mapOf(50 to 2), claimedMilestoneChests = setOf(20),
            cosmeticStars = mapOf("gun_koi" to 4), cosmeticShards = mapOf("gun_koi" to 46, "gun_cat" to 9),
        )
        assertEquals(2, RewardRules.milestoneBoxLimit(save, "gun_koi"))
        val single = StarportCatalog.claimMilestoneChests(save, "gun_koi", 40)
        assertEquals(setOf(20, 40), single.updatedSave.claimedMilestoneChests)
        assertEquals(56, single.updatedSave.cosmeticShards["gun_koi"])
        assertEquals(single.updatedSave, StarportCatalog.claimMilestoneChests(single.updatedSave, "gun_koi", 40).updatedSave)
        val batch = StarportCatalog.claimAllMilestoneChests(single.updatedSave, "gun_koi")
        assertEquals(1, batch.milestoneCount)
        assertEquals(66, batch.updatedSave.cosmeticShards["gun_koi"])
        assertEquals(9, batch.updatedSave.cosmeticShards["gun_cat"])
        assertEquals(listOf(30, 50), StarportCatalog.claimableMilestoneStages(batch.updatedSave))
        assertEquals(batch.updatedSave, StarportCatalog.claimAllMilestoneChests(batch.updatedSave, "gun_koi").updatedSave)
        val rest = StarportCatalog.claimAllMilestoneChests(batch.updatedSave, "gun_cat")
        assertEquals(29, rest.updatedSave.cosmeticShards["gun_cat"])
        assertEquals(66, rest.updatedSave.cosmeticShards["gun_koi"])
        assertEquals(save.diamonds + 4 * 180, rest.updatedSave.diamonds)
        assertEquals(save.potions + 8, rest.updatedSave.potions)
        assertEquals(save.brilliantKeys + 4, rest.updatedSave.brilliantKeys)
    }

    @Test
    fun damageSharesUseEverySourceBeforeSelectingFourRows() {
        val shares = damageShares(listOf("a" to 40f, "b" to 30f, "c" to 15f, "d" to 10f, "e" to 5f))
        assertEquals(4, shares.leaders.size)
        assertEquals(0.40f, shares.leaders.first().fraction, 0.0001f)
        assertEquals(0.05f, shares.remaining, 0.0001f)
        assertEquals(0.5f, damageShares(listOf("a" to .1f, "b" to .1f)).leaders.first().fraction, 0.0001f)
        assertTrue(damageShares(listOf("a" to 0f)).leaders.isEmpty())
        assertEquals("50.0亿", formatDamage(5e9f))
    }
}
