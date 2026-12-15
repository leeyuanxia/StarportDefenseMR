package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.GemPlanData
import com.starport.defense.mr.domain.catalog.GemSynthesis
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.domain.model.GemItem
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class GemSynthesisWeightsTest {
    private val catalog = StarportCatalog
    private val base = catalog.freshStarterSaveState(100L)
    private fun inputs(rank: Int, key: String, groups: Int = 1): List<GemItem> =
        List(groups * GemSynthesis.SIZE) { i ->
            catalog.createGemFromTemplate(catalog.affixByKey.getValue(key), rank, "${key}_${rank}_$i")
        }

    private class Points(values: List<Double>) : Random() {
        private val points = values.iterator()
        override fun nextBits(bitCount: Int): Int = error("unexpected random draw")
        override fun nextDouble(): Double = points.next()
    }

    @Test fun everyFinishedWeightIntervalInAllEighteenPoolsUsesTheAppliedPlan() {
        // Hit both edges of every interval without depending on statistical tolerances.
        for (rank in 5..7) for (slot in EquipSlot.entries) {
            val weights = GemPlanData.weights.getValue(rank).getValue(slot)
            val eligible = catalog.affixPool.filter {
                it.slot == slot && rank in it.valuesByRarity && weights.getValue(it.key) > 0.0
            }
            val sum = eligible.sumOf { weights.getValue(it.key) }
            var before = 0.0
            val points = eligible.flatMap { affix ->
                val w = weights.getValue(affix.key)
                val start = before
                before += w
                listOf((start + w * .00001) / sum, (start + w * .99999) / sum)
            }
            val material = catalog.gemAffixesFor(slot, rank - 1).first()
            val save = base.copy(gemBag = inputs(rank - 1, material.key, points.size))
            val made = checkNotNull(GemSynthesis.merge(save, GemSynthesis.preview(save),
                confirmRare = true, rng = Points(points)))
            assertEquals(eligible.flatMap { listOf(it.key, it.key) }, made.created.map { it.affixKey })
            assertEquals(made.created, made.save.gemBag)
            assertEquals(made.created.size, made.created.distinctBy { it.uid }.size)
            for (gem in made.created) {
                assertEquals(slot, gem.slot)
                assertEquals(rank, gem.rarity)
                assertEquals(catalog.createGemFromTemplate(catalog.affixByKey.getValue(gem.affixKey), rank, gem.uid), gem)
            }
        }
    }

    @Test fun equippedAndConsumedAffixesStayEligibleWhileZeroAndWrongGradeStayOut() {
        val worn = catalog.createGemFromTemplate(catalog.affixByKey.getValue("cd"), 5, "worn", 0)
        val save = base.copy(gemBag = inputs(4, "cd", 2),
            gemPresets = List(3) { mapOf(worn.slot to listOf(worn)) })
        val weights = mapOf(5 to mapOf(worn.slot to mapOf(
            "cd" to 0.25, "pierce" to 0.0, "hp_pct_dmg" to 5000.0, "ignore_dr" to 5000.0,
        )))
        val made = checkNotNull(GemSynthesis.mergeWithWeights(save, GemSynthesis.preview(save), weights,
            confirmRare = true, rng = Points(listOf(0.0, .999999))))
        assertEquals(listOf("cd", "cd"), made.created.map { it.affixKey })
        assertTrue(made.created.all { it.rarity == 5 && it.slot == worn.slot })
        assertEquals(save.gemPresets, made.save.gemPresets)
    }

    @Test fun oneUnavailableOutputRejectsTheWholeBatchBeforeAnyDraw() {
        val bag = inputs(1, "cd") + inputs(4, "cd") + inputs(6, "ignore_dr")
        val save = base.copy(gemBag = bag)
        val plan = GemSynthesis.preview(save)
        assertEquals(3, plan.count)
        val plan5 = mapOf(5 to mapOf(EquipSlot.HELMET to mapOf("cd" to 100.0)))
        val disabled = mapOf("ignore_dr" to 0.0, "barrage_frag_ag" to 100.0)
        for (weights in listOf(plan5, plan5 + (7 to mapOf(EquipSlot.ARMGUARD to disabled)))) {
            assertNull(GemSynthesis.mergeWithWeights(save, plan, weights, confirmRare = true, rng = Points(emptyList())))
            assertEquals(bag, save.gemBag)
            assertEquals(plan, GemSynthesis.preview(save))
        }
    }

    @Test fun lowerGradesKeepTheOriginalNaturalRollSequence() {
        val bag = (1..3).flatMap { rank ->
            EquipSlot.entries.flatMap { slot -> inputs(rank, catalog.gemAffixesFor(slot, rank).first().key, 2) }
        }
        val save = base.copy(gemBag = bag)
        val plan = GemSynthesis.preview(save)
        val made = checkNotNull(GemSynthesis.merge(save, plan, confirmRare = true, rng = Random(923)))
        val expected = Random(923)
        assertEquals(36, made.created.size)
        for ((index, output) in made.created.withIndex()) {
            val material = plan.inputs[index * GemSynthesis.SIZE]
            assertEquals(catalog.rollGem(material.rarity + 1, material.slot, output.uid, expected), output)
        }
    }
}
