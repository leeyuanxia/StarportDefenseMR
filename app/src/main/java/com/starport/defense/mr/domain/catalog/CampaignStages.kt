package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.domain.model.Biome
import com.starport.defense.mr.domain.model.EnemySpec
import com.starport.defense.mr.domain.model.MoveLayer
import com.starport.defense.mr.domain.model.StageMutator
import com.starport.defense.mr.domain.model.StageMutator.*
import com.starport.defense.mr.domain.model.StageSpec

/** Chapter themes supply environmental modifiers only. Rosters and ordered events come from the table. */
private data class Region(val biome: Biome, val primary: StageMutator? = null, val secondary: StageMutator? = null)

private val regions = listOf(
    Region(Biome.SWARM),
    Region(Biome.SILICA),
    Region(Biome.SWARM, SWARM_SURGE),
    Region(Biome.SILICA, FLAME_BASTION),
    Region(Biome.AEGIS, REGEN_SHIELD),
    Region(Biome.VOID, FROST_RESIST),
    Region(Biome.SWARM, RAPID_REGEN, SWARM_SURGE),
    Region(Biome.SILICA, FROST_RESIST, FLAME_BASTION),
    Region(Biome.AEGIS, AIR_SUPERIORITY, REGEN_SHIELD),
    Region(Biome.VOID, REGEN_SHIELD, FRENZY),
    Region(Biome.SWARM, VAMPIRIC, ELITE_PRESSURE),
    Region(Biome.SILICA, REGEN_SHIELD, FLAME_BASTION),
    Region(Biome.AEGIS, AIR_SUPERIORITY, ELITE_PRESSURE),
    Region(Biome.VOID, VAMPIRIC, ELITE_PRESSURE),
    Region(Biome.SWARM, SWARM_SURGE, RAPID_REGEN),
    Region(Biome.SILICA, FLAME_BASTION, ELITE_PRESSURE),
    Region(Biome.AEGIS, REGEN_SHIELD, FRENZY),
    Region(Biome.VOID, VAMPIRIC, FROST_RESIST),
    Region(Biome.SWARM, REGEN_SHIELD, ELITE_PRESSURE),
    Region(Biome.VOID, REGEN_SHIELD, RAPID_REGEN),
    Region(Biome.AEGIS, AIR_SUPERIORITY, FROST_RESIST),
    Region(Biome.SILICA, REGEN_SHIELD, FROST_RESIST),
    Region(Biome.VOID, VAMPIRIC, ELITE_PRESSURE),
    Region(Biome.AEGIS, FRENZY, AIR_SUPERIORITY),
    Region(Biome.VOID, FROST_RESIST, ELITE_PRESSURE),
    Region(Biome.SILICA, REGEN_SHIELD, FLAME_BASTION),
    Region(Biome.SWARM, AIR_SUPERIORITY, SWARM_SURGE),
    Region(Biome.SILICA, ELITE_PRESSURE, FRENZY),
    Region(Biome.AEGIS, FLAME_BASTION, REGEN_SHIELD),
    Region(Biome.VOID, REGEN_SHIELD, RAPID_REGEN),
)

internal data class StageRow(
    val id: Int, val chapter: String, val title: String, val tag: String,
    val normals: List<String>, val weights: List<Int>, val elites: List<String>, val bosses: List<String>,
    val hint: String,
) {
    fun spec(enemies: Map<String, EnemySpec>, power: Int): StageSpec {
        val region = regions[(id - 1) / 5]
        val units = (normals + elites + bosses).map(enemies::getValue)
        val flying = units.any { it.layer == MoveLayer.FLYING }
        val effects = buildList {
            // No attack-to-heal mutator before stage 30. Aerial modifiers require an actual flier.
            if (id == 30) add(VAMPIRIC) else region.primary?.let { add(it) }
            if (bosses.size == 2) add(DUAL_BOSS)
            else if (id > 50 || (id > 30 && (id - 1) % 5 >= 3)) region.secondary?.let { add(it) }
            if (!flying && remove(AIR_SUPERIORITY)) add(if (FROST_RESIST in this) FRENZY else FROST_RESIST)
        }
        val weak = units.flatMap { it.weakElements }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.take(3).joinToString(" / ") { it.key.displayName }
        val threats = units.asReversed().map { it.immuneLabel }
            .filterNot { it == "无特殊抗性" }.distinct().take(2)
        return StageSpec(
            id = id, name = "第 $id 关 · $title", biome = region.biome, waves = 20, recommendedPower = power,
            minions = normals, minionWeights = weights, eliteIds = elites, bossIds = bosses,
            eliteId = elites.firstOrNull().orEmpty(), bossId = bosses.firstOrNull().orEmpty(),
            chapterName = chapter, stageTag = tag, counterHint = hint, weakSummary = weak,
            immuneSummary = threats.joinToString(" / ").ifEmpty { "无特殊抗性" },
            drops = listOf("星币", "宝石", "图纸"),
            mutators = effects,
        )
    }
}
