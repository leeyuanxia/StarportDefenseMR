package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.gunShotBase
import com.starport.defense.mr.domain.model.CosmeticCategory
import com.starport.defense.mr.domain.model.ElementType
import org.junit.Assert.*
import org.junit.Test

class GunWardrobeTest {
    private val catalog = StarportCatalog
    private val guns = catalog.cosmetics.filter { it.category == CosmeticCategory.GUN }
    private val start = catalog.freshStarterSaveState(100L)

    @Test fun everyStarAddsExactlyTwentyPointsOfGunCoefficientAndOnlyRating() {
        val before = catalog.computeBonuses(start)
        for (gun in guns) {
            val id = gun.id
            for (star in 1..5) {
                val s = start.copy(cosmeticStars = start.cosmeticStars + (id to star))
                val count = star + if (id == "gun_amber") 0 else 1
                val stats = catalog.computeBonuses(s)
                assertEquals(count * 10, stats.playerPower)
                assertEquals(count * .2f, stats.gunCollectionDmgBonus, 1e-5f)
                assertEquals(before.copy(
                    gunSkinStar = if (id == "gun_amber") star else 1,
                    gunCollectionDmgBonus = count / 5f,
                    playerPower = count * 10,
                ), stats)
                val worn = catalog.equipAppearance(s, id)
                assertEquals(id, worn.gunSkinId)
                assertEquals(stats.copy(gunSkinId = id, gunSkinStar = star, bulletColorHex = gun.bulletColorHex),
                    catalog.computeBonuses(worn))
            }
        }
    }

    @Test fun allFiftyStackAdditivelyButDoNotRaiseGemCapsOrChangeOtherSkills() {
        val full = start.copy(cosmeticStars = guns.associate { it.id to 5 })
        val stats = catalog.computeBonuses(full)
        assertEquals(50f, stats.gunCollectionDmgBonus, 0f)
        assertEquals(2500, stats.playerPower)
        assertEquals(catalog.computeBonuses(start).atkFlat, stats.atkFlat)
        val without = stats.copy(gunCollectionDmgBonus = 0f)
        for (element in ElementType.entries) for (split in listOf(false, true)) {
            val base = without.gunShotBase(100f, 1, element, split)
            assertEquals(base * 51f, stats.gunShotBase(100f, 1, element, split), .002f)
        }
    }

    @Test fun onlyTheChosenFragmentsAreConsumedAndLockedLooksCannotBeRestored() {
        val id = "gun_koi"
        val other = "gun_nova"
        var s = start.copy(cosmeticShards = mapOf(id to 9, other to 999))
        assertSame(s, catalog.spendCosmeticShards(s, id))
        assertSame(s, catalog.equipAppearance(s, id))
        assertEquals(s, catalog.restoreCosmeticLoadout(s.copy(gunSkinId = id), legacy = false))
        s = s.copy(cosmeticShards = s.cosmeticShards + (id to 150))
        for ((i, left) in listOf(140,125,100,60,0).withIndex()) {
            s = catalog.spendCosmeticShards(s, id)
            assertEquals(i+1, catalog.cosmeticStar(s, id))
            assertEquals(left, s.cosmeticShards[id])
            assertEquals(999, s.cosmeticShards[other])
            assertEquals("gun_amber", s.gunSkinId)
        }
        assertSame(s, catalog.spendCosmeticShards(s, id))
        val worn = catalog.equipAppearance(s, id)
        assertEquals(id, worn.gunSkinId)
        assertEquals(worn, catalog.restoreCosmeticLoadout(worn, legacy = false))
    }
}
