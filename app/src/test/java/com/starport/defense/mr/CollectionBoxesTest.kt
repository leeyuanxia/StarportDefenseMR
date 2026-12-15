package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.CollectionBoxes
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.WallCatalog
import com.starport.defense.mr.domain.model.CosmeticCategory
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class CollectionBoxesTest {
    private val boxes = CollectionBoxes.boxes
    private val rare = setOf("skin_cryo_g4")

    @Test fun everyActiveItemIsCoveredWithoutMixingSeriesOrCategories() {
        assertEquals(boxes.size, boxes.distinctBy { it.id }.size)
        assertEquals(boxes.size, boxes.distinctBy { it.label }.size)
        for ((category, count) in listOf(CosmeticCategory.COMMANDER to 58, CosmeticCategory.CORE to 57)) {
            val categoryBoxes = boxes.filter { it.category == category }
            assertEquals(count, categoryBoxes.size)
            val expected = StarportCatalog.activeCosmetics.filter { it.category == category }
            val ids = categoryBoxes.flatMap { it.items }.map { it.id }
            assertEquals(expected.map { it.id }.toSet(), ids.toSet())
            for (item in expected) {
                assertSame(categoryBoxes.first { item in it.items }, CollectionBoxes.containing(item.id))
            }
        }
        assertEquals(134, boxes.size)
        assertNull(CollectionBoxes.containing("gun_amber"))
        for (box in boxes) {
            val first = box.items.first()
            val count = if (first.category == CosmeticCategory.WALL || first.isPrismatic || box.generation >= 5) 1 else 3
            assertEquals(box.id, count, box.items.size)
            assertEquals(box.id, count, box.items.distinctBy { it.id }.size)
            assertTrue(box.id, box.items.all {
                it.category == box.category && it.generation == box.generation && it.isPrismatic == first.isPrismatic
            })
            if (box.items.none { it.id == "cmd_dawn" }) {
                assertTrue(box.id, box.items.all { it.coreTier == first.coreTier })
            }
            val skin = box.category == CosmeticCategory.COMMANDER
            val cost = when {
                box.category == CosmeticCategory.WALL -> if (first.isPrismatic) 15 else 4
                first.isPrismatic -> if (skin) 50 else 30
                box.generation == 1 -> if (skin) 5 else 3
                else -> if (skin) 7 else 5
            }
            assertEquals(box.id, cost, box.cost)
        }
        assertTrue(CollectionBoxes.containing("cmd_dawn")!!.label.startsWith("纪念时装"))
        assertEquals("五代时装 · 珊瑚假期", CollectionBoxes.containing("skin_star_barrage_g5")!!.label)
        assertEquals(87, boxes.count { it.items.size == 1 })
        assertEquals("四代时装 · 03", boxes.single { it.id == "skin_g4_03" }.label)
        assertEquals(setOf("skin_napalm_g7", "core_napalm_g7"),
            boxes.filter { it.generation == 7 }.map { it.items.single().id }.toSet())
    }

    @Test fun yellowWallsAppearOnlyInTheWeeklyPoolAndAllOtherWallsAreSelfSelected() {
        val walls = StarportCatalog.activeCosmetics.filter { it.category == CosmeticCategory.WALL }
        val (weekly, paid) = walls.partition { WallCatalog.isYellow(it.id) }
        assertEquals(9, weekly.size)
        assertEquals(weekly, CollectionBoxes.yellowWalls)
        assertTrue(weekly.any { it.id == "wall_titan" })
        for (wall in weekly) assertNull(wall.id, CollectionBoxes.containing(wall.id))
        val wallBoxes = boxes.filter { it.category == CosmeticCategory.WALL }
        assertEquals(17, wallBoxes.count { it.cost == 4 })
        assertEquals(2, wallBoxes.count { it.cost == 15 })
        assertEquals(paid.toSet(), wallBoxes.map { it.items.single() }.toSet())
        for (wall in paid) {
            val box = CollectionBoxes.containing(wall.id)!!
            assertEquals(wall, box.items.single())
            assertTrue(box.label.endsWith(wall.name.removePrefix("炫彩·")))
            assertEquals("100%", CollectionBoxes.percent(box, wall))
        }
    }

    private class Ticket(private val number: Int, private val total: Int) : Random() {
        override fun nextBits(bitCount: Int): Int = error("Expected one bounded ticket")
        override fun nextInt(until: Int): Int {
            assertEquals(total, until)
            return number
        }
    }

    @Test fun allTicketsMatchDisplayedOddsAndRareSkinsNeverFillAnotherBox() {
        val reduced = boxes.flatMap { it.items }.filter { CollectionBoxes.weight(it) == 1 }
        assertEquals(rare, reduced.map { it.id }.toSet())
        assertEquals(1, reduced.size)
        assertEquals(2, CollectionBoxes.weight(CollectionBoxes.containing("skin_star_barrage_g5")!!.items.single()))
        for (box in boxes) {
            val special = box.items.any { it.id in rare }
            if (box.items.size == 1) {
                val item = box.items.single()
                assertSame(item, CollectionBoxes.pick(box, Ticket(0, 0)))
                assertEquals("100%", CollectionBoxes.percent(box, item))
                continue
            }
            val total = if (special) 5 else 2 * box.items.size
            val observed = (0 until total).groupingBy { ticket ->
                CollectionBoxes.pick(box, Ticket(ticket, total)).id
            }.eachCount()
            for (item in box.items) {
                val weight = if (item.id in rare) 1 else 2
                assertEquals(item.id, weight, CollectionBoxes.weight(item))
                assertEquals(item.id, weight, observed.getValue(item.id))
                val odds = when {
                    item.id in rare -> "20%"
                    special -> "40%"
                    else -> "33.33%"
                }
                assertEquals(item.id, odds, CollectionBoxes.percent(box, item))
            }
        }
        assertEquals("0%", CollectionBoxes.percent(boxes.first(), boxes.last().items.first()))
    }
}
