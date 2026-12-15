package com.starport.defense.mr

import com.starport.defense.mr.data.PlayerSaveCodec
import com.starport.defense.mr.domain.catalog.*
import com.starport.defense.mr.domain.model.*
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class WeeklyActivityTest {
    private val monday = LocalDate.of(2026, 12, 14)
    private fun time(day: Int) = monday.plusDays(day.toLong()).atTime(4, 0).atZone(ZoneId.systemDefault()).toEpochSecond()
    private val week = monday.toEpochDay()
    private val base = PlayerSaveState()
    private fun reload(s: PlayerSaveState) = PlayerSaveCodec.fromJson(PlayerSaveCodec.toJson(s))

    private fun finish(s: PlayerSaveState, now: Long, wave: Int): PlayerSaveState {
        val result = BattleResultSummary(false, "战役", false, 0, 0, 0, 100, wave, 20, emptyList(), 0, 0, 0, 0, false)
        return DailyForge.finishBattle(s, s.dailyForge.battleId, result, now)
    }

    private fun earn(s: PlayerSaveState, day: Int): PlayerSaveState {
        val now = time(day)
        val patrol = DailyForge.patrol(s, now)
        val elite = finish(DailyForge.beginBattle(patrol, SortieMode.ELITE, 1, now), now, 8)
        return finish(DailyForge.beginBattle(elite, SortieMode.TRIAL, 1, now), now, 6)
    }

    private fun six() = (0..5).fold(base, ::earn)

    @Test fun weekStartsMondayAtFourAndOnlyEarnedActivityCounts() {
        assertEquals(week - 7, WeeklyActivity.weekOf(DailyForge.dayKey(time(0) - 1)))
        assertEquals(week, WeeklyActivity.weekOf(DailyForge.dayKey(time(0))))
        assertEquals(week, WeeklyActivity.weekOf(DailyForge.dayKey(time(7) - 1)))
        assertEquals(week + 7, WeeklyActivity.weekOf(DailyForge.dayKey(time(7))))
        val five = (0..4).fold(base, ::earn)
        assertEquals(500, WeeklyActivity.progress(five))
        assertEquals(five, WeeklyActivity.claim(five, time(4)).save)
        val sixth = earn(five, 5)
        assertEquals(600, WeeklyActivity.progress(sixth))
        assertEquals(1, WeeklyActivity.readyCount(sixth))
        assertEquals(0, sixth.treasureTickets)
        val receipt = WeeklyActivity.claim(reload(sixth), time(5), Random(15))
        val claimed = receipt.save
        assertEquals(120, claimed.treasureTickets)
        assertTrue(receipt.walls.single() in CollectionBoxes.yellowWalls)
        assertEquals(10, WeeklyActivity.gunGains(sixth, claimed).values.sum())
        assertEquals(3, claimed.gemBag.single().rarity)
        assertTrue(WeeklyActivity.claimed(claimed))
        val seventh = reload(earn(claimed, 6))
        assertEquals(seventh, WeeklyActivity.claim(seventh, time(6)).save)
        val paid = DailyForge.claim(seventh, now = time(6)).first
        assertEquals(540, paid.treasureTickets)
        assertEquals(24, WeeklyActivity.gunGains(base, paid).values.sum())
        assertEquals(8, paid.gemBag.map { it.uid }.distinct().size)
        assertEquals(0, DailyForge.readyCount(paid))
        assertEquals(0, WeeklyActivity.progress(DailyForge.refresh(reload(paid), time(7))))
    }

    @Test fun unclaimedWeeksSurviveRolloverWithFrozenRarityAndIndependentClaims() {
        val old = DailyForge.refresh(six(), time(7))
        assertEquals(0, WeeklyActivity.progress(old))
        assertEquals(mapOf(week to 1), reload(old).dailyForge.pendingWeeks)
        val both = (7..12).fold(old, ::earn)
        val leveled = both.copy(stageStars = mapOf(149 to 3))
        val receipt = WeeklyActivity.claim(reload(leveled), time(13), Random(22))
        assertEquals(2, receipt.walls.size)
        assertEquals(240, receipt.save.treasureTickets)
        assertEquals(listOf(3, 3), receipt.save.gemBag.map { it.rarity })
        val daily = DailyForge.claim(receipt.save, now = time(13)).first
        assertEquals(960, daily.treasureTickets)
        assertEquals(12, daily.gemBag.count { it.rarity == 2 })
        assertEquals(0, WeeklyActivity.readyCount(reload(daily)))
    }

    @Test fun aBattleAcrossMondayCreditsItsOriginalWeekOnce() {
        val fifth = (0..4).fold(base, ::earn)
        val now = time(7) - 1
        val partial = finish(DailyForge.beginBattle(DailyForge.patrol(fifth, now), SortieMode.ELITE, 1, now), now, 8)
        val active = DailyForge.beginBattle(partial, SortieMode.TRIAL, 1, now)
        val mondayStart = reload(DailyForge.patrol(active, time(7)))
        val result = finish(mondayStart, time(7), 6)
        assertEquals(10, WeeklyActivity.progress(result))
        assertEquals(mapOf(week to 1), result.dailyForge.pendingWeeks)
        assertEquals(result, finish(result, time(7), 6))
        val paid = WeeklyActivity.claim(reload(result), time(7)).save
        assertEquals(120, paid.treasureTickets)
        assertFalse(WeeklyActivity.claimed(paid))
    }

    @Test fun claimAllIncludesTheWeeklyWallAndRandomRewardsEvenWithoutDailyChests() {
        val s = DailyForge.claim(six(), now = time(5)).first
        val receipt = StarportCatalog.claimAllAvailableRewards(s)
        assertEquals(1, receipt.activityWalls.size)
        assertEquals(10, receipt.activityGuns.values.sum())
        assertEquals(120, receipt.treasureTicketGain)
        assertEquals(1, receipt.gemsGained.size)
        assertEquals(0, StarportCatalog.claimAllAvailableRewards(reload(receipt.updatedSave)).claimedCount)
    }

    @Test fun legacyCompensationCannotRegenerateFromCurrentActivity() {
        val raw = PlayerSaveCodec.toJson(six())
        raw.getJSONObject("dailyForge").apply {
            remove("legacyRounds")
            put("lifetimeForgePoints", 120)
            put("claimedForgeRounds", 4)
        }
        val before = PlayerSaveCodec.fromJson(raw)
        val paid = WeeklyActivity.claim(before, time(5)).save
        assertEquals(320, paid.treasureTickets)
        assertEquals(3, paid.gemBag.size)
        assertEquals(0, reload(paid).dailyForge.legacyRounds)
        val more = reload(DailyForge.claim(paid, now = time(5)).first)
        assertEquals(more, WeeklyActivity.claim(more, time(5)).save)
    }

    @Test fun rarityBreakpointsAndOverflowProtection() {
        assertEquals(listOf(2, 2, 3, 3, 4, 4, 5, 5), listOf(1, 2, 3, 5, 6, 8, 9, 15).map { WeeklyActivity.gemRarity(it, false) })
        assertEquals(6, WeeklyActivity.gemRarity(15, true))
        val full = six().copy(treasureTickets = Int.MAX_VALUE)
        assertEquals(full, WeeklyActivity.claim(full, time(5)).save)
        assertEquals(full, DailyForge.claim(full, now = time(5)).first)
    }
}
