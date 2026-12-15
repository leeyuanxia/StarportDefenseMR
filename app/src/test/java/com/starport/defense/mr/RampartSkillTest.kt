package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.model.CombatBonuses
import org.junit.Assert.*
import org.junit.Test

class RampartSkillTest {
    private val stage = StarportCatalog.stageMap.getValue(1)
    private fun setup(walls: Map<String, Int> = emptyMap(), left: String = "merc_iron", right: String = "merc_layla", coop:Boolean = false) =
        BattleSimulation(seed=431L).apply {
            start(stage, CombatBonuses(wallMaxHp = 1000, atkFlat = 100, critRate = 0f, mercLeftId = left, mercRightId = right,
                activeWallStars = walls), mapOf("gun" to 1), coop=coop)
        }

    @Test fun eitherMercSlotGivesExactlyFifteenTicksOnAFortyFiveSecondCycle() {
        for ((l,r) in listOf("merc_iron" to "merc_layla","merc_nova" to "merc_iron","merc_iron" to "merc_iron")) {
            val b = setup(left = l,right=r)
            b.resolveWallHit(null,900f)
            repeat(899) { b.engineer.step(.05f) }
            assertEquals(100f,b.hp,.001f)
            b.engineer.step(.05f)
            assertEquals(15,b.snapshot().engineerRepairSec)
            assertEquals(120f,b.hp,.001f)
            repeat(14) { b.engineer.step(1f) }
            assertEquals(400f,b.hp,.001f)
            b.engineer.step(30.99f)
            assertEquals(0,b.snapshot().engineerRepairSec)
            assertEquals(400f,b.hp,.001f)
            b.engineer.step(.01f)
            assertEquals(420f,b.hp,.001f)
            assertEquals(0f,b.shieldHp,0f)
            b.engineer.step(120f)
            assertEquals(1000f,b.hp,.001f)
            b.start(stage,b.bonuses,mapOf("gun" to 1),coop=false)
            b.resolveWallHit(null,200f)
            b.engineer.step(44f)
            assertEquals(800f,b.hp,.001f)
        }
    }

    @Test fun repairUsesActualBattleTimeAndShowsTheRemainingWindow() {
        val b = setup()
        b.resolveWallHit(null, 310f)
        // The last frame runs through the ordinary battle update with no enemy in attack range.
        b.engineer.step(44.95f)
        b.step(0f)
        assertEquals(690f, b.hp, .001f)
        b.step(.05f)
        assertEquals(710f, b.hp, .001f)
        assertEquals(15, b.snapshot().engineerRepairSec)
        b.engineer.step(15f)
        assertEquals(990f, b.hp, .001f)
        assertEquals(0, b.snapshot().engineerRepairSec)
    }

    @Test fun fourEffectsShareOneDefenseAndLeaveCosmeticAppearanceIndependent() {
        val b=setup(mapOf("wall_frost" to 3, "wall_magma" to 3, "wall_07" to 1, "wall_sunmountain" to 1))
        val target = b.enemies.first().apply { hp=1_000_000f; maxHp=hp }
        assertEquals(130f, b.shieldHp, .01f)
        assertEquals(200f, b.guaranteedShieldHp, .01f)
        b.resolveWallHit(target,150f)
        assertTrue(target.freezeTimer>0f && target.magmaBurnRemaining>0f)
        assertEquals(180f,b.guaranteedShieldHp,.01f)
        assertEquals(900f,b.hp,.01f)
        val fresh = StarportCatalog.freshStarterSaveState(1L)
        val equipped = fresh.copy(cosmeticStars = fresh.cosmeticStars + mapOf(
            "wall_07" to 1, "wall_09" to 1, "wall_10" to 1, "wall_sunmountain" to 1),
            activeWallId = "wall_07", additionalWallIds = listOf("wall_09", "wall_10", "wall_sunmountain"))
        val stats=StarportCatalog.computeBonuses(equipped)
        assertEquals(4,stats.activeWallStars!!.size)
        assertEquals(stats,StarportCatalog.computeBonuses(equipped.copy(wallSkinId="wall_09")))
        b.start(stage,stats,mapOf("gun" to 1),coop=false)
        assertEquals(.9f*b.maxHp,b.hp,.05f)
        assertEquals(.2f*b.maxHp,b.guaranteedShieldHp,.05f)
    }

    @Test fun inactiveEngineerAndDefeatCannotRestoreDurability() {
        for (b in listOf(setup(left="merc_nova"),setup(coop=true))) {
            b.resolveWallHit(null,250f)
            b.engineer.step(90f)
            assertEquals(750f,b.hp,.01f)
        }
        val lost=setup()
        lost.resolveWallHit(null,2000f)
        lost.engineer.step(60f)
        assertEquals(0f,lost.hp,.01f)
    }

    @Test fun sunSacrificeAndFlashFollowAllFiveRanks() {
        for (star in 1..5) {
            val b = setup(mapOf("wall_sunmountain" to star,"wall_frost" to 3,"wall_07" to 1))
            val loss = 100f + (star - 1) * 200f
            assertEquals(1000f-loss,b.hp,.001f)
            assertEquals(2f*loss,b.guaranteedShieldHp,.001f)
            assertEquals(130f,b.shieldHp,.001f)
            val edge = BattleSimulation.WALL_CONTACT_Z + 2.255f
            val e=b.enemies.first().apply { hp=100000f; maxHp=hp }
            b.enemies.forEach { it.z = edge + .001f }
            b.prismWalls.step(.05f)
            assertEquals(130f, b.shieldHp, .001f)
            assertEquals(e.maxHp, e.hp, .01f)
            e.z = edge
            b.prismWalls.step(.05f)
            assertEquals(280f,b.shieldHp,.001f)
            assertTrue(b.prismWalls.cannotHit(e))
            assertEquals(star>=3,b.prismWalls.immobilized(e))
            assertTrue(e.hp<e.maxHp)
            assertEquals(BattleSimulation.WallHitOutcome.NO_HIT,b.resolveWallHit(e,200f))
            b.prismWalls.step(30f)
            assertFalse(b.prismWalls.cannotHit(e))
            assertEquals(280f,b.shieldHp,.001f)
        }
    }

    @Test fun festivalCooldownAndLethalSaveAreIndependent() {
        for (star in 1..5) {
            val b = setup(mapOf("wall_festival" to star))
            val e=b.enemies.first().apply { hp=1000000f; maxHp=hp }
            b.enemies.forEach { it.z = 2.5f }
            b.prismWalls.step(.1f)
            assertFalse(b.prismWalls.watching(e))
            e.z = 1.35f
            b.prismWalls.step(.1f)
            assertTrue(b.prismWalls.watching(e))
            assertEquals(if (star<3) 1f else 1f+.2f*(star-1),b.prismWalls.showDamageScale(e),.0001f)
            b.prismWalls.step(10.01f)
            assertTrue(e.hp<e.maxHp)
            assertFalse(b.prismWalls.watching(e))
            b.prismWalls.step(229.9f)
            assertFalse(b.prismWalls.watching(e))
            b.prismWalls.step(.1f)
            assertTrue(b.prismWalls.watching(e))
            b.prismWalls.step(11f)
            assertFalse(b.prismWalls.watching(e))
            assertEquals(BattleSimulation.WallHitOutcome.LETHAL_SAVED,b.resolveWallHit(null,2000f))
            assertEquals(star*50f,b.hp,.01f)
            assertTrue(b.prismWalls.watching(e))
            b.resolveWallHit(null,2000f)
            assertEquals(0f,b.hp,.01f)
        }
    }
}