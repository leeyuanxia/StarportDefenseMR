package com.starport.defense.mr

import com.starport.defense.mr.data.PlayerSaveCodec
import com.starport.defense.mr.domain.catalog.DailyForge
import com.starport.defense.mr.domain.catalog.FreePacks
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class DailyForgeTest {
    private val four = LocalDate.of(2026, 12, 12).atTime(4, 0).atZone(ZoneId.systemDefault()).toEpochSecond()
    private val base = PlayerSaveState(
        gold = 0, commanderLevel = 100, stageStars = mapOf(90 to 3), quickPatrolLeft = 0,
        skillLevels = StarportCatalog.skills.associate { it.id to 30 },
    )
    private fun result(wave: Int, kills: Int = 0, victory: Boolean = false) = BattleResultSummary(
        victory, "战役", false, 0, 0, kills, 100, wave, 20, emptyList(), 0, 0, 0, 0, false,
    )
    private fun runBattle(
        save: PlayerSaveState, mode: SortieMode, wave: Int,
        now: Long = four, id: Int = 91, kills: Int = 0,
    ): PlayerSaveState {
        val active = DailyForge.beginBattle(save, mode, id, now)
        return DailyForge.finishBattle(active, active.dailyForge.battleId, result(wave, kills), now)
    }
    private fun earn(save: PlayerSaveState, now: Long = four): PlayerSaveState {
        val elite = runBattle(DailyForge.patrol(save, now), SortieMode.ELITE, 8, now)
        return runBattle(elite, SortieMode.TRIAL, 6, now)
    }
    private fun reload(save: PlayerSaveState): PlayerSaveState =
        PlayerSaveCodec.fromJson(JSONObject(PlayerSaveCodec.toJson(save).toString()))

    @Test fun dailyTotalsAndIncrementalClaimsAgree() {
        val early = DailyForge.patrol(base, four)
        assertEquals(10, early.dailyForge.activity)
        assertEquals(early, DailyForge.patrol(early, four))
        val half = runBattle(early, SortieMode.ELITE, 8)
        assertEquals(60, half.dailyForge.activity)
        assertEquals(2, DailyForge.readyCount(half))
        val partial = DailyForge.claim(half, 30, four).first
        assertEquals(10, partial.treasureTickets)
        assertEquals(40, partial.potions)
        assertEquals(12500, partial.gold)
        assertEquals(136, partial.skillFragments.values.sum())
        assertEquals(1, partial.dailyForge.forgeBalance)
        assertEquals(partial, DailyForge.claim(partial, 30, four).first)
        val full = runBattle(partial, SortieMode.TRIAL, 6)
        assertEquals(100, full.dailyForge.activity)
        val got = DailyForge.claim(full, now = four).first
        assertEquals(DailyForge.claim(earn(base), now = four).first, got)
        assertEquals(50000, got.gold)
        assertEquals(18, got.blueprints)
        assertEquals(12, got.wallMaterials)
        assertEquals(18, got.manuals)
        assertEquals(612, got.skillFragments.values.sum())
        assertEquals(4, got.dailyForge.forgeBalance)
        assertEquals(60, got.treasureTickets)
        assertEquals(160, got.potions)
        assertEquals(100, got.dailyForge.todayClaimed)
        assertEquals(0, DailyForge.readyCount(got))
        assertEquals(got, DailyForge.claim(got, now = four).first)
    }

    @Test fun waterMatchesThePreviewAcrossReloadsAndLateClaims() {
        for (t in listOf(1, 9, 10, 15)) {
            assertEquals(listOf(0, 40, 80, 160), listOf(0, 30, 60, 100).map { DailyForge.reward(t, it).guaranteedPotions })
        }
        val day = reload(earn(base))
        assertEquals(listOf(40, 40, 80), day.dailyForge.pending.map { it.guaranteedPotions })
        val first = DailyForge.claim(day, 30, four)
        assertTrue(first.second.contains("洗练水+40"))
        val partial = DailyForge.claim(reload(first.first), 60, four).first
        assertEquals(30, partial.treasureTickets)
        assertEquals(80, partial.potions)
        assertEquals(partial, DailyForge.claim(partial, 60, four).first)
        val tomorrow = four + 86400
        val both = reload(earn(reload(partial), tomorrow))
        val combined = DailyForge.claim(both, now = tomorrow).first
        assertEquals(120, combined.treasureTickets)
        assertEquals(320, combined.potions)
        assertEquals(8, combined.dailyForge.lifetimeForgePoints)
        assertTrue(combined.dailyForge.pending.isEmpty())
        assertEquals(combined, DailyForge.claim(reload(combined), now = tomorrow).first)
    }

    @Test fun fixedWaterIsAvailableBeforeGearUnlockAndStacksWithDailyPack() {
        val early = base.copy(stageStars = emptyMap(), equipSlots = emptyMap())
        assertFalse(DailyForge.unlocked(early))
        val first = runBattle(DailyForge.patrol(early, four), SortieMode.ELITE, 8, id = 1)
        val earned = runBattle(first, SortieMode.TRIAL, 6, id = 1)
        val daily = DailyForge.claim(reload(earned), now = four).first
        assertEquals(0, daily.dailyForge.forgeBalance)
        assertEquals(160, daily.potions)
        val pack = FreePacks.claim(daily, FreePack.DAILY, four)
        assertEquals(40, pack.potions)
        assertEquals(200, pack.save.potions)
        assertEquals(10 * StarportCatalog.refineStoneCost(7), pack.save.potions)
        assertEquals(pack.save, FreePacks.claim(pack.save, FreePack.DAILY, four).save)
    }

    @Test fun upgradingAfterAnOldDailyPackAndPartialClaimDoesNotReopenPaidRewards() {
        val first = DailyForge.claim(earn(base), 30, four).first
        // The old daily pack and first activity chest had each paid four bottles.
        val old = reload(FreePacks.claim(first, FreePack.DAILY, four).save.copy(potions = 8))
        assertEquals(old, FreePacks.claim(old, FreePack.DAILY, four).save)
        assertEquals(old, DailyForge.claim(old, 30, four).first)
        val remaining = DailyForge.claim(old, now = four).first
        assertEquals(8 + 40 + 80, remaining.potions)
        assertEquals(remaining, DailyForge.claim(reload(remaining), now = four).first)
    }

    @Test fun tiersScaleBeforeSubtractionAndClosedBalanceIsNotRetroactive() {
        val t9 = base.copy(stageStars = mapOf(89 to 1))
        val el = runBattle(DailyForge.patrol(t9, four), SortieMode.ELITE, 8, id = 81)
        val enriched = runBattle(el, SortieMode.TRIAL, 6, id = 81)
        val got = DailyForge.claim(enriched.copy(stageStars = base.stageStars), now = four).first
        assertEquals(40500, got.gold)
        assertEquals(17, got.blueprints)
        assertEquals(11, got.wallMaterials)
        assertEquals(16, got.manuals)
        assertEquals(496, got.skillFragments.values.sum())
        assertEquals(4, got.dailyForge.lifetimeForgePoints)
        assertEquals(0, got.dailyForge.forgeBalance)
        assertFalse(DailyForge.unlocked(t9))
        val equipped = t9.copy(equipSlots = mapOf(EquipSlot.ARMOR to EquipSlotState(EquipSlot.ARMOR, 90, 7)))
        assertTrue(DailyForge.unlocked(equipped))
        assertEquals(2, DailyForge.claim(runBattle(DailyForge.patrol(equipped, four), SortieMode.ELITE, 8, id = 81),
            now = four).first.dailyForge.forgeBalance)
        for (t in 1..10) {
            val offer = DailyForge.reward(t, 100)
            assertEquals(500 * t * t, offer.gold)
            assertEquals((18 * t + 9) / 10, offer.blueprints)
            assertEquals(offer.manuals * (4 + 3 * t), offer.fragments)
        }
    }

    @Test fun crossDayBattleIsCreditedToStartDayOnceEvenAfterReload() {
        val pre = DailyForge.patrol(base, four - 1)
        val active = DailyForge.beginBattle(pre, SortieMode.ELITE, 91, four - 1)
        val id = active.dailyForge.battleId
        val next = DailyForge.refresh(reload(active), four)
        assertEquals(0, next.dailyForge.activity)
        assertEquals(1, next.quickPatrolLeft)
        val after = DailyForge.finishBattle(next, id, result(8), four)
        assertEquals(0, after.dailyForge.activity)
        assertEquals(2, after.dailyForge.pending.size)
        assertTrue(after.dailyForge.pending.all { it.dayKey == pre.dailyForge.dayKey })
        assertEquals(after, DailyForge.finishBattle(after, id, result(8), four))
        val claimed = DailyForge.claim(reload(after), now = four).first
        assertEquals(0, claimed.dailyForge.todayClaimed)
        assertEquals(25000, claimed.gold)
        assertEquals(claimed, DailyForge.refresh(claimed, four - 3 * 86400))
        val skipped = DailyForge.refresh(claimed, four + 4 * 86400)
        assertEquals(2, skipped.quickPatrolLeft)
        assertEquals(0, DailyForge.readyCount(skipped))
        assertEquals(skipped, DailyForge.refresh(skipped, four))
    }

    @Test fun noRepeatedCreditForRetreatStaleBattleOrLowTier() {
        val first = DailyForge.beginBattle(base, SortieMode.ELITE, 91, four)
        val retreated = DailyForge.retreat(first)
        assertEquals(retreated, DailyForge.finishBattle(retreated, first.dailyForge.battleId, result(8), four))
        val second = DailyForge.beginBattle(first, SortieMode.TRIAL, 91, four)
        assertEquals(second, DailyForge.finishBattle(second, first.dailyForge.battleId, result(8), four))
        val low = runBattle(base, SortieMode.ENDLESS, 20, id = 80, kills = 500)
        assertEquals(0, low.dailyForge.activity)
        val practice = runBattle(low, SortieMode.FOG_MAZE, 5, id = 81)
        assertEquals(40, practice.dailyForge.activity)
        val repeat = runBattle(practice, SortieMode.FOG_MAZE, 5, id = 81)
        assertEquals(40, repeat.dailyForge.activity)
        val more = runBattle(repeat, SortieMode.ENDLESS, 10)
        assertEquals(100, more.dailyForge.activity)
        val campaign = runBattle(DailyForge.patrol(base, four), SortieMode.CAMPAIGN, 5)
        assertEquals(30, campaign.dailyForge.activity)
        assertEquals(40, runBattle(campaign, SortieMode.CAMPAIGN, 2, kills = 150).dailyForge.activity)
    }

    @Test fun partialWaveFallbackCountsOnlyMissingObjectives() {
        var s = DailyForge.patrol(base, four)
        repeat(8) { s = runBattle(s, SortieMode.TRIAL, 3) }
        assertEquals(16, s.dailyForge.completeWaves)
        assertEquals(2, s.dailyForge.makeupCount)
        assertEquals(100, s.dailyForge.activity)
        assertEquals(2, DailyForge.tasks(s).count { it.title.startsWith("累计补足") && it.target in listOf(6, 8) })
        s = runBattle(s, SortieMode.ELITE, 8)
        assertEquals(1, s.dailyForge.makeupCount)
        assertEquals(1, DailyForge.tasks(s).count { it.title.startsWith("累计补足") && it.target in listOf(6, 8) })
        s = runBattle(s, SortieMode.TRIAL, 6)
        assertEquals(0, s.dailyForge.makeupCount)
        assertEquals(3, DailyForge.readyCount(s))
        assertEquals(100, s.dailyForge.activity)
    }

    @Test fun targetedFragmentsStopAtInventoryAndKeepOverflowWithoutSecondPayout() {
        val s = base.copy(skillFragments = mapOf("gun" to 998))
        val aimed = DailyForge.toggleTarget(s, "gun").first
        val claim = DailyForge.claim(earn(aimed), now = four).first
        assertEquals(1000, claim.skillFragments["gun"])
        assertEquals(60, claim.treasureTickets)
        assertEquals(610, claim.dailyForge.pending.sumOf { it.fragments })
        assertTrue(claim.dailyForge.pending.all { it.points == 0 })
        assertEquals(claim, DailyForge.claim(claim, now = four).first)
        val capped = DailyForge.claim(DailyForge.toggleTarget(reload(claim), "cryo").first, now = four).first
        assertEquals(500, capped.skillFragments["cryo"])
        assertEquals(60, capped.treasureTickets)
        assertEquals(110, capped.dailyForge.pending.sumOf { it.fragments })
        assertEquals(capped, DailyForge.claim(capped, now = four).first)
        val selected = DailyForge.toggleTarget(reload(capped), "thermo").first
        val paid = DailyForge.claim(selected, now = four).first
        assertEquals(500, paid.skillFragments["cryo"])
        assertEquals(60, paid.treasureTickets)
        assertEquals(110, paid.skillFragments["thermo"])
        assertEquals(0, DailyForge.readyCount(paid))
        assertEquals(50000, paid.gold)
        assertEquals(4, paid.dailyForge.forgeBalance)
        assertEquals(18, paid.manuals)
        assertEquals(160, claim.potions)
        assertEquals(claim.potions, capped.potions)
        assertEquals(claim.potions, paid.potions)
        val multi = DailyForge.toggleTarget(aimed, "cryo").first
        val direct = DailyForge.claim(earn(DailyForge.toggleTarget(multi, "thermo").first), now = four).first
        assertEquals(1000, direct.skillFragments["gun"])
        assertEquals(500, direct.skillFragments["cryo"])
        assertEquals(110, direct.skillFragments["thermo"])
        assertEquals(0, DailyForge.readyCount(direct))
    }

    @Test fun directedLimitTracksEarnedDayAcrossClaimsReloadAndReselection() {
        val start = DailyForge.toggleTarget(base, "gun").first
        val partial = DailyForge.claim(earn(start), 60, four).first
        assertEquals(340, partial.skillFragments["gun"])
        val first = DailyForge.claim(reload(partial), now = four).first
        assertEquals(500, first.skillFragments["gun"])
        assertEquals(112, first.dailyForge.pending.single().fragments)
        val originalDay = first.dailyForge.dayKey
        val tomorrow = four + 86400
        val next = DailyForge.refresh(reload(first), tomorrow)
        assertEquals(500, next.dailyForge.directedByDay.getValue(originalDay)["gun"])
        assertEquals(next, DailyForge.claim(next, now = tomorrow).first)
        val selected = DailyForge.toggleTarget(next, "cryo").first
        val second = DailyForge.claim(earn(selected, tomorrow), now = tomorrow).first
        assertEquals(1000, second.skillFragments["gun"])
        assertEquals(224, second.skillFragments["cryo"])
        assertEquals(100000, second.gold)
        assertEquals(8, second.dailyForge.lifetimeForgePoints)
        assertEquals(2, second.dailyForge.planDays)
        assertTrue(second.dailyForge.pending.isEmpty())
        assertEquals(setOf(second.dailyForge.dayKey), second.dailyForge.directedByDay.keys)
    }

    @Test fun noRemainingAlternativeConvertsOnlyTheRemainderAndPaysFifthDayOnce() {
        val lone = base.copy(
            skillLevels = base.skillLevels.mapValues { if (it.key == "gun") 30 else 31 },
            dailyForge = base.dailyForge.copy(planDays = 4),
        )
        val got = DailyForge.claim(earn(lone), now = four).first
        assertEquals(mapOf("gun" to 500), got.skillFragments)
        assertEquals(161, got.potions)
        assertEquals(218, got.blueprints)
        assertEquals(0, got.dailyForge.planDays)
        assertEquals(4, got.dailyForge.forgeBalance)
        assertTrue(got.dailyForge.pending.isEmpty())
        assertEquals(got.dailyForge, reload(got).dailyForge)
        assertEquals(got, DailyForge.claim(got, now = four).first)
    }

    @Test fun tier15SpreadsFullDailyBudgetAcrossThreeTargets() {
        var s = base.copy(stageStars = mapOf(141 to 3))
        for (id in listOf("gun", "cryo", "thermo")) s = DailyForge.toggleTarget(s, id).first
        s = runBattle(DailyForge.patrol(s, four), SortieMode.ELITE, 8, id = 141)
        s = runBattle(s, SortieMode.TRIAL, 6, id = 141)
        val got = DailyForge.claim(s, now = four).first
        assertEquals(mapOf("gun" to 500, "cryo" to 500, "thermo" to 323), got.skillFragments)
        assertEquals(1323, got.skillFragments.values.sum())
        assertEquals(160, got.potions)
        assertTrue(got.dailyForge.pending.isEmpty())
    }

    @Test fun lockedMaxedAndFullyStockedSkillsDoNotReceiveFragments() {
        val levels = base.skillLevels.mapValues { 31 }
        val one = base.copy(commanderLevel = 1, skillLevels = levels + mapOf("gun" to 30, "antimatter" to 30))
        assertEquals(listOf("gun"), DailyForge.eligibleTargets(one))
        assertEquals(one, DailyForge.toggleTarget(one, "antimatter").first)
        assertEquals(one, DailyForge.toggleTarget(one, "cryo").first)
        val early = DailyForge.claim(earn(one), 30, four).first
        assertEquals(mapOf("gun" to 136), early.skillFragments)
        val maxed = DailyForge.claim(early.copy(skillLevels = levels), now = four).first
        assertEquals(163, maxed.potions)
        assertEquals(4, maxed.manuals)
        val full = one.copy(skillFragments = mapOf("gun" to 1000))
        val paid = DailyForge.claim(earn(full), now = four).first
        assertEquals(164, paid.potions)
        assertEquals(0, paid.manuals)
        assertEquals(full.skillFragments, paid.skillFragments)
        val five = StarportCatalog.skills.take(5).fold(base) { s, skill -> DailyForge.toggleTarget(s, skill.id).first }
        assertEquals(5, five.dailyForge.targets.size)
        assertEquals(five, DailyForge.toggleTarget(five, StarportCatalog.skills[5].id).first)
    }

    @Test fun thirtyDaysCoverSixtyUpgradesWithoutCreatingLegacyRounds() {
        var s = base.copy(skillLevels = base.skillLevels.mapValues { 31 })
        assertEquals(s, DailyForge.spend(s, 89))
        assertNull(DailyForge.spend(s, 90))
        assertNull(DailyForge.spend(s, 99))
        assertNull(DailyForge.spend(s, 100))
        for (d in 0 until 30) {
            val now = four + 86400L * d
            s = DailyForge.claim(earn(s, now), now = now).first
            assertEquals(4, s.dailyForge.forgeBalance)
            repeat(2) { s = requireNotNull(DailyForge.spend(s, 90 + d / 3)) }
            assertNull(DailyForge.spend(s, 90))
            assertEquals(0, s.dailyForge.legacyRounds)
        }
        assertEquals(120, s.dailyForge.lifetimeForgePoints)
        assertEquals(0, s.dailyForge.forgeBalance)
        assertEquals(4, s.dailyForge.pendingWeeks.size)
        assertEquals(600 + 6 * 200, s.blueprints + 30 * 2)
        assertEquals(420, s.wallMaterials + 30 * 2)
        assertEquals(1_624_200, s.gold + 30 * (2390 + 1750))
        assertEquals(s.dailyForge, reload(s).dailyForge)
        val old = PlayerSaveCodec.toJson(s)
        old.getJSONObject("dailyForge").apply {
            remove("legacyRounds")
            put("claimedForgeRounds", 5)
        }
        val migrated = PlayerSaveCodec.fromJson(old)
        assertEquals(1, reload(migrated).dailyForge.legacyRounds)
    }

    @Test fun oldSaveStartsWithNoDailyProgressAndRetainsPriorAssets() {
        val old = base.copy(quickPatrolLeft = 2, blueprints = 201, totalKills = 7000,
            claimedTaskIds = setOf("t_daily_chest", "t_ach_ch1"))
        val raw = PlayerSaveCodec.toJson(old).apply { remove("dailyForge") }
        val migrated = DailyForge.refresh(PlayerSaveCodec.fromJson(raw), four)
        assertEquals(0, migrated.dailyForge.activity)
        assertEquals(2, migrated.quickPatrolLeft)
        assertEquals(old.claimedTaskIds, migrated.claimedTaskIds)
        assertEquals(201, migrated.blueprints)
        assertEquals(7000, migrated.totalKills)
        val pending = earn(migrated)
        assertEquals(pending.dailyForge, reload(pending).dailyForge)
    }
}
