package com.starport.defense.mr

import com.starport.defense.mr.data.PlayerSaveCodec
import com.starport.defense.mr.domain.catalog.GemInventory
import com.starport.defense.mr.domain.catalog.GemSynthesis
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.domain.model.PlayerSaveState
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class SharedGemPresetTest {
    private val slot = EquipSlot.HELMET
    private val catalog = StarportCatalog
    private val base = catalog.freshStarterSaveState(100L).copy(potions = 100)
    private fun gem(uid: String, key: String = "cd") =
        catalog.createGemFromTemplate(catalog.affixByKey.getValue(key), 6, uid)
    private fun reload(save: PlayerSaveState) =
        PlayerSaveCodec.fromJson(JSONObject(PlayerSaveCodec.toJson(save).toString()))
    private fun PlayerSaveState.equip(uid: String, page: Int, col: Int = 0) =
        checkNotNull(GemInventory.equip(copy(activePreset = page), uid, col)).save
    private fun PlayerSaveState.remove(page: Int, col: Int = 0) =
        checkNotNull(GemInventory.unequip(copy(activePreset = page), slot, col))

    @Test fun threeReferencesAreOneGemAndReturnToBagOnceAfterTheLastRemoval() {
        val original = gem("one")
        var save = base.copy(gemBag = listOf(original, gem("two"), gem("three")))
        val stalePlan = GemSynthesis.preview(save)
        assertEquals(1, stalePlan.count)
        for (index in 0..2) {
            save = reload(save.equip(original.uid, index))
            assertNull(GemInventory.equip(save, original.uid, 2))
            assertEquals(2, save.gemBag.size)
            val all = GemInventory.collect(save)
            assertEquals(3, all.size)
            assertEquals(index + 1, all.single { it.gem.uid == original.uid }.positions.size)
            val view = GemInventory.Breakdown(all, slot)
            assertEquals(2, view.duplicateSpares)
            assertTrue(view.exchangeable.isEmpty())
            assertNull(GemInventory.equip(save, "two", 2))
            assertEquals(0, GemSynthesis.preview(save).count)
            assertNull(GemSynthesis.merge(save, stalePlan, confirmRare = true))
        }
        for (index in listOf(1, 2, 0)) {
            val change = save.remove(index)
            save = reload(change.save)
            assertEquals(index != 0, change.shared)
            assertEquals(if (change.shared) 0 else 1, save.gemBag.count { it.uid == original.uid })
            assertEquals(if (change.shared) 0 else 1, GemSynthesis.preview(save).count)
            assertEquals(3, GemInventory.collect(save).size)
            assertNull(GemInventory.unequip(save, slot, 0))
        }
        assertEquals(original, save.gemBag.last())
    }

    @Test fun sharedLockAndAllPresetRemovalSurviveReloadWithoutCloning() {
        val target = gem("target")
        val side = gem("side", "crit_rate")
        var save = base.copy(gemBag = listOf(target, side))
            .equip(target.uid, 0).equip(side.uid, 1).equip(target.uid, 1).equip(target.uid, 2)
        save = reload(GemSynthesis.toggleLock(save, target.uid))
        assertTrue(save.gemPresets.all { it.getValue(slot).last().locked })
        assertFalse(catalog.applyPermanentGemRefine(save, 0, slot, 0).success)
        val shown = save.gemPresets[1].getValue(slot).last()
        val change = checkNotNull(GemInventory.unequipAll(save, shown))
        assertTrue(change.gem.locked)
        save = reload(change.save)
        assertEquals(2, save.activePreset)
        assertEquals(listOf(side.copy(colIndex = 0)), save.gemPresets[1].getValue(slot))
        assertEquals(listOf(0, 1, 0), save.gemPresets.map { it.getValue(slot).size })
        assertEquals(listOf(target.copy(locked = true)), save.gemBag)
        assertNull(GemInventory.unequipAll(save, shown))
        assertSame(save, catalog.refineOwnedGem(save, save.gemBag.single(), confirmed = true).updatedSave)
        save = GemSynthesis.toggleLock(save, target.uid)
        val first = catalog.refineOwnedGem(save, save.gemBag.single(), confirmed = true, rng = Random(355))
        assertTrue(first.errorMessage, first.success)
        val next = reload(first.updatedSave)
        assertEquals(88, next.potions)
        assertEquals(save.gemPresets, next.gemPresets)
        assertNotEquals(target.affixKey, next.gemBag.single().affixKey)
        assertEquals(target.uid, next.gemBag.single().uid)
    }

    @Test fun choosingASecondIdenticalStoneSharesTheFirstAndLeavesTheSpareAvailableToRefine() {
        val locked = gem("locked").copy(locked = true)
        val spare = gem("other")
        val save = base.copy(gemBag = listOf(locked, spare, gem("side", "crit_rate")))
            .equip(locked.uid, 0).equip("side", 1)
        val view = GemInventory.Breakdown(GemInventory.collect(save), slot)
        assertEquals(setOf(locked.uid, spare.uid), view.exchangeable.map { it.gem.uid }.toSet())
        val result = checkNotNull(GemInventory.equip(save, spare.uid, 4))
        assertTrue(result.shared)
        assertTrue(result.gem.locked)
        assertEquals(locked.uid, result.gem.uid)
        assertNull(result.replaced)
        val shared = reload(result.save.equip(spare.uid, 2))
        assertEquals(listOf("side", locked.uid), shared.gemPresets[1].getValue(slot).map { it.uid })
        assertEquals(save.gemPresets[0], shared.gemPresets[0])
        assertTrue(shared.gemPresets.all { it.getValue(slot).last().locked })
        assertEquals(listOf(spare), shared.gemBag)
        assertNull(GemInventory.equip(shared, spare.uid, 0))
        val rolled = catalog.refineOwnedGem(shared, spare, rng = Random(355))
        assertTrue(rolled.errorMessage, rolled.success)
        assertEquals(shared.gemPresets, rolled.updatedSave.gemPresets)
        assertEquals(spare.uid, rolled.updatedSave.gemBag.single().uid)
        assertEquals(3, GemInventory.collect(rolled.updatedSave).size)
    }

    @Test fun replacingWithADifferentGradeOnlyChangesTheSelectedPreset() {
        val red = gem("red").copy(locked = true)
        val supreme = catalog.createGemFromTemplate(catalog.affixByKey.getValue(red.affixKey), 7, "supreme")
        val save = base.copy(gemBag = listOf(red, supreme, gem("side", "crit_rate")))
            .equip(red.uid, 0).equip("side", 1).equip(red.uid, 1).equip(supreme.uid, 2)
        val result = checkNotNull(GemInventory.equip(save, red.uid, 4))
        assertTrue(result.shared)
        assertTrue(result.gem.locked)
        assertEquals(supreme.uid, result.replaced?.uid)
        assertEquals(listOf(supreme), result.save.gemBag)
        val swapped = reload(result.save.equip(supreme.uid, 1))
        assertEquals(listOf("side", supreme.uid), swapped.gemPresets[1].getValue(slot).map { it.uid })
        assertEquals(save.gemPresets[0], swapped.gemPresets[0])
        assertEquals(red.uid, swapped.gemPresets[2].getValue(slot).single().uid)
        assertTrue(swapped.gemBag.isEmpty())
        assertEquals(3, GemInventory.collect(swapped).size)
    }

    @Test fun legacyMirrorsAndInactiveOverflowKeepUniqueItemsAndAllLocks() {
        val original = gem("one")
        val extra = gem("extra")
        val save = base.copy(
            gemBag = listOf(original.copy(locked = true)),
            gemPresets = listOf(
                mapOf(slot to listOf(original)),
                mapOf(slot to listOf(original, original, extra)),
            ),
        )
        val migrated = reload(save)
        assertEquals(3, migrated.gemPresets.size)
        assertTrue(migrated.gemPresets.take(2).all { it.getValue(slot).single().locked })
        assertEquals(listOf(extra), migrated.gemBag)
        assertEquals(2, GemInventory.collect(migrated).size)
        assertEquals(migrated, reload(migrated))
        assertEquals(2, GemInventory.collect(migrated.equip(original.uid, 2)).size)
    }

    @Test fun switchingAndReplacingRepeatedlyNeverChangesTheSetOfPhysicalIds() {
        val rng = Random(3661)
        val items = catalog.affixPool.filter {
            it.slot == slot && 6 in it.minRarity..it.maxRarity &&
                (it.valuesByRarity.isEmpty() || 6 in it.valuesByRarity)
        }.take(8).flatMap { t -> listOf(gem(t.key, t.key), gem(t.key + "-copy", t.key)) }
        assertTrue(items.size >= 12)
        var save = base.copy(gemBag = items)
        val ids = items.map { it.uid }.toSet()
        repeat(280) { turn ->
            save = save.copy(activePreset = rng.nextInt(3))
            val row = save.gemPresets[save.activePreset].getValue(slot)
            save = if (row.isNotEmpty() && rng.nextInt(4) == 0) {
                save.remove(save.activePreset, rng.nextInt(row.size)).save
            } else {
                val candidates = GemInventory.Breakdown(GemInventory.collect(save), slot).exchangeable
                save.equip(candidates.random(rng).gem.uid, save.activePreset, rng.nextInt(5))
            }
            if (turn % 17 == 0) save = reload(save)
            val bagIds = save.gemBag.map { it.uid }
            assertEquals(bagIds.size, bagIds.distinct().size)
            for (preset in save.gemPresets) {
                val current = preset.getValue(slot)
                assertTrue(current.size <= 5)
                assertEquals(current.size, current.distinctBy { it.affixKey }.size)
                assertEquals(current.indices.toList(), current.map { it.colIndex })
                assertTrue(current.none { it.uid in bagIds })
            }
            val worn = save.gemPresets.flatMap { it.getValue(slot) }
            // All generated test stones have the same slot and grade.
            assertTrue(worn.groupBy { it.affixKey }.values.all { refs -> refs.map { it.uid }.distinct().size == 1 })
            assertEquals(ids, GemInventory.collect(save).map { it.gem.uid }.toSet())
        }
    }
}
