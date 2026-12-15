package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.domain.model.CosmeticCategory
import com.starport.defense.mr.domain.model.CosmeticItem
import java.util.Locale
import kotlin.random.Random

/** Permanent collection groups. Contents and odds never depend on the player's inventory. */
object CollectionBoxes {
    data class Box(
        val id: String,
        val label: String,
        val category: CosmeticCategory,
        val generation: Int,
        val items: List<CosmeticItem>,
        val cost: Int,
    )

    private val generationNames = listOf("纪念", "一代", "二代", "三代", "四代", "五代", "六代", "七代")

    private val walls by lazy {
        StarportCatalog.activeCosmetics.filter { it.category == CosmeticCategory.WALL }
    }

    /** Weekly rewards include the starter fortress so even implicit 1★ gifts can rank up. */
    val yellowWalls: List<CosmeticItem> by lazy { walls.filter { WallCatalog.isYellow(it.id) } }

    // Use catalog IDs. A model may have a different prefix or be replaced in a later build.
    fun weight(item: CosmeticItem): Int = when (item.id) {
        "skin_cryo_g4" -> 1
        else -> 2
    }

    val boxes: List<Box> by lazy {
        buildList {
            for (category in listOf(CosmeticCategory.COMMANDER, CosmeticCategory.CORE)) {
                val catalog = StarportCatalog.activeCosmetics.filter { it.category == category }
                val series = catalog.groupBy { it.generation to it.isPrismatic }
                for (key in series.keys.sortedWith(compareBy({ if (it.first == 0) Int.MAX_VALUE else it.first }, { it.second }))) {
                    addAll(group(category, key.first, key.second, series.getValue(key)))
                }
            }
            for (wall in walls.filterNot { WallCatalog.isYellow(it.id) }.sortedBy { it.isPrismatic }) {
                val quality = if (wall.isPrismatic) "炫彩" else "红色"
                add(Box(
                    id = "select_${wall.id}",
                    label = "${quality}城墙 · ${wall.name.removePrefix("炫彩·")}",
                    category = wall.category,
                    generation = wall.generation,
                    items = listOf(wall),
                    cost = if (wall.isPrismatic) 15 else 4,
                ))
            }
        }
    }

    private fun group(
        category: CosmeticCategory, generation: Int, prism: Boolean, catalog: List<CosmeticItem>,
    ): List<Box> {
        val skin = category == CosmeticCategory.COMMANDER
        val kind = if (skin) "skin" else "core"
        val title = if (skin) "时装" else "核心"
        val series = when {
            prism -> "prism"
            generation == 0 -> "memorial"
            else -> "g$generation"
        }
        val prefix = if (prism) "炫彩" else generationNames.getOrElse(generation) { "${generation}代" }
        val cost = when {
            prism -> if (skin) 50 else 30
            generation == 1 -> if (skin) 5 else 3
            else -> if (skin) 7 else 5
        }
        // Prismatic collectibles have generation 0, separate from the random memorial boxes.
        if (prism || generation >= 5) return catalog.map { item ->
            Box("${kind}_${series}_${item.id}", "$prefix$title · ${item.name.substringBefore('·')}",
                category, generation, listOf(item), cost)
        }
        // Stable sort keeps the original skill order within each quality. For a short final
        // box borrow ordinary items of that quality first.
        val ordered = catalog.sortedBy { it.coreTier }
        return ordered.chunked(3).mapIndexed { index, chunk ->
            val items = if (chunk.size == 3 || catalog.size == 1) chunk else {
                val fill = ordered.filter { candidate ->
                    weight(candidate) == 2 && chunk.none { it.id == candidate.id }
                }.sortedBy { it.coreTier != chunk.last().coreTier }
                chunk + fill.take(3 - chunk.size)
            }
            val number = (index + 1).toString().padStart(2, '0')
            Box("${kind}_${series}_$number", "$prefix$title · $number", category, generation, items, cost)
        }
    }

    fun containing(itemId: String): Box? = boxes.firstOrNull { box -> box.items.any { it.id == itemId } }

    fun pick(box: Box, rng: Random): CosmeticItem {
        if (box.items.size == 1) return box.items.single()
        var ticket = rng.nextInt(box.items.sumOf(::weight))
        for (item in box.items) {
            ticket -= weight(item)
            if (ticket < 0) return item
        }
        error("Invalid box ticket for ${box.id}")
    }

    fun percent(box: Box, item: CosmeticItem): String {
        if (box.items.none { it.id == item.id }) return "0%"
        val total = box.items.sumOf(::weight)
        val points = weight(item) * 100
        return if (points % total == 0) "${points / total}%"
        else String.format(Locale.ROOT, "%.2f%%", points.toDouble() / total)
    }
}
