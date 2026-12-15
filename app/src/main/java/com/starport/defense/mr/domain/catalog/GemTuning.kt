package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.domain.model.GemAffixTemplate
import kotlin.random.Random

/** A plan overrides individual quality levels, never the inventory or natural loot weights. */
internal data class GemEdit(
    val key: String,
    val rarity: Int,
    val value: Float? = null,
    val secondary: Float? = null,
    val label: String? = null,
    val text: String? = null,
)

internal object GemTuning {
    private val edits by lazy { GemPlanData.effects.groupBy { it.key } }

    fun apply(base: GemAffixTemplate): GemAffixTemplate {
        val changes = edits[base.key] ?: return base
        val values = base.valuesByRarity.toMutableMap()
        val extras = base.secondaryByRarity.toMutableMap()
        val labels = base.shortLabelByRarity.toMutableMap()
        val texts = base.effectTextByRarity.toMutableMap()
        for (edit in changes) {
            require(edit.rarity in values)
            edit.value?.let { values[edit.rarity] = it }
            edit.secondary?.let { extras[edit.rarity] = it }
            edit.label?.let { labels[edit.rarity] = it }
            edit.text?.let { texts[edit.rarity] = it }
        }
        return base.copy(
            baseValue = values.getValue(base.maxRarity), shortLabel = labels.getValue(base.maxRarity),
            fullName = texts.getValue(base.maxRarity), valuesByRarity = values, secondaryByRarity = extras,
            shortLabelByRarity = labels, effectTextByRarity = texts,
        )
    }

    private fun family(key: String) = when {
        RefineOdds.isPercent(key) -> "percent"
        key == "instakill" || key == "teleport" -> key
        else -> "ordinary"
    }

    /** V2 plans use one relative weight per affix, including special effects.
     * The caller has already excluded the current affix and conflicts across all shared presets.
     * A disabled or missing key stays out of both the draw and the animation. */
    fun weightedDistribution(pool: List<GemAffixTemplate>, weights: Map<String, Double>): Map<String, Double> {
        val eligible = mutableMapOf<String, Double>()
        for (affix in pool) {
            val weight = weights[affix.key] ?: continue
            if (weight.isFinite() && weight > 0.0) eligible[affix.key] = weight
        }
        // Rescale first so even large finite weights cannot overflow the denominator.
        val peak = eligible.values.maxOrNull() ?: return emptyMap()
        val sum = eligible.values.sumOf { it / peak }
        return eligible.mapValues { (_, weight) -> 100.0 * (weight / peak) / sum }
    }

    // V1 plans store the complete, pre-exclusion distribution of each edited slot and rarity.
    // A filtered special pool keeps its share if at least one member is left. If empty,
    // ordinary rolls inherit it. An explicitly zero entry is never a fallback.
    fun distribution(pool: List<GemAffixTemplate>, base: Map<String, Double>): Map<String, Double> {
        val totals = mutableMapOf<String, Double>()
        for ((key, chance) in base) {
            require(chance.isFinite() && chance >= 0.0)
            val group = family(key)
            totals[group] = totals.getOrDefault(group, 0.0) + chance
        }
        val valid = pool.map { it.key }.filter { (base[it] ?: 0.0) > 0.0 }.groupBy(::family)
        if (valid.isEmpty()) return emptyMap()
        val special = valid.keys.filter { it != "ordinary" }.sumOf { totals.getValue(it) }
        val result = mutableMapOf<String, Double>()
        for ((group, keys) in valid) {
            val budget = when {
                group == "ordinary" -> (100.0 - special).coerceAtLeast(0.0)
                "ordinary" !in valid -> totals.getValue(group) * 100.0 / special
                else -> totals.getValue(group)
            }
            val sum = keys.sumOf { base.getValue(it) }
            for (k in keys) if (budget > 0.0) result[k] = base.getValue(k) * budget / sum
        }
        return result
    }

    fun draw(pool: List<GemAffixTemplate>, chance: Map<String, Double>, rng: Random): GemAffixTemplate? {
        if (chance.isEmpty()) return null
        var point = rng.nextDouble() * chance.values.sum()
        var last: GemAffixTemplate? = null
        for (item in pool) {
            val weight = chance[item.key] ?: continue
            if (weight <= 0.0) continue
            last = item
            point -= weight
            if (point < 0.0) return item
        }
        return last
    }
}
