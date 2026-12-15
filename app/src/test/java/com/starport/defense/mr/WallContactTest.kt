package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.BattleSimulation.WallHitOutcome
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ControlType
import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.ui.battle.wallStatus
import com.starport.defense.mr.scene.RampartLayout
import com.starport.defense.mr.scene.FieldLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallContactTest {
    private fun battle(bonuses: CombatBonuses = CombatBonuses(), coop: Boolean = false) =
        BattleSimulation(seed = 404L).apply {
            start(StarportCatalog.stageMap.getValue(4), bonuses, mapOf("gun" to 1), coop = coop, customSeed = 404L)
            enemies.clear()
            activeSkills.clear()
            cooldowns["gun"] = 999f
        }

    private fun BattleSimulation.attacker(id: String = "si_shard", x: Float = -0.4f): LiveEnemy =
        LiveEnemy(800 + enemies.size, StarportCatalog.enemyMap.getValue(id), x, 0f, 0f,
            hp = 100_000f, maxHp = 100_000f, shield = 0f, maxShield = 0f, blocksLeft = 0,
            attackCooldown = 0.05f).also {
            it.z = it.wallStopZ
            enemies.add(it)
        }

    // All motion tests finish before the first solo mercenary shot at 1.6 seconds.
    private fun BattleSimulation.frames(count: Int) = repeat(count) { step(0.05f) }

    @Test fun meleeFrontEdgesMeetTheSameLineAcrossAllThreeEnemySizes() {
        assertEquals(BattleSimulation.WALL_Z + 0.15f, BattleSimulation.WALL_CONTACT_Z, 0.0001f)
        for (id in listOf("si_shard", "si_bastion", "si_boss_titan")) {
            val sim = battle()
            val enemy = sim.attacker(id)
            val stop = BattleSimulation.WALL_CONTACT_Z + enemy.hitRadius
            assertEquals(id, stop, enemy.wallStopZ, 0.0001f)
            enemy.z = stop + 0.015f
            sim.frames(1)
            assertTrue(enemy.z > stop)
            assertEquals(sim.maxHp, sim.hp, 0f)
            sim.frames(12)
            assertEquals(id, stop, enemy.z, 0.0001f)
            assertTrue("Expected a strike or a boss wind-up for $id", sim.hp < sim.maxHp || enemy.windupTimer > 0f)
        }
    }

    @Test fun sharedWallDepthClearsTheEntireContactLine() {
        val boardDepth = 1.5f
        val wallZ = boardDepth * RampartLayout.WALL_DEPTH_FRACTION
        val contactZ = FieldLayout.localZ(BattleSimulation.WALL_CONTACT_Z)
        // Overhead accents and the forward edge of the 18 mm shield impact strip
        // must fit behind the contact plane without displacing enemies on outer lanes.
        assertTrue(contactZ < wallZ - RampartLayout.WALL_HALF_DEPTH)
        assertTrue(contactZ < wallZ + RampartLayout.SHIELD_DEPTH - .009f)
    }

    @Test fun rangedAttackerFiresFromItsOriginalRange() {
        val sim = battle()
        val enemy = sim.attacker("si_frost")
        assertEquals(enemy.spec.rangedStopZ, enemy.wallStopZ, 0f)
        enemy.z += 0.02f
        sim.frames(12)
        assertEquals(enemy.spec.rangedStopZ, enemy.z, 0.0001f)
        assertEquals(2.5f * 1.12f * 1.10f * .6f, sim.maxHp - sim.hp, 0.001f)
    }

    @Test fun stageFourBootsCanFullyMitigateWeakAttacks() {
        val gem = StarportCatalog.createGemFromTemplate(
            StarportCatalog.affixByKey.getValue("wall_hp_dr_b"), 3, "wall-test-boots", colIndex = 0)
        val starter = StarportCatalog.freshStarterSaveState(1_796_700_000L)
        val save = starter.copy(selectedStageId = 4, gemPresets = listOf(mapOf(EquipSlot.BOOTS to listOf(gem))))
        val stats = StarportCatalog.computeBonuses(save)
        assertEquals(600f, gem.value, 0f)
        assertEquals(6, stats.flatWallDr)
        assertTrue(stats.wallMaxHp > StarportCatalog.computeBonuses(starter).wallMaxHp)
        val sim = battle(stats)
        sim.attacker()
        sim.frames(2)
        assertEquals(sim.maxHp, sim.hp, 0f)
        assertEquals("减伤抵消", sim.snapshot().wallStatus().impact?.protection)
        sim.frames(27)
        assertEquals(sim.maxHp, sim.hp, 0f)
        assertEquals("减伤抵消", sim.snapshot().wallStatus().impact?.protection)
    }

    @Test fun eachMaxedWallReducesActualHitsEvenOffSlotAndNeverTwiceOnSlot() {
        val starter = StarportCatalog.freshStarterSaveState(42L)
        val owned = starter.copy(
            cosmeticStars = starter.cosmeticStars + mapOf("wall_02" to 5, "wall_26" to 5),
            wallSkinId = "wall_26", activeWallId = "", additionalWallIds = emptyList()
        )
        for (save in listOf(owned, owned.copy(activeWallId = "wall_26"))) {
            val sim = battle(StarportCatalog.computeBonuses(save))
            assertEquals(7200f, sim.maxHp, 0f)
            assertEquals(WallHitOutcome.MITIGATED, sim.resolveWallHit(null, 100f))
            assertEquals(sim.maxHp, sim.hp, 0f)
            sim.resolveWallHit(null, 175f)
            assertEquals(sim.maxHp - 75f, sim.hp, .001f)
        }
    }

    @Test fun flatReductionCanFullyCancelHitsWithoutConsumingShieldOrRoundingUp() {
        val sim = battle(CombatBonuses(wallDamageReduce = 0.25f, flatWallDr = 7))
        assertEquals(WallHitOutcome.NO_HIT, sim.resolveWallHit(null, 0f))
        assertEquals(WallHitOutcome.MITIGATED, sim.resolveWallHit(null, 0.5f))
        assertEquals(WallHitOutcome.MITIGATED, sim.resolveWallHit(null, 4f))
        assertEquals(sim.maxHp, sim.hp, 0f)
        sim.resolveWallHit(null, 10f)
        assertEquals(sim.maxHp - 0.5f, sim.hp, 0.001f)
        sim.resolveWallHit(null, 20f)
        assertEquals(sim.maxHp - 8.5f, sim.hp, 0.001f)
    }

    @Test fun immunityAndBothShieldPoolsProtectBeforeHealth() {
        val sim = battle(CombatBonuses(wallMaxHp = 1000, wallSkinId = "wall_sunmountain", wallSkinStar = 1, hasShieldGrid = true,
            wallBlocks60 = 1, flatWallDr = 7))
        sim.grantWallBlockStacks(1)
        sim.grantWallInvincibility(0.1f)
        assertEquals(WallHitOutcome.INVINCIBLE, sim.resolveWallHit(null, 2f))
        sim.frames(3)
        repeat(2) { assertEquals(WallHitOutcome.BLOCKED_IMMUNITY, sim.resolveWallHit(null, 2f)) }
        assertEquals(0, sim.wallBlocksLeft)
        assertEquals(0, sim.wallBlockStacks)
        assertEquals(150f, sim.shieldHp, 0.001f)
        assertEquals(WallHitOutcome.MITIGATED, sim.resolveWallHit(null, 2f))
        assertEquals(150f, sim.shieldHp, 0.001f)
        assertEquals(WallHitOutcome.ABSORBED_SHIELD, sim.resolveWallHit(null, 8f))
        assertEquals(149f, sim.shieldHp, 0.001f)
        assertEquals(200f, sim.guaranteedShieldHp, 0.001f)
        sim.resolveWallHit(null, 156f)
        sim.resolveWallHit(null, 8f)
        assertEquals(0f, sim.shieldHp, 0.001f)
        assertEquals(199f, sim.guaranteedShieldHp, 0.001f)
        assertEquals(900f, sim.hp, 0.001f)
        assertEquals(WallHitOutcome.HP_DAMAGED, sim.resolveWallHit(null, 207f))
        assertEquals(0f, sim.guaranteedShieldHp, 0.001f)
        assertEquals(899f, sim.hp, 0.001f)
    }

    @Test fun readoutShowsBothShieldsAndAllChargesThenClearsOnlyTheTransientLoss() {
        val sim = battle(CombatBonuses(wallMaxHp = 1000, wallSkinId = "wall_sunmountain", wallSkinStar = 1, hasShieldGrid = true, wallBlocks70 = 2, wallBlocks60 = 1))
        sim.grantWallBlockStacks(2)
        val initial = sim.snapshot().wallStatus()
        assertEquals(900, initial.hp)
        assertEquals(1000, initial.capacity)
        assertEquals(350, initial.shield)
        assertEquals(5, initial.blocks)
        repeat(5) { sim.resolveWallHit(null, 100f) }
        assertEquals(5, sim.snapshot().wallStatus().impact!!.immunitiesUsed)
        sim.resolveWallHit(null, 400f)
        val after = sim.snapshot().wallStatus()
        assertEquals(0, after.shield)
        assertEquals(0, after.blocks)
        assertEquals(850, after.hp)
        val hit = requireNotNull(after.impact)
        assertEquals(350f, hit.shieldLoss, 0.001f)
        assertEquals(50f, hit.hpLoss, 0.001f)
        sim.frames(21)
        assertEquals(after.copy(impact = null), sim.snapshot().wallStatus())
    }

    @Test fun ironMercenaryCannotReduceStrongerExistingShields() {
        val sim = battle(CombatBonuses(wallMaxHp = 1000, wallShieldLv = 10, mercLeftId = "merc_iron"))
        val before = sim.snapshot().wallStatus().shield
        assertEquals(320, before)
        sim.frames(185)
        assertTrue(sim.elapsedSec >= 9f)
        assertEquals(before, sim.snapshot().wallStatus().shield)
    }

    @Test fun hardControlSuspendsStrikesUntilRecovery() {
        val sim = battle()
        val enemy = sim.attacker()
        assertTrue(sim.applyControl(enemy, ControlType.STUN, 0.5f))
        sim.frames(8)
        assertEquals(sim.maxHp, sim.hp, 0f)
        sim.frames(6)
        assertTrue(sim.hp < sim.maxHp)
    }

    @Test fun rightSideHitsDamageTheAllyOnlyInCoop() {
        for (coop in listOf(false, true)) {
            val sim = battle(CombatBonuses(), coop = coop)
            // Only the solo campaign starts at 60% damage. Co-op keeps its full strike.
            val allyBefore = sim.allyHp
            sim.attacker(x = 0.82f) // Let the strike land before the ally's first projectile reaches the target.
            sim.frames(2)
            assertEquals(if (coop) sim.maxHp else sim.maxHp - 4.312f * .6f, sim.hp, 0.001f)
            assertEquals(if (coop) allyBefore - 4.312f else allyBefore, sim.allyHp, 0.001f)
        }
    }
}
