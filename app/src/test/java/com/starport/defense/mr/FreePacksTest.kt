package com.starport.defense.mr

import com.starport.defense.mr.data.PlayerSaveCodec
import com.starport.defense.mr.domain.catalog.DailyForge
import com.starport.defense.mr.domain.catalog.FreePacks
import com.starport.defense.mr.domain.model.FreePack
import com.starport.defense.mr.domain.model.PlayerSaveState
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class FreePacksTest {
    private val base = PlayerSaveState(diamonds = 37, potions = 8, forgeStones = 4)
    private fun day(text: String) = LocalDate.parse(text).atTime(4, 0)
        .atZone(ZoneId.systemDefault()).toEpochSecond()
    private val monday = day("2026-12-14")
    private fun reload(save: PlayerSaveState) =
        PlayerSaveCodec.fromJson(JSONObject(PlayerSaveCodec.toJson(save).toString()))

    @Test fun singleAndBulkClaimsPayOnlyUnclaimedPacks() {
        val week = FreePacks.claim(base, FreePack.WEEKLY, monday)
        assertEquals(217, week.save.diamonds)
        assertEquals(28, week.save.potions)
        assertEquals(12, week.save.forgeStones)
        assertSame(week.save, FreePacks.claim(week.save, FreePack.WEEKLY, monday).save)
        val rest = FreePacks.claim(week.save, now = monday)
        assertEquals(listOf(FreePack.DAILY, FreePack.MONTHLY), rest.packs)
        val oneTap = FreePacks.claim(base, now = monday)
        assertEquals(oneTap.save, rest.save)
        assertEquals(847, oneTap.save.diamonds)
        assertEquals(128, oneTap.save.potions)
        assertEquals(38, oneTap.save.forgeStones)
        assertEquals(base.dailyForge, oneTap.save.dailyForge)
        assertSame(oneTap.save, FreePacks.claim(oneTap.save, now = monday).save)
    }

    @Test fun aLegacySaveCanClaimOnceAndJsonRoundTripKeepsReceipts() {
        val raw = PlayerSaveCodec.toJson(base).apply { remove("freePackDays") }
        val old = PlayerSaveCodec.fromJson(raw)
        assertTrue(old.freePackDays.isEmpty())
        val paid = FreePacks.claim(old, now = monday).save
        val saved = reload(paid)
        assertEquals(paid.freePackDays, saved.freePackDays)
        assertEquals(paid.diamonds, saved.diamonds)
        assertEquals(paid.potions, saved.potions)
        assertEquals(paid.forgeStones, saved.forgeStones)
        assertSame(saved, FreePacks.claim(saved, now = monday).save)
    }

    @Test fun mondayAtFourResetsDayAndWeekButNotMonth() {
        val sunday = FreePacks.claim(base, now = monday - 1).save
        assertTrue(FreePacks.availability(sunday, monday - 1).ready.isEmpty())
        val reset = FreePacks.claim(sunday, now = monday)
        assertEquals(listOf(FreePack.DAILY, FreePack.WEEKLY), reset.packs)
        val tuesday = day("2026-12-15")
        assertTrue(FreePacks.availability(reset.save, tuesday - 1).ready.isEmpty())
        assertEquals(listOf(FreePack.DAILY), FreePacks.availability(reset.save, tuesday).ready)
    }

    @Test fun fridayNewYearDoesNotResetWeekAndMondayFirstResetsAll() {
        val friday = day("2027-01-01")
        val dec = FreePacks.claim(base, now = friday - 1).save
        assertEquals(listOf(FreePack.DAILY, FreePack.MONTHLY), FreePacks.claim(dec, now = friday).packs)
        val feb = day("2027-02-01")
        val jan = FreePacks.claim(base, now = feb - 1).save
        assertEquals(FreePack.entries.toList(), FreePacks.claim(jan, now = feb).packs)
    }

    @Test fun noBackfillAndClockRollbackCannotUnlockOtherPacks() {
        val afterMonths = day("2027-04-01")
        val original = FreePacks.claim(base, now = monday).save
        val late = FreePacks.claim(original, now = afterMonths)
        assertEquals(3, late.packs.size)
        assertEquals(810, late.diamonds)
        assertEquals(120, late.potions)
        assertEquals(34, late.forgeStones)
        val onlyWeek = reload(FreePacks.claim(original, FreePack.WEEKLY, afterMonths).save)
        val back = day("2027-03-21")
        assertTrue(FreePacks.availability(onlyWeek, back).clockBehind)
        assertSame(onlyWeek, FreePacks.claim(onlyWeek, now = back).save)
        assertEquals(2, FreePacks.claim(onlyWeek, now = afterMonths).packs.size)
        val future = DailyForge.refresh(base, afterMonths)
        assertTrue(FreePacks.availability(future, back).clockBehind)
        assertSame(future, FreePacks.claim(future, FreePack.DAILY, back).save)
    }

    @Test fun fullInventoryConsumesNoEntitlementOrOtherCurrencies() {
        for (full in listOf(base.copy(diamonds = Int.MAX_VALUE), base.copy(potions = Int.MAX_VALUE),
            base.copy(forgeStones = Int.MAX_VALUE))) {
            val result = FreePacks.claim(full, now = monday)
            assertNotNull(result.error)
            assertSame(full, result.save)
            assertTrue(result.packs.isEmpty())
        }
    }
}
