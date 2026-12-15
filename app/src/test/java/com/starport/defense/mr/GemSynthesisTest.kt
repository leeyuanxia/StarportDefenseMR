package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.GemSynthesis
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.domain.model.GemItem
import com.starport.defense.mr.domain.model.GemRollTier
import org.junit.Assert.*
import org.junit.Test

class GemSynthesisTest {
    private val base = StarportCatalog.freshStarterSaveState(0L).copy(
        safeMergeSkipLocked = false, refineCoreGuard = false, potions = 100,
    )

    private fun gem(id: String, grade: Int = 2, slot: EquipSlot = EquipSlot.HELMET): GemItem =
        StarportCatalog.createGemFromTemplate(
            StarportCatalog.affixPool.first {
                it.slot == slot && grade in it.minRarity..it.maxRarity &&
                    it.rollTier == GemRollTier.NORMAL && !it.isCore
            }, grade, id,
        )

    @Test fun onePassNeverRecyclesOutputsAndCanContinue() {
        val save = base.copy(gemBag = List(9) { gem("h$it") })
        val plan = GemSynthesis.preview(save)
        assertEquals(3, plan.count)
        val first = GemSynthesis.merge(save, plan)!!
        assertEquals(3, first.save.gemBag.size)
        assertTrue(first.created.all { it.slot == EquipSlot.HELMET && it.rarity == 3 })
        assertEquals(3, first.created.distinctBy { it.uid }.size)
        val next = GemSynthesis.preview(first.save)
        assertEquals(1, next.count)
        val second = GemSynthesis.merge(first.save, next, confirmRare = true)!!
        assertEquals(4, second.save.gemBag.single().rarity)
        assertEquals(0, GemSynthesis.preview(second.save).count)
        assertNull(GemSynthesis.merge(first.save, plan, confirmRare = true))
    }

    @Test fun neverMixGradeOrSlotAndNeverConsumeLockedMaxOrAmbiguousAssets() {
        val gems = listOf(
            gem("a"), gem("b"), gem("locked").copy(locked = true), gem("d", 1),
            gem("other", slot = EquipSlot.ARMOR), gem("dup"), gem("dup"), gem(""),
            gem("max1", 7), gem("max2", 7), gem("max3", 7),
        )
        assertEquals(0, GemSynthesis.preview(base.copy(gemBag = gems)).count)
        val save = base.copy(gemBag = gems + gem("c") + List(3) { gem("arm$it", 6, EquipSlot.ARMOR) })
        val result = GemSynthesis.merge(save, GemSynthesis.preview(save))!!
        assertEquals(listOf(EquipSlot.HELMET to 3, EquipSlot.ARMOR to 7), result.created.map { it.slot to it.rarity })
        assertEquals(gems.drop(2) + result.created, result.save.gemBag)
    }

    @Test fun rareProtectionUsesOnlyActualInputsAndRejectsStaleConfirmation() {
        val rare = StarportCatalog.createGemFromTemplate(StarportCatalog.affixByKey.getValue("pierce"), 2, "pierce")
        assertTrue(GemSynthesis.requiresConfirmation(rare))
        val save = base.copy(gemBag = listOf(rare) + List(5) { gem("r$it") })
        val plan = GemSynthesis.preview(save)
        assertEquals(listOf(rare), plan.protectedGems)
        assertNull(GemSynthesis.merge(save, plan))
        assertEquals(2, GemSynthesis.merge(save, plan, confirmRare = true)!!.created.size)
        val changed = GemSynthesis.toggleLock(save, "r0")
        assertNull(GemSynthesis.merge(changed, plan, confirmRare = true))
        assertTrue(GemSynthesis.preview(changed).protectedGems.isEmpty())
        val safe = GemSynthesis.preview(save, spareRare = true)
        assertEquals(1, safe.count)
        assertTrue(rare in GemSynthesis.merge(save, safe, spareRare = true)!!.save.gemBag)
        for (key in listOf("instakill", "teleport", "thermo_pct", "pct_crit")) {
            assertTrue(key, GemSynthesis.requiresConfirmation(gem("old").copy(affixKey = key)))
        }
    }

    @Test fun reserveAllPresetUidsAndSynchronizeLocksForLegacyAliases() {
        val g = gem("alias", 5)
        val save = base.copy(
            gemBag = listOf(g, gem("a", 5), gem("b", 5)),
            gemPresets = listOf(
                mapOf(g.slot to listOf(g.copy(colIndex = 0))),
                mapOf(g.slot to listOf(g.copy(colIndex = 0, locked = true))),
            ),
        )
        assertEquals(0, GemSynthesis.preview(save).count)
        assertFalse(StarportCatalog.applyPermanentGemRefine(save, 0, g.slot, 0).success)
        val free = GemSynthesis.toggleLock(save, g.uid)
        assertTrue(GemSynthesis.lockedIds(free).isEmpty())
        assertEquals(0, GemSynthesis.preview(free).count)
        val locked = GemSynthesis.toggleLock(free, g.uid)
        assertTrue(locked.gemBag.first().locked)
        assertTrue(locked.gemPresets.all { it.getValue(g.slot).single().locked })
        assertFalse(StarportCatalog.applyPermanentGemRefine(locked, 1, g.slot, 0).success)
    }
}
