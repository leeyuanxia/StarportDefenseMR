package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.CollectionCopies as Copies
import com.starport.defense.mr.domain.catalog.StarportCatalog as Catalog
import com.starport.defense.mr.domain.catalog.WallCatalog
import com.starport.defense.mr.domain.model.CosmeticCategory
import com.starport.defense.mr.domain.model.PlayerSaveState
import org.junit.Assert.*
import org.junit.Test

class CollectionCopiesTest {
    private val blank = PlayerSaveState(starterCollectionGranted = false)
    private val all = Catalog.activeCosmetics.filter(Copies::applies)

    @Test fun onlySkinsCoresAndWallsUseWholePiecesAndEachStepCostsOne() {
        assertEquals(221, all.size)
        for (item in Catalog.activeCosmetics) {
            assertEquals(item.category in setOf(CosmeticCategory.COMMANDER, CosmeticCategory.CORE, CosmeticCategory.WALL), Copies.applies(item))
            if (!Copies.applies(item)) assertSame(blank, Copies.grant(blank, item))
        }
        assertEquals(listOf(1, 1, 1, 1, 1, 0), (0..5).map(Copies::need))
        for (item in all.filterNot { it.isPrismatic }) {
            val id = item.id
            var save = Copies.grant(blank, item)
            assertEquals(blank.copy(cosmeticStars = mapOf(id to 1)), save)
            repeat(4) { save = Copies.grant(save, item) }
            assertEquals(4, save.cosmeticCopies.getValue(id))
            assertEquals(0, Copies.missing(save, item))
            // Even the copies reserved for future ranks count toward the overflow threshold.
            save = Copies.grant(save, item)
            assertEquals(1, save.universalStarCores)
            for (rank in 2..5) {
                save = Catalog.spendCosmeticShards(save, id, confirmCore = true)
                assertEquals(rank, Catalog.cosmeticStar(save, id))
                assertEquals(5 - rank, save.cosmeticCopies.getOrDefault(id, 0))
                assertEquals(1, save.universalStarCores)
            }
            assertSame(save, Catalog.spendCosmeticShards(save, id, confirmCore = true))
            assertEquals(save.copy(universalStarCores = 2), Copies.grant(save, item))
        }
    }

    @Test fun crystalNeedsExplicitConfirmationAndCannotUnlockOrBypassFamilyConditions() {
        val budget = blank.copy(universalStarCores = 10)
        for (item in all) {
            val id = item.id
            assertEquals(5, Copies.missing(budget, item))
            assertFalse(Copies.canSubstitute(budget, item))
            assertSame(budget, Catalog.spendCosmeticShards(budget, id, confirmCore = true))
            val incoming = Copies.grant(budget, item)
            val active = if (item.isPrismatic) {
                val family = if (item.category == CosmeticCategory.WALL) WallCatalog.prismaticRequirements.map(Catalog::wallSkin)
                    else all.filter { it.category == item.category && it.coreSkillId == item.coreSkillId && it.generation in 1..3 }
                assertEquals(3, family.size)
                assertEquals(budget.copy(cosmeticCopies = mapOf(id to 1)), incoming)
                assertSame(incoming, Catalog.spendCosmeticShards(incoming, id, confirmCore = true))
                val ready = incoming.copy(cosmeticStars = family.associate { it.id to 1 })
                val unlocked = Catalog.spendCosmeticShards(ready, id)
                assertEquals(1, Catalog.cosmeticStar(unlocked, id))
                assertFalse(Copies.canSubstitute(unlocked, item))
                assertSame(unlocked, Catalog.spendCosmeticShards(unlocked, id, confirmCore = true))
                val twoStars = family.associate { it.id to 2 }
                val qualified = unlocked.copy(cosmeticStars = unlocked.cosmeticStars + twoStars)
                assertEquals(qualified, Copies.grant(budget.copy(cosmeticStars = twoStars), item))
                qualified
            } else incoming
            assertTrue(Copies.canSubstitute(active, item))
            assertSame(active, Catalog.spendCosmeticShards(active, id))
            assertEquals(active.copy(cosmeticStars = active.cosmeticStars + (id to 2), universalStarCores = 9),
                Catalog.spendCosmeticShards(active, id, confirmCore = true))
        }
    }

    @Test fun migrationRoundsProgressFromEachExistingRankUpAndNeverGrantsStarsOrPaysTwice() {
        val item = all.first { it.id == "skin_cryo_g4" }
        val kept = mapOf("gun_amber" to 90, "merc_iron" to 5, "unknown" to 41)
        val ladder = listOf(10, 15, 25, 40, 60)
        for (start in 0..5) {
            val old = blank.copy(cosmeticStars = mapOf(item.id to start), universalStarCores = 6)
            val boundaries = ladder.drop(start).runningFold(0) { sum, cost -> sum + cost }
            for (shards in 0..215) {
                val total = if (shards <= boundaries.last()) boundaries.indexOfFirst { it >= shards }
                    else 5 - start + (shards - boundaries.last() + 59) / 60
                val held = total.coerceAtMost(5 - start)
                val migrated = Copies.migrate(old.copy(cosmeticShards = kept + (item.id to shards)))
                assertEquals(old.copy(
                    cosmeticShards = kept,
                    cosmeticCopies = if (held > 0) mapOf(item.id to held) else emptyMap(),
                    universalStarCores = 6 + total - held,
                ), migrated)
                assertSame(migrated, Copies.migrate(migrated))
            }
        }
    }

    @Test fun migrationKeepsImplicitGiftsAndCombinesPreviouslyBankedPieces() {
        val old = PlayerSaveState(
            starterCollectionGranted = true,
            cosmeticCopies = mapOf("cmd_dawn" to 3),
            cosmeticShards = mapOf("cmd_dawn" to 16, "core_thermo" to 15, "wall_titan" to 30),
        )
        val result = Copies.migrate(old)
        assertEquals(old.copy(cosmeticCopies = mapOf("cmd_dawn" to 4, "core_thermo" to 1, "wall_titan" to 2),
            cosmeticShards = emptyMap(), universalStarCores = 1), result)
        assertEquals(1, Catalog.cosmeticStar(result, "cmd_dawn"))
        assertSame(result, Copies.migrate(result))
        assertTrue(Catalog.freshStarterSaveState(0).cosmeticCopies.isEmpty())
        val vet = Catalog.demoVeteranSaveState(0)
        assertEquals(all.associate { it.id to 1 }, vet.cosmeticCopies)
        assertSame(vet, Copies.migrate(vet))
    }
}
