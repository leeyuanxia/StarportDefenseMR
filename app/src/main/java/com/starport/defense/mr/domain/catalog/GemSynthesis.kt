package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.domain.model.GemAffixTemplate
import com.starport.defense.mr.domain.model.GemItem
import com.starport.defense.mr.domain.model.PlayerSaveState
import java.util.UUID
import kotlin.random.Random

/** One click consumes exactly one generation. Always revalidate the displayed inputs at commit. */
object GemSynthesis {
    const val SIZE = 3
    const val RESULT_ID = "gem_merge"

    data class Plan(val inputs: List<GemItem>) {
        val count: Int get() = inputs.size / SIZE
        val protectedGems = inputs.filter(::requiresConfirmation)
    }

    data class Result(val save: PlayerSaveState, val created: List<GemItem>)

    const val RARE_WEIGHT = 40.0

    /** Protection uses the raw weight, independent of the available draw pool. */
    fun weight(gem: GemItem): Double {
        if (gem.affixKey in StarportCatalog.retiredAffixes) return 0.0
        val configured = GemPlanData.weights[gem.rarity]?.get(gem.slot)?.get(gem.affixKey)
        return configured ?: StarportCatalog.affixByKey[gem.affixKey]?.rollWeight?.toDouble()
            ?: gem.rollTier.weight.toDouble()
    }

    internal fun isRareWeight(weight: Double): Boolean = weight < RARE_WEIGHT

    fun requiresConfirmation(gem: GemItem): Boolean = isRareWeight(weight(gem))

    /** Legacy saves may contain the same UID in several columns or in both bag and presets. */
    fun lockedIds(save: PlayerSaveState): Set<String> = buildSet {
        for (gem in save.gemBag) if (gem.locked) add(gem.uid)
        for (preset in save.gemPresets) for (row in preset.values) {
            for (gem in row) if (gem.locked) add(gem.uid)
        }
    }

    fun toggleLock(save: PlayerSaveState, uid: String): PlayerSaveState {
        if (uid.isBlank()) return save
        val lock = uid !in lockedIds(save)
        fun change(g: GemItem) = if (g.uid == uid) g.copy(locked = lock) else g
        return save.copy(
            gemBag = save.gemBag.map(::change),
            gemPresets = save.gemPresets.map { preset ->
                preset.mapValues { (_, row) -> row.map(::change) }
            },
        )
    }

    fun preview(save: PlayerSaveState, spareRare: Boolean = false): Plan {
        val reserved = mutableSetOf<String>()
        for (preset in save.gemPresets) for (row in preset.values) {
            for (gem in row) reserved.add(gem.uid)
        }
        val seen = mutableSetOf<String>()
        for (gem in save.gemBag) {
            if (gem.locked || gem.uid.isBlank() || !seen.add(gem.uid)) reserved.add(gem.uid)
        }
        val buckets = save.gemBag.asSequence()
            .filter { it.uid !in reserved && it.rarity in 1..6 }
            .filterNot { spareRare && requiresConfirmation(it) }
            .groupBy { it.slot to it.rarity }
        val inputs = buildList {
            for (bucket in buckets.values) {
                val used = bucket.size / SIZE * SIZE
                if (used == 0) continue
                // Leave the most valuable gems out whenever a group can be formed without them.
                if (used == bucket.size) addAll(bucket)
                else {
                    val (rare, ordinary) = bucket.partition(::requiresConfirmation)
                    addAll(ordinary.take(used))
                    if (used > ordinary.size) addAll(rare.take(used - ordinary.size))
                }
            }
        }
        return Plan(inputs)
    }

    fun merge(
        save: PlayerSaveState,
        shown: Plan,
        confirmRare: Boolean = false,
        spareRare: Boolean = false,
        rng: Random = Random.Default,
    ): Result? = mergeWithWeights(save, shown, GemPlanData.synthesisWeights, confirmRare, spareRare, rng)

    private class OutputPool(slot: EquipSlot, rarity: Int, weights: Map<String, Double>) {
        val candidates: List<GemAffixTemplate> = StarportCatalog.gemAffixesFor(slot, rarity)
        val chances = GemTuning.weightedDistribution(candidates, weights)
    }

    internal fun mergeWithWeights(
        save: PlayerSaveState,
        shown: Plan,
        weights: Map<Int, Map<EquipSlot, Map<String, Double>>>,
        confirmRare: Boolean = false,
        spareRare: Boolean = false,
        rng: Random = Random.Default,
    ): Result? {
        if (shown.count == 0 || shown != preview(save, spareRare)) return null
        if (shown.protectedGems.isNotEmpty() && !confirmRare) return null
        // Prepare each finished grade once, before rolling any part of a mixed batch.
        // Every affix is eligible, even when equipped or present on a consumed gem.
        val pools = mutableMapOf<Pair<EquipSlot, Int>, OutputPool>()
        for (i in 0 until shown.count) {
            val source = shown.inputs[i * SIZE]
            val rarity = source.rarity + 1
            if (rarity < 5) continue
            pools.getOrPut(source.slot to rarity) {
                val configured = weights[rarity]?.get(source.slot) ?: return null
                OutputPool(source.slot, rarity, configured).also { if (it.chances.isEmpty()) return null }
            }
        }
        val consumed = shown.inputs.mapTo(hashSetOf()) { it.uid }
        val batch = UUID.randomUUID().toString()
        val created = List(shown.count) { i ->
            val source = shown.inputs[i * SIZE]
            val uid = "merge_${batch}_$i"
            val rarity = source.rarity + 1
            if (rarity < 5) {
                StarportCatalog.rollGem(rarity, source.slot, uid, rng)
            } else {
                val pool = pools.getValue(source.slot to rarity)
                val affix = GemTuning.draw(pool.candidates, pool.chances, rng) ?: return null
                StarportCatalog.createGemFromTemplate(affix, rarity, uid)
            }
        }
        val bag = save.gemBag.filterNot { it.uid in consumed } + created
        return Result(save.copy(gemBag = bag, mergeableBagGems = bag.size), created)
    }
}
