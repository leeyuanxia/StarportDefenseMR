package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.GemInventory
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.domain.model.GemRollTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class GemAffixOwnershipTest {
    private val catalog = StarportCatalog
    private val shown = catalog.createGemFromTemplate(catalog.affixByKey.getValue("cd"), 6, "shown")
    private val base = catalog.freshStarterSaveState(100L).copy(
        potions = 100,
        activePreset = 2,
        gemPresets = List(3) { emptyMap() },
        gemBag = listOf(shown),
    )

    @Test fun sharedStoneCountsOnceButReportsAllThreePresetsInOrder() {
        val worn = shown.copy(uid = "shared", locked = true, colIndex = 0)
        val save = base.copy(
            gemPresets = List(3) { mapOf(shown.slot to listOf(worn)) },
            gemBag = listOf(shown, worn.copy(colIndex = -1), shown.copy(uid = "spare"),
                shown.copy(uid = "locked", locked = true)),
        )
        val counts = GemInventory.affixOwnership(save, shown)
        assertEquals(3, counts.identical)
        assertEquals(0, counts.otherVariants)
        assertEquals(listOf(1, 2, 3), counts.presets)

        val fromSocket = GemInventory.affixOwnership(save, worn)
        assertEquals(3, fromSocket.identical)
        assertTrue(fromSocket.presets.isEmpty())
    }

    @Test fun variantsCountPhysicalStonesOnlyWithinTheSameSlotAndAffix() {
        val lower = shown.copy(uid = "lower", rarity = 5, colIndex = 0)
        val twin = shown.copy(uid = "twin", colIndex = 0)
        val save = base.copy(
            gemPresets = listOf(lower, twin, lower).map { mapOf(shown.slot to listOf(it)) },
            gemBag = listOf(
                shown,
                shown.copy(uid = "primary", value = shown.value + 1f),
                shown.copy(uid = "secondary", secondaryValue = shown.secondaryValue + 1f),
                shown.copy(uid = "core", isCore = !shown.isCore),
                shown.copy(uid = "tier", rollTier = GemRollTier.values().first { it != shown.rollTier }),
                shown.copy(uid = "other-slot", slot = EquipSlot.BOOTS),
                shown.copy(uid = "other-affix", affixKey = "crit_rate"),
            ),
        )
        val counts = GemInventory.affixOwnership(save, shown)
        assertEquals(1, counts.identical)
        assertEquals(5, counts.otherVariants)
        assertEquals(listOf(2), counts.presets)
    }

    @Test fun eachRollExcludesTheCommittedStoneAndRechecksItsNewAffix() {
        val rng = Random(355)
        val first = catalog.refineOwnedGem(base, shown, confirmed = true, rng = rng)
        assertTrue(first.errorMessage, first.success)
        val receipt = checkNotNull(first.pendingRefine)
        val rolled = receipt.committedGem
        val alone = GemInventory.affixOwnership(first.updatedSave, rolled)
        assertEquals(0, alone.identical)
        assertEquals(0, alone.otherVariants)

        val save = first.updatedSave.copy(gemBag = listOf(rolled, rolled.copy(uid = "twin"),
            rolled.copy(uid = "variant", rarity = 5)))
        val before = GemInventory.affixOwnership(save, rolled)
        assertEquals(1, before.identical)
        assertEquals(1, before.otherVariants)

        val next = catalog.refineOwnedGem(save, rolled, receipt, confirmed = true, rng = rng)
        assertTrue(next.errorMessage, next.success)
        val rerolled = checkNotNull(next.pendingRefine).committedGem
        assertEquals(rolled.uid, rerolled.uid)
        assertNotEquals(rolled.affixKey, rerolled.affixKey)
        val after = GemInventory.affixOwnership(next.updatedSave, rerolled)
        assertEquals(0, after.identical)
        assertEquals(0, after.otherVariants)
        assertTrue(after.presets.isEmpty())
    }
}
