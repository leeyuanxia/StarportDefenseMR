package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.domain.model.GemAffixTemplate
import kotlin.random.Random

/** A fixed budget for each family on an eligible socket. Natural loot uses its own weights. */
object RefineOdds {
    private val percentKeys = setOf(
        "hp_pct_dmg", "pct_crit", "pct_crit_ag", "pct_crit_g", "pct_crit_p",
        "airstrike_pct", "elec_burn_pct", "thermo_pct", "wind_pct", "laser_pct",
    )
    fun isPercent(key: String) = key in percentKeys

    // Slots that cannot roll a family return its entire budget to ordinary affixes.
    fun choose(pool: List<GemAffixTemplate>, rng: Random): GemAffixTemplate {
        require(pool.isNotEmpty())
        val ticket = rng.nextInt(10_000)
        val special = when (ticket) {
            in 0..49 -> pool.filter { isPercent(it.key) }
            in 50..199 -> pool.filter { it.key == "instakill" }
            in 200..299 -> pool.filter { it.key == "teleport" }
            else -> emptyList()
        }
        val candidates = special.ifEmpty {
            pool.filterNot { isPercent(it.key) || it.key == "instakill" || it.key == "teleport" }
        }
        return StarportCatalog.pickWeightedAffix(candidates.ifEmpty { pool }, rng)
    }
}
