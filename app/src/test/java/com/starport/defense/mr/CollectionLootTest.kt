package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.CollectionLoot
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.CosmeticCategory
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class CollectionLootTest {
    private val start = StarportCatalog.freshStarterSaveState(0L)

    private class Tickets(vararg picks: Int) : Random() {
        private val stream = picks.iterator()
        override fun nextBits(bitCount: Int): Int = error("Expected bounded tickets")
        override fun nextInt(until: Int): Int {
            val ticket = if (stream.hasNext()) stream.nextInt() else 0
            require(ticket in 0 until until)
            return ticket
        }
    }

    @Test fun everyRarityPaysMaterialsInsteadOfWallShardsForExactlyTenTickets() {
        assertEquals(listOf(4, 4, 6, 10, 15, 20), (2..7).map(CollectionLoot::packSize))
        for (rarity in 2..7) {
            val quantity = CollectionLoot.packSize(rarity)
            val bonus = if (rarity >= 4) 1 else 0
            val counts = (0 until 100).groupingBy { ticket ->
                val draw = CollectionLoot.draw(start, rarity, Tickets(ticket, 0))
                assertEquals(if (ticket < 45) quantity else 0, draw.water)
                assertEquals(if (ticket in 45..74) quantity else 0, draw.stones)
                assertEquals(if (ticket in 75..84) quantity else 0, draw.materials)
                assertEquals(start.potions + draw.water + bonus, draw.save.potions)
                assertEquals(start.forgeStones + draw.stones, draw.save.forgeStones)
                assertEquals(start.wallMaterials + draw.materials, draw.save.wallMaterials)
                assertEquals(0, draw.converted)
                if (ticket < 85) {
                    assertTrue(draw.parts.isEmpty())
                    assertEquals(start.cosmeticShards, draw.save.cosmeticShards)
                    null
                } else {
                    val pack = draw.parts.single()
                    assertEquals(quantity, pack.count)
                    assertEquals(quantity, draw.save.cosmeticShards[pack.item.id])
                    pack.item.category
                }
            }.eachCount()
            assertEquals(mapOf(null to 85, CosmeticCategory.GUN to 10, CosmeticCategory.MERC to 5), counts)
        }
    }

    @Test fun buildingMaterialsSaturateAndStillAdvanceMercenaryProgress() {
        val almost = start.copy(wallMaterials = Int.MAX_VALUE - 1, skinDrawProgress = 19,
            cosmeticShards = mapOf("wall_01" to 9))
        val draw = CollectionLoot.draw(almost, 7, Tickets(84))
        assertEquals(Int.MAX_VALUE, draw.save.wallMaterials)
        assertEquals(5, draw.choice)
        assertEquals(0, draw.save.skinDrawProgress)
        assertEquals(almost.cosmeticShards, draw.save.cosmeticShards)
    }

    @Test fun fullItemsExcludedPartialSpillSameBucketOnlyAndNoSilentUpgrade() {
        val guns = StarportCatalog.activeCosmetics.filter { it.category == CosmeticCategory.GUN }
        val first = guns.first().id
        val last = guns.last().id
        val almost = start.copy(
            cosmeticStars = guns.associate { it.id to if (it.id == first || it.id == last) 0 else 5 },
            cosmeticShards = mapOf(first to 149, last to 148, "legacy_held" to 80),
        )
        val draw = CollectionLoot.draw(almost, 5, Tickets(85, 0))
        assertEquals(listOf(1, 2), draw.parts.map { it.count })
        assertEquals(7, draw.converted)
        assertEquals(80, draw.save.cosmeticShards["legacy_held"])
        assertEquals(start.potions + 8, draw.save.potions)
        val full = CollectionLoot.draw(draw.save, 7, Tickets(94))
        assertTrue(full.parts.isEmpty())
        assertEquals(20, full.converted)
        assertEquals(full.save.cosmeticShards, draw.save.cosmeticShards)
        val max = start.copy(cosmeticStars = guns.associate { it.id to 5 })
        assertEquals(4, CollectionLoot.draw(max, 2, Tickets(85)).converted)
    }

    @Test fun everyTwentyDrawsGrantsFiveCreditsAndFortyCoverOneChosenMercenary() {
        var save = start
        repeat(40) { i ->
            val draw = CollectionLoot.draw(save, 4, Tickets(0, 0))
            save = draw.save
            assertEquals((i+1)%20, save.skinDrawProgress)
            assertEquals((i+1)/20*5, save.mercChoiceShards)
            assertEquals(if ((i+1)%20==0) 5 else 0, draw.choice)
        }
        val target = CollectionLoot.mercenaries.first { !StarportCatalog.isCosmeticUnlocked(save, it.id) }
        assertSame(save, CollectionLoot.redeem(save, "cmd_dawn"))
        repeat(2) { save = CollectionLoot.redeem(save, target.id) }
        assertEquals(10, save.cosmeticShards[target.id])
        assertEquals(0, save.mercChoiceShards)
        assertSame(save, CollectionLoot.redeem(save, target.id))
        val almost = save.copy(mercChoiceShards = 5, cosmeticShards = mapOf(target.id to 149))
        val paid = CollectionLoot.redeem(almost, target.id)
        assertEquals(150, paid.cosmeticShards[target.id])
        assertEquals(4, paid.mercChoiceShards)
        assertSame(paid, CollectionLoot.redeem(paid, target.id))
    }

    @Test fun allMercenariesCompleteConvertsNewCreditWithoutChangingAnyOldStock() {
        val full = start.copy(
            cosmeticStars = CollectionLoot.mercenaries.associate { it.id to 5 },
            cosmeticShards = mapOf("merc_iron" to 24),
            skinDrawProgress = 19,
        )
        val draw = CollectionLoot.draw(full, 3, Tickets(99))
        assertEquals(0, draw.save.mercChoiceShards)
        assertEquals(0, draw.save.skinDrawProgress)
        assertEquals(full.potions + 9, draw.save.potions)
        assertEquals(full.cosmeticShards, draw.save.cosmeticShards)
    }
}
