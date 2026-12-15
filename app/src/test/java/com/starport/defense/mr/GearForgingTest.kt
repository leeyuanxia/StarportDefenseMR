package com.starport.defense.mr

import com.starport.defense.mr.data.PlayerSaveCodec
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.GearForging
import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.domain.model.EquipSlot.ARMOR
import com.starport.defense.mr.domain.model.EquipSlot.BOOTS
import com.starport.defense.mr.domain.model.EquipSlot.PANTS
import com.starport.defense.mr.domain.model.EquipSlotState
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GearForgingTest {
    private val fresh = StarportCatalog.freshStarterSaveState(123L)

    @Test fun starterEquipmentDoesNotGrantFreeStats() {
        assertTrue(fresh.equipSlots.values.all { it.tier == 1 && it.atkBonus == 0 && it.hpBonus == 0 })
    }

    @Test fun earnedGearDoesNotReplaceWornGearAndSalvageNeverTouchesEquippedItems() {
        val one = GearForging.addGear(fresh, ARMOR, 2)
        val two = GearForging.addGear(one, ARMOR, 2)
        assertEquals(mapOf(ARMOR to mapOf(2 to 1)), one.spareGear)
        assertEquals(fresh.equipSlots, two.equipSlots)
        assertSame(two, GearForging.salvage(two, BOOTS, 2))
        assertSame(two, GearForging.salvage(two, ARMOR, 2, 0))
        assertSame(two, GearForging.salvage(two, ARMOR, 2, -1))
        assertSame(two, GearForging.salvage(two, ARMOR, 2, 3))
        val result = GearForging.salvage(two, ARMOR, 2, 2)
        assertEquals(4, result.forgeStones)
        assertTrue(result.spareGear.isEmpty())
        assertEquals(fresh.equipSlots, result.equipSlots)
        assertSame(result, GearForging.salvage(result, ARMOR, 2))
    }

    @Test fun stonesOnlyRaiseGradeAndTheIncreaseReachesCombat() {
        val item = EquipSlotState(ARMOR, level = 32, rarity = 3, tier = 8)
        val before = fresh.copy(
            equipSlots = fresh.equipSlots + (ARMOR to item),
            forgeStones = 32, spareGear = mapOf(ARMOR to mapOf(9 to 1, 2 to 2), PANTS to mapOf(3 to 1)),
        )
        assertNull(GearForging.upgradeBlockReason(before, ARMOR))
        val after = GearForging.upgrade(before, ARMOR)
        assertEquals(before.copy(
            forgeStones = 0, equipSlots = before.equipSlots + (ARMOR to item.copy(rarity = 4)),
        ), after)
        val gain = StarportCatalog.gearAttack(after) - StarportCatalog.gearAttack(before)
        assertTrue(gain > 0)
        assertEquals(gain, StarportCatalog.computeBonuses(after).atkFlat - StarportCatalog.computeBonuses(before).atkFlat)
        assertEquals(520, StarportCatalog.computePower(after) - StarportCatalog.computePower(before))
    }

    @Test fun bothWhiteVariantsKeepTheirStatsOnLoadAndGoStraightToGreen() {
        for (raw in 0..1) {
            val original = fresh.copy(
                equipSlots = EquipSlot.entries.associateWith { EquipSlotState(it, level = 0, rarity = raw) },
                forgeStones = 4,
            )
            val loaded = PlayerSaveCodec.fromJson(PlayerSaveCodec.toJson(original))
            assertEquals(original.equipSlots, loaded.equipSlots)
            assertTrue(loaded.equipSlots.values.all { it.grade == 1 && it.atkBonus == raw * 28 })
            assertEquals(StarportCatalog.STARTING_ATTACK + 6 * raw * 28 / 3, StarportCatalog.computeBonuses(loaded).atkFlat)
            assertEquals(6 * raw * 520, StarportCatalog.powerBreakdown(loaded).equipment)
            assertEquals(0 to 0, StarportCatalog.computeGearResonance(loaded))
            val green = GearForging.upgrade(loaded, BOOTS)
            assertEquals(EquipSlotState(BOOTS, 0, 2), green.equipSlots[BOOTS])
            assertEquals(0, green.forgeStones)
        }
    }

    @Test fun equipSwapsOnlyTheSelectedTierAndPreservesInvestmentWithoutChargingStones() {
        val item = EquipSlotState(ARMOR, level = 150, rarity = 6, tier = 3)
        val before = fresh.copy(
            equipSlots = fresh.equipSlots + (ARMOR to item),
            spareGear = mapOf(ARMOR to mapOf(3 to 1, 4 to 1, 17 to 2), PANTS to mapOf(17 to 1)),
        )
        assertEquals(0, before.forgeStones)
        assertNull(GearForging.equipBlockReason(before, ARMOR, 17))
        val after = GearForging.equip(before, ARMOR, 17)
        assertEquals(before.copy(
            equipSlots = before.equipSlots + (ARMOR to item.copy(tier = 17)),
            spareGear = mapOf(ARMOR to mapOf(3 to 2, 4 to 1, 17 to 1), PANTS to mapOf(17 to 1)),
        ), after)
        assertEquals(StarportCatalog.computeGearResonance(before), StarportCatalog.computeGearResonance(after))
        assertEquals(14 * 12 / 3, StarportCatalog.gearAttack(after) - StarportCatalog.gearAttack(before))
        assertSame(after, GearForging.equip(after, ARMOR, 17))
        assertSame(after, GearForging.equip(after, ARMOR, 4))
        val rich = before.copy(forgeStones = 240)
        assertEquals(
            GearForging.equip(GearForging.upgrade(rich, ARMOR), ARMOR, 17),
            GearForging.upgrade(GearForging.equip(rich, ARMOR, 17), ARMOR),
        )
    }

    @Test fun blockedActionsNeverConsumeOtherResourcesOrOverflow() {
        val low = GearForging.addGear(fresh, ARMOR, 2).copy(forgeStones = 3)
        assertNotNull(GearForging.upgradeBlockReason(low, ARMOR))
        assertSame(low, GearForging.upgrade(low, ARMOR))
        val rich = low.copy(forgeStones = Int.MAX_VALUE)
        assertSame(rich, GearForging.equip(rich, BOOTS, 2))
        assertSame(rich, GearForging.equip(rich, ARMOR, 3))
        assertSame(rich, GearForging.equip(rich, ARMOR, 18))
        val missing = rich.copy(equipSlots = rich.equipSlots - ARMOR)
        assertSame(missing, GearForging.equip(missing, ARMOR, 2))
        assertSame(missing, GearForging.upgrade(missing, ARMOR))
        assertSame(rich, GearForging.salvage(rich, ARMOR, 2))
        assertSame(rich, GearForging.addGear(rich, BOOTS, 18))
        val full = rich.copy(spareGear = mapOf(BOOTS to mapOf(12 to Int.MAX_VALUE)))
        assertSame(full, GearForging.addGear(full, BOOTS, 12))
        assertSame(full, GearForging.salvage(full, BOOTS, 12, Int.MAX_VALUE))
        val noStorage = rich.copy(spareGear = mapOf(ARMOR to mapOf(1 to Int.MAX_VALUE, 2 to 1)))
        assertSame(noStorage, GearForging.equip(noStorage, ARMOR, 2))
    }

    @Test fun sevenGradesCostThreeThousandStonesForSixSlotsWithoutSpareGear() {
        var save = fresh.copy(forgeStones = 3_000)
        val prices = listOf(4, 12, 32, 72, 140, 240)
        assertEquals(7, GearForging.MAX_RARITY)
        for (slot in EquipSlot.entries) {
            for (grade in 2..GearForging.MAX_RARITY) {
                val before = save.equipSlots.getValue(slot)
                assertEquals(prices[grade - 2], GearForging.upgradeCost(before))
                save = GearForging.upgrade(save, slot)
                val item = save.equipSlots.getValue(slot)
                assertEquals(EquipSlotState(slot, 0, grade), item)
                assertTrue(item.atkBonus > before.atkBonus)
            }
            assertEquals(0, GearForging.upgradeCost(save.equipSlots.getValue(slot)))
            assertSame(save, GearForging.upgrade(save, slot))
        }
        assertEquals(0, save.forgeStones)
        assertTrue(save.spareGear.isEmpty())
        assertEquals(0 to 4, StarportCatalog.computeGearResonance(save))
    }

    @Test fun gearStockAndEliteAndRescueRecordsPersistAcrossReloads() {
        val upgraded = GearForging.upgrade(
            fresh.copy(
                forgeStones = 50, spareGear = mapOf(ARMOR to mapOf(2 to 2, 12 to 1), BOOTS to mapOf(5 to 3)),
                rescueCleared = setOf(1, 10), eliteClearedStages = setOf(1, 11, 21, 91),
            ), ARMOR,
        )
        val save = GearForging.equip(upgraded, ARMOR, 12)
        assertEquals(EquipSlotState(ARMOR, 0, 2, 12), save.equipSlots[ARMOR])
        val loaded = PlayerSaveCodec.fromJson(JSONObject(PlayerSaveCodec.toJson(save).toString()))
        assertEquals(save.equipSlots, loaded.equipSlots)
        assertEquals(save.spareGear, loaded.spareGear)
        assertEquals(save.forgeStones, loaded.forgeStones)
        assertEquals(save.rescueCleared, loaded.rescueCleared)
        assertEquals(save.eliteClearedStages, loaded.eliteClearedStages)
    }

    @Test fun legacyProgressIsPreservedWithoutInventingDropsOrEliteClears() {
        val original = StarportCatalog.demoVeteranSaveState(123L)
        val json = PlayerSaveCodec.toJson(original)
        for (slot in EquipSlot.entries) json.getJSONObject("equipSlots").getJSONObject(slot.id).remove("tier")
        listOf("forgeStones", "spareGear", "rescueCleared", "eliteClearedStages").forEach { json.remove(it) }
        val loaded = PlayerSaveCodec.fromJson(json)
        assertEquals(original.equipSlots.mapValues { it.value.copy(tier = 1) }, loaded.equipSlots)
        assertEquals(0, loaded.forgeStones)
        assertTrue(loaded.spareGear.isEmpty())
        assertTrue(loaded.rescueCleared.isEmpty())
        assertTrue(loaded.eliteClearedStages.isEmpty())
    }

    @Test fun corruptCountsAndUnknownUnlocksAreIgnored() {
        val json = PlayerSaveCodec.toJson(fresh)
        json.put("forgeStones", -10)
        json.put("spareGear", JSONObject().put("unknown", JSONObject().put("2", 1))
            .put(ARMOR.id, JSONObject().put("1", -2).put("7", 3).put("18", 1).put("4", Long.MAX_VALUE)))
        json.put("eliteClearedStages", JSONArray(listOf(0, 1, 1, 11, 15, 92, 101)))
        json.put("rescueCleared", JSONArray(listOf(0, 1, 9, 11, 15)))
        val loaded = PlayerSaveCodec.fromJson(json)
        assertEquals(0, loaded.forgeStones)
        assertEquals(mapOf(ARMOR to mapOf(7 to 3)), loaded.spareGear)
        assertEquals(setOf(1, 11, 101), loaded.eliteClearedStages)
        assertEquals(setOf(1, 9, 11, 15), loaded.rescueCleared)
    }
}
