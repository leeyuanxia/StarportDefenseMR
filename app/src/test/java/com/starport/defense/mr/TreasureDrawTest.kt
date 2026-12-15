package com.starport.defense.mr

import com.starport.defense.mr.data.PlayerSaveCodec
import com.starport.defense.mr.domain.catalog.CollectionBoxes
import com.starport.defense.mr.domain.catalog.CollectionExchange
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.TreasureDraw
import com.starport.defense.mr.domain.model.CosmeticCategory
import com.starport.defense.mr.domain.model.PlayerSaveState
import kotlin.random.Random
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TreasureDrawTest {
    private val start = StarportCatalog.freshStarterSaveState(0L)

    private class Rolls(vararg rolls: Int) : Random() {
        private val inputs = rolls.iterator()
        override fun nextBits(bitCount: Int): Int = error("No unbounded rolls")
        override fun nextInt(until: Int): Int = inputs.nextInt().also { require(it in 0 until until) }
    }

    @Test fun allTicketsAgreeWithDisplayAndAllTwelveTilesPayExactlyOnce() {
        val hits = (0 until 10000).groupingBy(TreasureDraw::prizeIndex).eachCount()
        assertEquals(40, hits[0])
        var ticket = 0
        for ((i, prize) in TreasureDraw.prizes.withIndex()) {
            assertEquals(prize.rate, hits[i])
            val result = TreasureDraw.draw(start, 1, false, Rolls(ticket))!!
            val paid = start.copy(diamonds = start.diamonds - 60, treasurePity = if (i == 0) 0 else 1)
            val expected = when (i) {
                0 -> paid.copy(redCrystals = 5)
                1, 8 -> paid.copy(gold = paid.gold + prize.amount)
                2 -> paid.copy(manuals = paid.manuals + 3)
                3 -> paid.copy(brilliantKeys = paid.brilliantKeys + 1)
                4 -> paid.copy(wallMaterials = paid.wallMaterials + 3)
                5, 9 -> paid.copy(blueprints = paid.blueprints + prize.amount)
                6 -> paid.copy(forgeStones = paid.forgeStones + 1)
                7, 10 -> paid.copy(potions = paid.potions + prize.amount)
                11 -> paid.copy(supplyKeys = paid.supplyKeys + 1)
                else -> error("Unexpected prize")
            }
            assertEquals(listOf(i), result.indices)
            assertEquals(expected, result.save)
            ticket += prize.rate
        }
        assertEquals(10000, ticket)
    }

    @Test fun twoCurrenciesShareOneCounterAndNaturalAndForcedHitsBothResetIt() {
        val ready = start.copy(treasureTickets = 200, treasurePity = 197)
        val five = TreasureDraw.draw(ready, 5, true, Rolls(40, 40, 40, 39))!!
        assertEquals(listOf(1, 1, 0, 1, 0), five.indices)
        assertEquals(ready.copy(treasureTickets = 195, treasurePity = 0, gold = ready.gold + 900, redCrystals = 10), five.save)
        val paid = TreasureDraw.draw(five.save.copy(treasurePity = 198), 5, false, Rolls(0, 40, 40, 40, 40))!!
        assertEquals(listOf(0, 1, 1, 1, 1), paid.indices)
        assertEquals(ready.diamonds - 270, paid.save.diamonds)
        assertEquals(195, paid.save.treasureTickets)
        assertEquals(4, paid.save.treasurePity)
        assertEquals(15, paid.save.redCrystals)
        val last = TreasureDraw.draw(ready.copy(treasurePity = 199), 1, false, Rolls())!!
        assertEquals(0, last.save.treasurePity)
        assertEquals(5, last.save.redCrystals)
    }

    @Test fun invalidOrdersDoNotRollOrSwitchPaymentMethod() {
        val s = start.copy(treasureTickets = 4, diamonds = 269)
        for (n in listOf(-1, 0, 2, 5, 6, Int.MAX_VALUE)) for (payment in listOf(true, false)) {
            assertNull(TreasureDraw.draw(s, n, payment, Rolls()))
        }
        assertNull(TreasureDraw.draw(start, 1, true, Rolls()))
        assertNull(TreasureDraw.draw(s.copy(diamonds = 59), 1, false, Rolls()))
        assertEquals(3, TreasureDraw.draw(s, 1, true, Rolls(40))!!.save.treasureTickets)
    }

    @Test fun eachPrismIsSelectedWithoutARollAndChargedExactlyOnce() {
        val boxes = CollectionBoxes.boxes.filter { it.items.first().isPrismatic }
        assertEquals(28, boxes.size)
        assertEquals(28, boxes.map { it.items.single().id }.distinct().size)
        for (box in boxes) {
            val chosen = box.items.single()
            assertEquals("100%", CollectionBoxes.percent(box, chosen))
            val price = box.cost
            assertNull(CollectionExchange.exchange(start.copy(redCrystals = price - 1), box.id, Rolls()))
            val result = CollectionExchange.exchange(start.copy(redCrystals = price), box.id, Rolls())!!
            assertEquals(0, result.save.redCrystals)
            assertEquals(chosen, result.item)
            assertEquals(1, result.save.cosmeticCopies[chosen.id])
            assertEquals(0, StarportCatalog.cosmeticStar(result.save, chosen.id))
            assertNull(CollectionExchange.exchange(result.save, box.id, Rolls()))
        }
        for (legacy in listOf("skin_prism_01", "core_prism_01")) {
            assertNull(CollectionExchange.exchange(start.copy(redCrystals = 100), legacy, Rolls()))
        }
    }

    @Test fun redAndPrismaticWallsAreFixedPriceSelectionsAndYellowWallsCannotBePurchased() {
        val ready = start.copy(redCrystals = 100)
        for (wall in CollectionBoxes.yellowWalls) {
            assertNull(CollectionExchange.exchange(ready, wall.id, Rolls()))
            assertNull(CollectionExchange.exchange(ready, "select_${wall.id}", Rolls()))
        }
        for (box in CollectionBoxes.boxes.filter { it.category == CosmeticCategory.WALL }) {
            val item = box.items.single()
            val price = if (item.isPrismatic) 15 else 4
            assertNull(CollectionExchange.exchange(start.copy(redCrystals = price - 1), box.id, Rolls()))
            var save = ready
            repeat(5) { index ->
                val reward = CollectionExchange.exchange(save, box.id, Rolls())!!
                assertEquals(item, reward.item)
                save = reward.save
                assertEquals(100 - price * (index + 1), save.redCrystals)
                assertEquals(if (item.isPrismatic) 0 else 1, StarportCatalog.cosmeticStar(save, item.id))
                assertEquals(if (item.isPrismatic) index + 1 else index, save.cosmeticCopies.getOrDefault(item.id, 0))
            }
            assertNull(CollectionExchange.exchange(save, box.id, Rolls()))
            assertEquals(0, save.universalStarCores)
        }
    }

    @Test fun selfSelectionCostsOneFixedPriceAndBlockedTransactionsNeverRoll() {
        val id = "skin_star_barrage_g5"
        val box = CollectionBoxes.containing(id)!!
        assertEquals(7, box.cost)
        val ready = start.copy(redCrystals = 14)
        val first = CollectionExchange.exchange(ready, box.id, Rolls())!!
        assertEquals(7, first.save.redCrystals)
        assertEquals(1, first.save.cosmeticStars[id])
        val second = CollectionExchange.exchange(first.save, box.id, Rolls())!!
        assertEquals(1, second.save.cosmeticCopies[id])
        assertEquals(0, second.save.redCrystals)
        assertNull(CollectionExchange.exchange(second.save, box.id, Rolls()))
        assertNull(CollectionExchange.exchange(ready, id, Rolls()))
        val full = ready.copy(cosmeticStars = mapOf(id to 5))
        assertNull(CollectionExchange.exchange(full, box.id, Rolls()))
    }

    @Test fun ownedMembersAreNeverRerolledAndExtraCopyBecomesOneUniversalCore() {
        val id = "skin_cryo_g4"
        val box = CollectionBoxes.containing(id)!!
        val ready = start.copy(redCrystals = box.cost, cosmeticStars = mapOf(id to 5))
        val outcomes = (0..4).map { CollectionExchange.exchange(ready, box.id, Rolls(it))!! }
        assertEquals(listOf(1, 2, 2), outcomes.groupingBy { it.item.id }.eachCount().values.sorted())
        val extra = outcomes.single { it.item.id == id }
        assertEquals(1, extra.converted)
        assertEquals(ready.copy(redCrystals = 0, universalStarCores = 1), extra.save)
        assertTrue(outcomes.all { it.save.redCrystals == 0 })
        val complete = ready.copy(cosmeticStars = box.items.associate { it.id to 5 })
        assertNull(CollectionExchange.exchange(complete, box.id, Rolls()))
    }

    @Test fun saveAndLegacyInventoryAreStableAfterReload() {
        val s = start.copy(treasureTickets = 142, treasurePity = 199, redCrystals = 8, universalStarCores = 3,
            cosmeticCopies = mapOf("skin_cryo_g4" to 2), cosmeticShards = mapOf("gun_koi" to 5, "core_cryo" to 10))
        fun reload(save: PlayerSaveState) = PlayerSaveCodec.fromJson(JSONObject(PlayerSaveCodec.toJson(save).toString()))
        val restored = reload(s)
        assertEquals(s.treasureTickets, restored.treasureTickets)
        assertEquals(s.treasurePity, restored.treasurePity)
        assertEquals(s.redCrystals, restored.redCrystals)
        assertEquals(s.universalStarCores, restored.universalStarCores)
        assertEquals(mapOf("skin_cryo_g4" to 2, "core_cryo" to 1), restored.cosmeticCopies)
        assertEquals(mapOf("gun_koi" to 5), restored.cosmeticShards)
        assertEquals(restored, reload(restored))
    }
}
