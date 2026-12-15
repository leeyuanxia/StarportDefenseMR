package com.starport.defense.mr

import com.starport.defense.mr.data.PlayerSaveCodec
import com.starport.defense.mr.domain.catalog.GemInventory
import com.starport.defense.mr.domain.catalog.GemSynthesis
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.domain.model.GemItem
import com.starport.defense.mr.domain.model.PendingRefine
import com.starport.defense.mr.domain.model.PlayerSaveState
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class OwnedGemRefineTest {
    private val catalog = StarportCatalog
    private val slot = EquipSlot.HELMET
    private val rng = Random(20261214)
    private fun gem(key: String, uid: String = key, col: Int = -1, grade: Int = 7) =
        catalog.createGemFromTemplate(catalog.affixByKey.getValue(key), grade, uid, col)

    private val base = catalog.freshStarterSaveState(100L).copy(potions = 100, activePreset = 1)
    private fun reload(s: PlayerSaveState) = PlayerSaveCodec.fromJson(JSONObject(PlayerSaveCodec.toJson(s).toString()))

    @Test fun bagRerollsStayInPlaceAndEveryRareResultRequiresANewConfirmation() {
        val target = gem("pct_crit")
        val sibling = target.copy(uid = "same-effect")
        var save = base.copy(gemBag = listOf(sibling, target), mergeableBagGems = 2)
        var previous: PendingRefine? = null
        repeat(5) { index ->
            val shown = save.gemBag.last()
            var result = catalog.refineOwnedGem(save, shown, previous, rng = rng)
            if (GemSynthesis.requiresConfirmation(shown)) {
                assertFalse(result.success)
                assertSame(save, result.updatedSave)
                assertNull(result.pendingRefine)
                assertEquals(shown, result.guardGem)
                result = catalog.refineOwnedGem(save, checkNotNull(result.guardGem), previous, confirmed = true, rng = rng)
            }
            assertTrue(result.errorMessage, result.success)
            val receipt = checkNotNull(result.pendingRefine)
            assertEquals(-1, receipt.presetIndex)
            assertEquals(-1, receipt.colIndex)
            assertEquals(index + 1, receipt.rollCount)
            assertEquals(index + 1, receipt.rollNonce)
            assertEquals(target.uid, receipt.committedGem.uid)
            assertNotEquals(shown.affixKey, receipt.newAffixKey)
            save = reload(result.updatedSave)
            assertEquals(100 - (index + 1) * 20, save.potions)
            assertEquals(base.activePreset, save.activePreset)
            assertEquals(base.gemPresets, save.gemPresets)
            assertEquals(listOf(sibling, receipt.committedGem), save.gemBag)
            previous = receipt
        }
        val short = catalog.refineOwnedGem(save, save.gemBag.last(), previous)
        assertSame(save, short.updatedSave)
        assertNull(short.guardGem)
        assertTrue(short.errorMessage.orEmpty().contains("不足"))
    }

    @Test fun inactivePresetAloneBlocksRerollEvenWhenTheBagMirrorsIt() {
        val target = gem("cd", col = 0, grade = 6)
        val save = base.copy(gemPresets = base.gemPresets.toMutableList().apply { this[2] = mapOf(slot to listOf(target)) })
        for (s in listOf(save, save.copy(gemBag = listOf(target.copy(colIndex = -1))))) {
            for (o in listOf(
                catalog.refineOwnedGem(s, target, confirmed = true),
                catalog.refineOwnedGem(s, target.copy(colIndex = -1)),
                catalog.applyPermanentGemRefine(s, 2, slot, 0),
            )) {
                assertFalse(o.success)
                assertNull(o.guardGem)
                assertSame(s, o.updatedSave)
                assertTrue(o.errorMessage.orEmpty().contains("全部方案"))
            }
            val loose = checkNotNull(GemInventory.unequipAll(s, target))
            assertEquals(1, loose.save.activePreset)
            assertEquals(listOf(target.copy(colIndex = -1)), loose.save.gemBag)
            val result = catalog.refineOwnedGem(loose.save, loose.gem, confirmed = true)
            assertTrue(result.success)
            assertEquals(88, result.updatedSave.potions)
            assertEquals(loose.save.gemPresets, result.updatedSave.gemPresets)
        }
    }

    @Test fun spareRareBypassesGuardOnlyWithAnotherEquippedGemOfExactlyTheSameEffect() {
        val spare = gem("pct_crit")
        val worn = spare.copy(uid = "worn", colIndex = 1)
        val other = gem("cd", col = 0)
        fun state(twin: GemItem) = base.copy(
            gemPresets = listOf(mapOf(slot to listOf(other, twin)), emptyMap(), mapOf(slot to listOf(twin.copy(colIndex = 0)))),
            gemBag = listOf(spare),
        )
        for (equipped in listOf(worn, worn.copy(locked = true))) {
            val save = state(equipped)
            val result = catalog.refineOwnedGem(save, spare, rng = rng)
            assertTrue(result.errorMessage, result.success)
            assertNull(result.guardGem)
            assertEquals(save.gemPresets, result.updatedSave.gemPresets)
            assertEquals(80, result.updatedSave.potions)
            assertEquals(spare.uid, result.updatedSave.gemBag.single().uid)
            assertNotEquals(spare.affixKey, result.updatedSave.gemBag.single().affixKey)
        }
        for (different in listOf(worn.copy(rarity = 6), worn.copy(value = .123f),
                worn.copy(secondaryValue = .123f), worn.copy(affixKey = "hp_pct_dmg"), worn.copy(uid = ""))) {
            val save = state(different)
            val result = catalog.refineOwnedGem(save, spare)
            assertSame(save, result.updatedSave)
            assertEquals(spare, result.guardGem)
        }
        val mirrored = state(worn.copy(uid = spare.uid))
        assertSame(mirrored, catalog.refineOwnedGem(mirrored, spare, confirmed = true).updatedSave)
        val locked = state(worn).copy(gemBag = listOf(spare.copy(locked = true)))
        assertSame(locked, catalog.refineOwnedGem(locked, locked.gemBag.single()).updatedSave)
    }

    @Test fun lockedMissingInconsistentAndStaleConfirmationsNeverSpend() {
        val rare = gem("pct_crit")
        val save = base.copy(gemBag = listOf(rare))
        val shown = checkNotNull(catalog.refineOwnedGem(save, rare).guardGem)
        val other = gem("cd", rare.uid)
        for (invalid in listOf(
            save.copy(gemBag = emptyList()),
            save.copy(gemBag = listOf(rare, rare)),
            save.copy(gemBag = listOf(other)),
            save.copy(gemBag = listOf(rare.copy(locked = true))),
            save.copy(gemPresets = listOf(mapOf(slot to listOf(rare.copy(locked = true))))),
            save.copy(gemPresets = listOf(mapOf(slot to listOf(other)))),
            save.copy(gemPresets = listOf(mapOf(EquipSlot.BOOTS to listOf(rare)))),
            save.copy(potions = 19),
        )) {
            val result = catalog.refineOwnedGem(invalid, shown, confirmed = true)
            assertFalse(result.success)
            assertSame(invalid, result.updatedSave)
            assertNull(result.pendingRefine)
        }
        for (invalid in listOf(gem("cd", grade = 4), gem("cd", uid = ""))) {
            val state = save.copy(gemBag = listOf(invalid))
            assertSame(state, catalog.refineOwnedGem(state, invalid).updatedSave)
        }
        val rolled = catalog.refineOwnedGem(save, shown, confirmed = true, rng = rng)
        assertTrue(rolled.success)
        val stale = catalog.refineOwnedGem(rolled.updatedSave, shown, confirmed = true)
        assertSame(rolled.updatedSave, stale.updatedSave)
        assertFalse(stale.success)
    }
}
