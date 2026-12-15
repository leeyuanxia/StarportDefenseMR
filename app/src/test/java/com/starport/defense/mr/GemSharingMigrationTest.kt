package com.starport.defense.mr

import com.starport.defense.mr.data.PlayerSaveCodec
import com.starport.defense.mr.domain.catalog.*
import com.starport.defense.mr.domain.model.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class GemSharingMigrationTest {
    private val slot = EquipSlot.ARMOR
    private val cat = StarportCatalog
    private fun reload(save: PlayerSaveState) =
        PlayerSaveCodec.fromJson(JSONObject(PlayerSaveCodec.toJson(save).toString()))

    private fun legacy(locked: Boolean): PlayerSaveState {
        val cd = cat.createGemFromTemplate(cat.affixByKey.getValue("cd_a"), 7, "first")
        val side = cat.createGemFromTemplate(cat.affixByKey.getValue("crit_rate_a"), 7, "side")
        return cat.freshStarterSaveState(100L).copy(potions = 100, activePreset = 0, gemPresets = listOf(
            mapOf(slot to listOf(side.copy(colIndex = 0), cd.copy(colIndex = 1))),
            emptyMap(),
            mapOf(slot to listOf(cd.copy(uid = "third", colIndex = 0, locked = locked))),
        ))
    }

    @Test fun twoArmorCooldownStonesInDifferentColumnsBecomeOneSharedAndOneWashable() {
        val old = legacy(false)
        val save = reload(old)
        assertEquals(save, reload(save))
        val items = GemInventory.collect(save)
        val group = GemStacks(items).groups.single { it.members.first().gem.affixKey == "cd_a" }
        assertEquals(2, group.count)
        assertEquals(1, group.used)
        val spare = group.washable.single()
        val worn = checkNotNull(group.worn)
        assertEquals(spare, group.inspectFirst)
        assertEquals(setOf(0 to 1, 2 to 0), worn.positions.map { it.preset to it.column }.toSet())
        assertEquals(1, save.gemPresets.first().getValue(slot).last().colIndex)
        assertEquals(0, save.gemPresets.last().getValue(slot).single().colIndex)
        assertEquals(listOf(spare), GemQuery(slot, setOf(7), GemFilter.WASHABLE).results(items))
        assertNull(GemInventory.equip(save, spare.gem.uid, 0))
        val changed = checkNotNull(GemInventory.equip(save.copy(activePreset = 1), spare.gem.uid, 0))
        assertTrue(changed.shared)
        assertEquals(worn.gem.uid, changed.gem.uid)
        assertEquals(spare.gem, changed.save.gemBag.single())
        val roll = cat.refineOwnedGem(changed.save, spare.gem, rng = Random(58))
        assertTrue(roll.errorMessage, roll.success)
        assertNull(roll.guardGem)
        assertEquals(80, roll.updatedSave.potions)
        assertEquals(changed.save.gemPresets, roll.updatedSave.gemPresets)
        assertFalse(cat.refineOwnedGem(changed.save, worn.gem, confirmed = true).success)
    }

    @Test fun lockedWornCopyRetainsItsLockAndTheUnlockedOneIsAvailable() {
        val save = reload(legacy(true))
        val copies = GemInventory.collect(save).filter { it.gem.affixKey == "cd_a" }
        assertEquals("first", copies.single { it.washable }.gem.uid)
        val worn = copies.single { it.gem.locked }
        assertEquals("third", worn.gem.uid)
        assertEquals(2, worn.positions.size)
        assertEquals(save, reload(save))
    }
}
