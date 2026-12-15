package com.starport.defense.mr

import com.starport.defense.mr.data.PlayerSaveCodec
import com.starport.defense.mr.domain.catalog.CollectionBoxes
import com.starport.defense.mr.domain.catalog.CollectionCopies
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.WallCatalog
import com.starport.defense.mr.domain.engine.RewardRules
import com.starport.defense.mr.domain.engine.wallStar
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.CosmeticCategory
import com.starport.defense.mr.domain.model.PlayerSaveState
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallCollectionTest {
    private val cat = StarportCatalog
    private val newGame = cat.freshStarterSaveState(42L)
    private val walls = cat.activeCosmetics.filter { it.category == CosmeticCategory.WALL }
    private val prismIds = listOf("wall_sunmountain", "wall_festival")
    private val required = listOf("wall_07", "wall_09", "wall_10")
    private fun unlocked() = newGame.copy(cosmeticStars = newGame.cosmeticStars + walls.associate { it.id to 5 })
    private fun toggle(s: PlayerSaveState, id: String) = cat.equipWallEffect(s, cat.wallSkin(id)).first
    private fun restored(s: PlayerSaveState) =
        PlayerSaveCodec.fromJson(JSONObject(PlayerSaveCodec.toJson(s).toString()))

    @Test fun catalogHasOnlyCompleteRowsAndAllNewWallsAreObtainable() {
        val old = setOf("wall_titan", "wall_magma", "wall_frost")
        val numbered = ((1..19) + listOf(22, 23, 24, 26)).map { "wall_" + it.toString().padStart(2, '0') }
        assertEquals(28, walls.size)
        assertEquals(old + numbered + prismIds, walls.map { it.id }.toSet())
        assertEquals(prismIds.toSet(), walls.filter { it.isPrismatic }.map { it.id }.toSet())
        assertTrue(RewardRules.milestoneTargets.all { it.item.category == CosmeticCategory.GUN })
        for (item in walls) {
            assertTrue(item.id, CollectionCopies.applies(item))
            assertEquals(item.id, WallCatalog.isYellow(item.id), item in CollectionBoxes.yellowWalls)
            assertEquals(item.id, !WallCatalog.isYellow(item.id), CollectionBoxes.containing(item.id) != null)
            assertEquals(item.id, 0, RewardRules.milestoneBoxLimit(newGame, item.id))
        }
        for (item in walls.filter { it.id !in old }) {
            assertEquals(item.id, 5, item.starDescriptions.size)
            for (rank in 1..5) assertTrue(item.starDescriptions[rank - 1].startsWith("$rank★ "))
        }
        val hudNames = walls.map { it.name.removePrefix("炫彩·") }
        assertTrue(hudNames.all { it.length in 1..4 })
        assertEquals(walls.size, hudNames.distinct().size)
        assertEquals(listOf("相位壁垒", "霜龙哨站", "地核引擎"), required.map { cat.wallSkin(it).name })
        assertEquals("日冕熔炉", cat.wallSkin("wall_12").name)
        assertEquals("炫彩·星海剧院", cat.wallSkin("wall_festival").name)
    }

    @Test fun sharedRedPrerequisitesMatchEachTargetStarWithoutEquippingOrConsumingTheRequirements() {
        for (id in prismIds) {
            var save = newGame.copy(
                cosmeticStars = newGame.cosmeticStars + listOf("wall_01","wall_02","wall_03").associateWith { 5 },
                cosmeticCopies = mapOf(id to 5),
            )
            for (rank in 1..5) {
                val allMet = save.cosmeticStars + required.associateWith { rank }
                for (missing in required) {
                    val blocked = save.copy(cosmeticStars = allMet + (missing to rank - 1))
                    assertTrue(cat.prismaticBlockers(blocked, id).single().contains(cat.wallSkin(missing).name))
                    assertEquals(blocked, cat.spendCosmeticShards(blocked, id))
                }
                save = save.copy(cosmeticStars = allMet)
                assertTrue(cat.prismaticBlockers(save, id).isEmpty())
                val upgraded = cat.spendCosmeticShards(save, id)
                assertEquals(rank, cat.cosmeticStar(upgraded, id))
                assertEquals(save.cosmeticStars + (id to rank), upgraded.cosmeticStars)
                assertEquals(cat.activeWallStars(save), cat.activeWallStars(upgraded))
                assertEquals(save.wallSkinId, upgraded.wallSkinId)
                save = upgraded
            }
            assertEquals(0, save.cosmeticCopies.getOrDefault(id, 0))
            assertEquals(save, cat.spendCosmeticShards(save, id))
        }
    }

    @Test fun slotsEnforceSeparateLimitsAndUnloadIndependentlyEvenAcrossSaves() {
        var s = cat.equipAppearance(unlocked(), "wall_02")
        s = toggle(s, "wall_festival")
        s = toggle(s, "wall_09")
        s = toggle(s, "wall_10")
        val ordered = listOf("wall_titan", "wall_09", "wall_10", "wall_festival")
        assertEquals(ordered, cat.activeWallStars(s).keys.toList())
        assertEquals(s, toggle(s, "wall_sunmountain"))
        assertEquals(s, toggle(s, "wall_07"))
        val b = cat.computeBonuses(restored(s))
        for (id in ordered) assertEquals(id, 5, b.wallStar(id))
        assertEquals(0, b.wallStar("wall_02"))
        assertEquals("wall_02", restored(s).wallSkinId)
        for (id in ordered) s = restored(toggle(s, id))
        assertTrue(cat.activeWallStars(s).isEmpty())
        assertEquals("", s.activeWallId)
        assertEquals("wall_02", s.wallSkinId)
        val empty = cat.computeBonuses(restored(s))
        assertTrue(empty.activeWallStars!!.isEmpty())
        assertEquals(0, empty.wallStar("wall_titan"))
        assertEquals(0, empty.copy(wallSkinId = "wall_titan", wallSkinStar = 4).wallStar("wall_titan"))
        assertEquals(4, CombatBonuses(wallSkinId = "wall_titan", wallSkinStar = 4).wallStar("wall_titan"))
    }

    @Test fun oldPrismaticSaveRemainsPlayableButNewStarsNeedPrerequisites() {
        val s = newGame.copy(wallSkinId = "wall_titan", activeWallId = "wall_festival",
            cosmeticStars = newGame.cosmeticStars + ("wall_festival" to 2), cosmeticShards = mapOf("wall_festival" to 25))
        val old = PlayerSaveCodec.toJson(s).apply { remove("additionalWallIds") }
        val migrated = PlayerSaveCodec.fromJson(old)
        assertEquals(1, migrated.cosmeticCopies.getValue("wall_festival"))
        assertFalse(migrated.cosmeticShards.containsKey("wall_festival"))
        assertEquals(mapOf("wall_festival" to 2), cat.activeWallStars(migrated))
        assertEquals("wall_titan", migrated.wallSkinId)
        assertEquals(migrated, cat.spendCosmeticShards(migrated, "wall_festival"))
        assertEquals(3, cat.prismaticBlockers(migrated, "wall_festival").size)
        assertTrue(cat.activeWallStars(toggle(migrated, "wall_festival")).isEmpty())
        assertEquals(cat.activeWallStars(migrated), cat.activeWallStars(restored(migrated)))
    }

    @Test fun invalidExtraIdsCannotGrantDuplicateLockedOrExcessEffects() {
        val s = newGame.copy(
            cosmeticStars = newGame.cosmeticStars + (required + prismIds).associateWith { 2 },
            additionalWallIds = listOf("gun_amber", "wall_01", "wall_07", "wall_07", "unknown",
                "wall_09", "wall_10", "wall_festival", "wall_sunmountain"),
        )
        val clean = restored(s)
        assertEquals(listOf("wall_07","wall_09","wall_festival"), clean.additionalWallIds)
        val b = cat.computeBonuses(s)
        assertEquals(mapOf("wall_titan" to 1, "wall_07" to 2, "wall_09" to 2, "wall_festival" to 2), b.activeWallStars)
        assertFalse(cat.isCosmeticUnlocked(s,"wall_01"))
        assertEquals(0, b.wallStar("wall_01"))
    }

    @Test fun gateHasNoExtraSlottedDurabilityOrFourStarReduction() {
        val empty = cat.computeBonuses(newGame.copy(activeWallId = ""))
        for (star in 1..5) {
            val s = newGame.copy(activeWallId = "", cosmeticStars = newGame.cosmeticStars + ("wall_26" to star))
            val base = cat.computeBonuses(s)
            val active = toggle(s,"wall_26")
            val wall = cat.computeBonuses(active)
            assertEquals(empty.wallMaxHp + 600 * star, base.wallMaxHp)
            assertEquals(if (star == 5) 50 else 0, base.flatWallDr)
            assertEquals(base.wallMaxHp, wall.wallMaxHp)
            assertEquals(base.flatWallDr, wall.flatWallDr)
            val withTitan = cat.computeBonuses(toggle(active, "wall_titan"))
            assertEquals((wall.wallMaxHp * 1.10f).toInt(), withTitan.wallMaxHp)
            assertEquals(base, cat.computeBonuses(toggle(active, "wall_26")))
            if (star < 5) {
                val upgraded = cat.spendCosmeticShards(active.copy(cosmeticCopies = mapOf("wall_26" to 1)), "wall_26")
                val after = cat.computeBonuses(upgraded)
                assertEquals(star + 1, after.wallStar("wall_26"))
                assertEquals(wall.wallMaxHp + 600, after.wallMaxHp)
                assertEquals(if (star == 4) 50 else 0, after.flatWallDr)
            }
        }
        assertFalse(cat.wallSkin("wall_26").starDescriptions.any { "耐久 +" in it || "固定减伤" in it })
    }

    @Test fun starterAndLegacyZeroesOnlyCountTheDefaultFortress() {
        val starter = WallCatalog.CollectionBonus(500, 0, 1, 0)
        assertEquals(starter, WallCatalog.collectionBonus(newGame))
        assertEquals(starter, WallCatalog.collectionBonus(newGame.copy(cosmeticStars = emptyMap())))
        assertEquals(1870, cat.computeBonuses(newGame).wallMaxHp)
        val sparse = PlayerSaveCodec.toJson(newGame).apply {
            remove("cosmeticStars")
            remove("activeWallId")
        }
        assertEquals(starter, WallCatalog.collectionBonus(PlayerSaveCodec.fromJson(sparse)))
        val zeroes = newGame.copy(cosmeticStars = walls.associate { it.id to 0 })
        assertEquals(0, WallCatalog.collectionBonus(zeroes).durability)
        // The legacy codec restores the guaranteed 1★ starter, not every locked cosmetic.
        assertEquals(starter, WallCatalog.collectionBonus(restored(zeroes)))
        val extra = newGame.copy(cosmeticStars = mapOf("wall_25" to 5, "wall_26" to -1, "gun_amber" to 5))
        assertEquals(starter, WallCatalog.collectionBonus(extra))
    }

    @Test fun allTwentyEightWallsGrantEachOwnedStarOnceWithoutSlots() {
        val yellow = setOf("wall_titan", "wall_frost", "wall_magma") + (1..6).map { "wall_0$it" }
        assertEquals(yellow, walls.filter { WallCatalog.isYellow(it.id) }.map { it.id }.toSet())
        val noSlots = newGame.copy(activeWallId = "", additionalWallIds = emptyList())
        for (item in walls) {
            val perStar = if (item.id in yellow) 500 else 600
            for (star in 0..5) {
                val save = noSlots.copy(cosmeticStars = noSlots.cosmeticStars + (item.id to star))
                val stats = cat.computeBonuses(save)
                val starter = if (item.id == "wall_titan") 0 else 500
                assertEquals("${item.id} $star", 1200 + starter + star * perStar, stats.wallMaxHp)
                assertEquals("${item.id} $star", if (star == 5) 50 else 0, stats.flatWallDr)
                assertTrue(stats.activeWallStars!!.isEmpty())
            }
        }
        val full = unlocked().copy(activeWallId = "", additionalWallIds = emptyList())
        val restored = restored(full)
        assertEquals(WallCatalog.CollectionBonus(79500, 1400, 28, 28), WallCatalog.collectionBonus(restored))
        val stats = cat.computeBonuses(restored)
        assertEquals(80700, stats.wallMaxHp)
        assertEquals(1400, stats.flatWallDr)
        assertEquals(1407, cat.computeBonuses(restored.copy(wallLevel = 18)).flatWallDr)
    }

    @Test fun weeklyStarterRollBanksFourUpgradesAndExcessTurnsIntoCores() {
        val starter = CollectionBoxes.yellowWalls.single { it.id == "wall_titan" }
        var save = newGame.copy(cosmeticStars = emptyMap())
        assertEquals(1, cat.cosmeticStar(save, starter.id))
        repeat(5) { save = CollectionCopies.grant(save, starter) }
        assertEquals(4, save.cosmeticCopies.getValue(starter.id))
        assertEquals(1, save.universalStarCores)
        repeat(4) { save = cat.spendCosmeticShards(save, starter.id) }
        assertEquals(5, cat.cosmeticStar(save, starter.id))
        assertEquals(1, save.universalStarCores)
        assertEquals(2, CollectionCopies.grant(save, starter).universalStarCores)
        val rookie = cat.emptyRookieSaveState(42L)
        assertFalse(cat.isCosmeticUnlocked(rookie, starter.id))
        assertEquals(1, cat.cosmeticStar(CollectionCopies.grant(rookie, starter), starter.id))
    }

    @Test fun unlockedYellowAndRedWallBonusesSurviveWearingAndReloading() {
        var save = restored(newGame.copy(activeWallId = "", cosmeticShards = mapOf("wall_frost" to 150, "wall_07" to 150)))
        assertEquals(mapOf("wall_frost" to 5, "wall_07" to 5), save.cosmeticCopies)
        assertTrue(save.cosmeticShards.isEmpty())
        for (star in 1..5) {
            for (id in listOf("wall_frost", "wall_07")) save = cat.spendCosmeticShards(save, id)
            save = restored(cat.equipAppearance(save, "wall_frost"))
            val stats = cat.computeBonuses(save)
            assertEquals(1700 + star * 1100, stats.wallMaxHp)
            assertEquals(if (star == 5) 100 else 0, stats.flatWallDr)
            assertTrue(stats.activeWallStars!!.isEmpty())
        }
    }

    @Test fun eachDefenseSkillUsesActualWallLevel() {
        assertEquals((9..108 step 9).toList(), cat.defenseSkills.map { it.unlockLevel })
        for (level in 0..108) {
            val b = cat.computeBonuses(newGame.copy(wallLevel = level))
            assertEquals(level, b.defenseSkillLevel)
            assertEquals(if (level >= 18) 7 else 0, b.flatWallDr)
        }
    }
}
