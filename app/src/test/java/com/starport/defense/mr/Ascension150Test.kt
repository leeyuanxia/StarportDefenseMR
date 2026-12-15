package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog as Catalog
import com.starport.defense.mr.domain.model.CosmeticCategory
import com.starport.defense.mr.domain.model.PlayerSaveState
import org.junit.Assert.*
import org.junit.Test

class Ascension150Test {
    @Test fun eachPrismaticStarRequiresThreeStarsOfTheSameFamilyAndCategoryAtThatRank() {
        val types = setOf(CosmeticCategory.COMMANDER, CosmeticCategory.CORE)
        val prisms = Catalog.cosmetics.filter { it.category in types && it.isPrismatic }
        assertEquals(26, prisms.size)
        for (target in prisms) {
            val family = Catalog.cosmetics.filter {
                it.category == target.category && it.coreSkillId == target.coreSkillId &&
                    !it.isPrismatic && it.generation in 1..3
            }
            assertEquals(target.id, listOf(1, 2, 3), family.map { it.generation }.sorted())
            for (rank in 1..5) {
                val state = PlayerSaveState(
                    cosmeticStars = Catalog.cosmetics.associate { it.id to 5 } +
                        family.associate { it.id to rank } + (target.id to rank - 1),
                    cosmeticCopies = mapOf(target.id to 1),
                    cosmeticShards = mapOf("gun_amber" to 66)
                )
                for (previous in family) {
                    val missing = state.copy(cosmeticStars = state.cosmeticStars + (previous.id to rank - 1))
                    assertEquals(target.id, 1, Catalog.prismaticBlockers(missing, target.id).size)
                    assertSame(missing, Catalog.spendCosmeticShards(missing, target.id))
                    if (rank > 1) assertTrue(Catalog.isCosmeticUnlocked(missing, target.id))
                }
                assertTrue(Catalog.prismaticBlockers(state, target.id).isEmpty())
                val short = state.copy(cosmeticCopies = emptyMap())
                assertSame(short, Catalog.spendCosmeticShards(short, target.id))
                val result = Catalog.spendCosmeticShards(state, target.id)
                assertEquals(state.copy(
                    cosmeticStars = state.cosmeticStars + (target.id to rank),
                    cosmeticCopies = emptyMap()
                ), result)
            }
        }
    }
}
