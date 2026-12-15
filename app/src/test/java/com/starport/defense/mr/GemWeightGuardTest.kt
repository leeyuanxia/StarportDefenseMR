package com.starport.defense.mr

import com.starport.defense.mr.data.PlayerSaveCodec
import com.starport.defense.mr.domain.catalog.*
import com.starport.defense.mr.domain.model.*
import kotlin.random.Random
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GemWeightGuardTest {
    private val catalog = StarportCatalog
    private val fresh = catalog.freshStarterSaveState(100L).copy(potions = 120)
    private fun item(k: String, rank: Int = 7, uid: String = k) =
        catalog.createGemFromTemplate(catalog.affixByKey.getValue(k), rank, uid)
    private fun reload(s: PlayerSaveState) = PlayerSaveCodec.fromJson(JSONObject(PlayerSaveCodec.toJson(s).toString()))

    @Test fun thresholdUsesRawGradeSpecificWeightNotLegacyCoreFlagsOrProbability() {
        assertTrue(GemSynthesis.isRareWeight(0.0))
        assertTrue(GemSynthesis.isRareWeight(39.0))
        assertTrue(GemSynthesis.isRareWeight(39.999))
        assertFalse(GemSynthesis.isRareWeight(40.0))
        assertFalse(GemSynthesis.isRareWeight(40.001))
        assertFalse(GemSynthesis.requiresConfirmation(item("opening_draft").copy(isCore = true)))
        assertFalse(GemSynthesis.requiresConfirmation(item("hp_pct_dmg")))
        assertTrue(GemSynthesis.requiresConfirmation(item("pct_crit").copy(isCore = false, rollTier = GemRollTier.NORMAL)))
        assertFalse(GemSynthesis.requiresConfirmation(item("ignore_dr", 6)))
        assertTrue(GemSynthesis.requiresConfirmation(item("ignore_dr", 7)))
        assertTrue(GemSynthesis.requiresConfirmation(item("pierce", 4)))
        assertFalse(GemSynthesis.requiresConfirmation(item("pierce", 7)))
    }

    @Test fun allActiveRanksHaveConfiguredWeightsAndConsistentGuards() {
        val count = mutableListOf<Double>()
        for (t in catalog.affixPool) for (r in t.valuesByRarity.keys.filter { it >= 5 }) {
            val w = GemPlanData.weights.getValue(r).getValue(t.slot).getValue(t.key)
            val gem = item(t.key, r)
            assertEquals(w, GemSynthesis.weight(gem), 0.0)
            val s = fresh.copy(gemBag = listOf(gem))
            val owned = GemInventory.collect(s).single { it.gem.uid == gem.uid }
            assertEquals(w < 40, GemFilter.RARE.matches(owned))
            val result = catalog.refineOwnedGem(s, gem, rng = Random(712))
            assertEquals(t.key, w < 40, result.guardGem != null)
            if (w < 40) {
                assertSame(s, result.updatedSave)
                assertNull(result.pendingRefine)
                val committed = catalog.refineOwnedGem(s, result.guardGem!!, confirmed = true, rng = Random(712))
                assertTrue(committed.success)
                assertEquals(120 - catalog.refineStoneCost(r), committed.updatedSave.potions)
            } else assertTrue(result.success)
            count += w
        }
        assertEquals(675, count.size)
        assertEquals(27, count.count { it < 40 })
        assertEquals(7, count.count { it == 40.0 })
    }

    @Test fun allPresetsMustReleaseTheGemAndRepeatingRechecksOwnershipAndSpareProtection() {
        val gem = item("instakill").copy(colIndex = 0)
        var s = fresh.copy(gemPresets = List(3) { mapOf(gem.slot to listOf(gem)) })
        for (i in 0..2) {
            s = s.copy(activePreset = i)
            assertSame(s, catalog.applyPermanentGemRefine(s, i, gem.slot, 0, confirmed = true).updatedSave)
            assertSame(s, catalog.refineOwnedGem(s, gem, confirmed = true).updatedSave)
            s = checkNotNull(GemInventory.unequip(s, gem.slot, 0)).save
        }
        val loose = s.gemBag.single()
        val receipt = PendingRefine(-1, loose.slot, -1, loose.copy(affixKey="wind_pct"), loose, loose.affixKey,
            loose.shortLabel, loose.fullName, loose.value, newIsCore = false)
        val repeat = catalog.refineOwnedGem(s, loose, receipt)
        assertSame(s, repeat.updatedSave)
        assertNotNull(repeat.guardGem)
        val usedAgain = checkNotNull(GemInventory.equip(s, gem.uid, 0)).save
        assertSame(usedAgain, catalog.refineOwnedGem(usedAgain, loose, receipt, confirmed = true).updatedSave)
        val spare = s.copy(gemPresets = listOf(mapOf(gem.slot to listOf(gem.copy(uid = "twin")))))
        val direct = catalog.refineOwnedGem(spare, loose, receipt, rng = Random(12))
        assertTrue(direct.success)
        assertNull(direct.guardGem)
        assertEquals(spare.gemPresets, direct.updatedSave.gemPresets)
        val confirmed = catalog.refineOwnedGem(s, repeat.guardGem!!, receipt, true, Random(12))
        assertTrue(confirmed.success)
        assertEquals(100, confirmed.updatedSave.potions)
        assertEquals(direct.updatedSave.gemBag, confirmed.updatedSave.gemBag)
        assertFalse(catalog.refineOwnedGem(confirmed.updatedSave, loose, receipt, true).success)
    }

    @Test fun mergeProtectsOnlyInputsBelowFortyAndCanSpareThem() {
        val rare = item("pct_crit_ag", 6)
        val ordinary = List(5) { item("ignore_dr", 6, "normal$it") }
        val s = fresh.copy(gemBag = ordinary + rare)
        val shown = GemSynthesis.preview(s)
        assertEquals(listOf(rare), shown.protectedGems)
        assertNull(GemSynthesis.merge(s, shown))
        assertEquals(2, GemSynthesis.merge(s, shown, confirmRare=true)!!.created.size)
        val safe = GemSynthesis.preview(s, spareRare=true)
        assertTrue(safe.protectedGems.isEmpty())
        assertTrue(rare in GemSynthesis.merge(s, safe, spareRare=true)!!.save.gemBag)
        assertTrue(GemSynthesis.preview(s.copy(gemBag = ordinary)).protectedGems.isEmpty())
    }

    @Test fun retiredArmguardFragmentSurvivesOldSavesButNeverEntersNewPools() {
        val discontinued = item("barrage_frag_ag")
        assertTrue(GemSynthesis.requiresConfirmation(discontinued))
        assertTrue(catalog.affixPool.none { it.key == discontinued.affixKey })
        assertTrue(catalog.affixPool.any { it.key == "barrage_frag_p" })
        val saved = reload(fresh.copy(gemBag = listOf(discontinued)))
        val restored = saved.gemBag.single()
        assertEquals(discontinued.uid, restored.uid)
        assertEquals(discontinued.affixKey, restored.affixKey)
        val guard = catalog.refineOwnedGem(saved, restored)
        assertEquals(restored, guard.guardGem)
        assertSame(saved, guard.updatedSave)
        val next = catalog.refineOwnedGem(saved, restored, confirmed=true, rng=Random(329))
        assertNotEquals(discontinued.affixKey, next.updatedSave.gemBag.single().affixKey)
        assertEquals(100, next.updatedSave.potions)
    }
}
