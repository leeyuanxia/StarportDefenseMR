package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.GemTuning
import com.starport.defense.mr.domain.catalog.StarportCatalog
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class GemTuningTest {
    private val base = mapOf("hp_pct_dmg" to 0.1, "pct_crit" to 0.4, "cd" to 19.5, "pierce" to 80.0, "opening_draft" to 0.0)
    private fun pool(vararg keys: String) = keys.map { StarportCatalog.affixByKey.getValue(it) }

    @Test fun fullyEligiblePoolHasTheEditedOddsAndZeroNeverRolls() {
        val weights = GemTuning.distribution(pool(*base.keys.toTypedArray()), base)
        assertEquals(100.0, weights.values.sum(), 1e-8)
        for ((key, p) in base) assertEquals(p, weights[key] ?: 0.0, 1e-8)
        val disabled = pool("opening_draft")
        assertNull(GemTuning.draw(disabled, GemTuning.distribution(disabled, base), Random(1)))
    }

    @Test fun exclusionsKeepSpecialBudgetOrRefundOrdinaryGems() {
        val left = GemTuning.distribution(pool("pct_crit", "pierce", "opening_draft"), base)
        assertEquals(0.5, left.getValue("pct_crit"), 1e-8)
        assertEquals(99.5, left.getValue("pierce"), 1e-8)
        assertEquals(100.0, GemTuning.distribution(pool("cd"), base).getValue("cd"), 1e-8)
        assertEquals(100.0, GemTuning.distribution(pool("pct_crit"), base).getValue("pct_crit"), 1e-8)
    }

    @Test fun rollHonorsNonDefaultRatesOnSharedItems() {
        val items = pool("hp_pct_dmg", "pct_crit", "pierce", "cd")
        val weights = GemTuning.distribution(items, mapOf("hp_pct_dmg" to 25.0, "cd" to 75.0))
        val rng = Random(20261214)
        val draws = List(10000) { GemTuning.draw(items, weights, rng)!!.key }
        assertTrue(draws.all { it == "hp_pct_dmg" || it == "cd" })
        assertTrue(draws.count { it == "hp_pct_dmg" } in 2300..2700)
    }

    @Test fun weightsCanExceedOneHundredAndMixSpecialWithOrdinaryAffixes() {
        val items = pool("hp_pct_dmg", "cd", "pierce")
        val weights = mapOf("hp_pct_dmg" to 40.0, "cd" to 60.0, "pierce" to 5.0)
        val result = GemTuning.weightedDistribution(items, weights)
        assertEquals(100.0, result.values.sum(), 1e-10)
        for ((key, w) in weights) assertEquals(w * 100 / 105, result.getValue(key), 1e-10)
        val scaled = GemTuning.weightedDistribution(items, weights.mapValues { it.value / 20.0 })
        for ((key, chance) in result) assertEquals(chance, scaled.getValue(key), 1e-10)
    }

    @Test fun exclusionsRenormalizeAcrossFamiliesAndNeverReviveZeroWeights() {
        val weights = mapOf("hp_pct_dmg" to 0.125, "pct_crit" to 40.0, "cd" to 0.375, "pierce" to 0.0)
        val result = GemTuning.weightedDistribution(pool("hp_pct_dmg", "cd", "pierce"), weights)
        assertEquals(setOf("hp_pct_dmg", "cd"), result.keys)
        assertEquals(25.0, result.getValue("hp_pct_dmg"), 1e-10)
        assertEquals(75.0, result.getValue("cd"), 1e-10)
        val last = pool("hp_pct_dmg", "pierce")
        assertEquals(mapOf("hp_pct_dmg" to 100.0), GemTuning.weightedDistribution(last, weights))
        val disabled = pool("pierce", "opening_draft")
        val empty = GemTuning.weightedDistribution(disabled, weights)
        assertTrue(empty.isEmpty())
        assertNull(GemTuning.draw(disabled, empty, Random(37)))
        assertTrue(GemTuning.weightedDistribution(emptyList(), weights).isEmpty())
    }

    @Test fun looseRollExcludesItselfAndZeroWeightsButCanDuplicateAnEquippedEffect() {
        val catalog = StarportCatalog
        val gem = catalog.createGemFromTemplate(catalog.affixByKey.getValue("cd"), 7, "source")
        val equipped = catalog.createGemFromTemplate(catalog.affixByKey.getValue("hp_pct_dmg"), 7, "other", 0)
        val save = catalog.freshStarterSaveState(100L).copy(
            potions = 20,
            gemBag = listOf(gem),
            mergeableBagGems = 1,
            gemPresets = List(3) { mapOf(gem.slot to listOf(equipped)) },
        )
        fun roll(weights: Map<String, Double>) = catalog.refineByUid(save, gem, null, true, Random(37), 0, 0, weights)
        val blocked = mapOf("cd" to 80.0, "hp_pct_dmg" to 0.0, "pierce" to 0.0)
        for (weights in listOf(blocked, blocked.mapValues { 0.0 }, emptyMap())) {
            val denied = roll(weights)
            assertFalse(denied.success)
            assertSame(save, denied.updatedSave)
            assertNull(denied.pendingRefine)
        }
        for (key in listOf("pierce", "hp_pct_dmg")) {
            val allowed = roll(blocked + (key to 0.125))
            assertTrue(allowed.success)
            assertEquals(0, allowed.updatedSave.potions)
            assertEquals(key, allowed.pendingRefine?.newAffixKey)
            assertEquals(key, allowed.updatedSave.gemBag.single().affixKey)
            assertEquals(save.gemPresets, allowed.updatedSave.gemPresets)
        }
    }
}
