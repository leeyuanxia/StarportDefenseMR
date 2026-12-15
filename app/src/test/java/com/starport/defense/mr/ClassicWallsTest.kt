package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.EnemyTier
import org.junit.Assert.*
import org.junit.Test

class ClassicWallsTest {
    private val normal = StarportCatalog.enemyMap.getValue("sw_grub")
        .copy(evasionChance = 0f, weakElements = emptySet())
    private fun enemy(id: Int = 1, x: Float = 0f, z: Float = .365f, tier: EnemyTier = EnemyTier.NORMAL) =
        LiveEnemy(id, normal.copy(tier = tier), x, z, 0f, 100_000f, 100_000f, 0f, 0f, 0)

    private fun BattleSimulation.begin(vararg equipped: Pair<String, Int>) {
        start(StarportCatalog.stages.first(), CombatBonuses(
            atkFlat = 100, critRate = 0f, wallMaxHp = 1000, coreStarDmgBonus = 0f,
            activeWallStars = mapOf(*equipped),
        ), mapOf("gun" to 1), false)
        enemies.clear()
    }
    private fun battle(vararg equipped: Pair<String, Int>) = BattleSimulation(6301L).apply { begin(*equipped) }
    private fun loss(target: LiveEnemy) = target.maxHp - target.hp

    @Test fun plowScalesWithStarAndOnlyAddsSpikesAtFour() {
        for (s in 1..5) {
            val b = battle("wall_01" to s)
            val e = enemy()
            b.enemies.add(e)
            b.classicWalls.step(.01f)
            val spikes = when (s) { 4 -> 10f; 5 -> 15f; else -> 0f }
            assertEquals(250f + minOf(3, s) * 50f + spikes, loss(e), .01f)
            assertTrue(e.z > .365f)
            assertEquals(if (s >= 4) 2f else 0f, e.paralyzeTimer, .001f)
            val hp = e.hp
            b.classicWalls.step(39f)
            assertEquals(hp, e.hp, 0f)
        }
    }

    @Test fun clawGrabsOnlyOrdinaryAttackersAndReflectWorksInAnotherSlot() {
        val b = battle("wall_02" to 1, "wall_04" to 3)
        val victims = List(8) { enemy(it) }
        val boss = enemy(50, tier = EnemyTier.BOSS)
        val elite = enemy(51, tier = EnemyTier.ELITE)
        val distant = enemy(52, z = 1.0f)
        b.enemies.addAll(listOf(elite, boss, distant) + victims)
        b.resolveWallHit(victims.last(), 2f)
        assertEquals(90f, loss(victims.last()), .01f)
        assertEquals(4, victims.count { it.z >= 1f })
        assertEquals(1.0f, distant.z, .0001f)
        assertTrue(elite.z < .40f && boss.z < .40f)
        b.resolveWallHit(victims[5], 2f)
        assertEquals(4, victims.count { it.z >= 1f })
        b.classicWalls.step(60f)
        b.resolveWallHit(victims[5], 2f)
        assertEquals(8, victims.count { it.z >= 1f })
    }

    @Test fun clawUsesFullNewRangeAndRespectsRangedClearance() {
        for (star in 1..5) {
            val b = battle("wall_02" to star)
            val pack = List(2 + 2 * star) { enemy(it) }
            b.enemies.addAll(pack)
            var shortest = Float.MAX_VALUE
            repeat(8) {
                pack.forEach { it.z = it.wallStopZ }
                b.classicWalls.contact(pack.first(), false)
                for (v in pack) {
                    assertTrue(v.z in 1f..BattleSimulation.SPAWN_Z)
                    assertTrue(v.x in -0.82f..0.82f)
                    shortest = minOf(shortest, v.z)
                }
                b.classicWalls.step(60f)
            }
            assertTrue("The old midpoint must no longer be the minimum", shortest < 1.575f)
            val ranged = enemy(100, z = 1.4f).copy(spec = normal.copy(rangedStopZ = 1.4f))
            b.classicWalls.contact(ranged, true)
            assertTrue(ranged.z >= ranged.wallStopZ + .2f)
        }
    }

    @Test fun laserAndBallResolveDelayedHitsAndResetClearsPendingEffects() {
        val b = battle("wall_03" to 1)
        val e = enemy()
        b.enemies.add(e)
        b.classicWalls.step(.01f)
        assertEquals(500f, loss(e), .01f)
        b.classicWalls.step(.30f)
        assertEquals(700f, loss(e), .01f)
        b.begin("wall_05" to 5)
        b.enemies.add(e)
        b.classicWalls.step(.33f)
        assertEquals(1000f, loss(e), .01f)
        val hp = e.hp
        b.begin()
        b.enemies.add(e)
        b.classicWalls.step(300f)
        assertEquals(hp, e.hp, .001f)
        assertEquals(0f, b.shieldHp, .001f)
    }

    @Test fun piratePathsTriggerOneThreeHitPoisonBurstWithVulnerability() {
        val b = battle("wall_06" to 5)
        val e = enemy(z = 1.1f)
        b.enemies.add(e)
        b.classicWalls.step(19.99f)
        assertEquals(0f, loss(e), .001f)
        b.classicWalls.step(2.1f)
        assertEquals(60f + 160f + 2 * 176f, loss(e), .01f)
        assertEquals(.10f, e.vulnerablePct, .001f)
        assertEquals(5f, e.vulnerableTimer, .001f)
    }

    @Test fun runesRefreshOnlyTheirOwnDepletedShield() {
        for (s in 1..5) {
            val b = battle("wall_07" to s)
            val max = 10f + minOf(3, s) * 20f
            assertEquals(max, b.shieldHp, .01f)
            b.addWallShield(80f)
            b.resolveWallHit(null, 15f)
            b.classicWalls.step(60f)
            assertEquals(max + 80f, b.shieldHp, .01f)
            b.classicWalls.step(60f)
            assertEquals(max + 80f, b.shieldHp, .01f)
        }
    }

    @Test fun clawsGatherAndRoarOnlyHitsNearHalfBeforeAvalanche() {
        val b = battle("wall_08" to 5)
        val e = enemy(x = .65f)
        b.enemies.add(e)
        b.classicWalls.step(.01f)
        assertTrue(e.x < .4f)
        assertEquals(60f, loss(e), .01f)
        b.classicWalls.step(1.8f)
        assertEquals(60f + 250f + 4 * 40f + 250f, loss(e), .01f)
        assertEquals(2f, e.stunTimer, .01f)
        b.begin("wall_09" to 5)
        val near = enemy()
        val far = enemy(2, z = 2.3f)
        b.enemies.addAll(listOf(near, far))
        b.classicWalls.step(1.3f)
        assertEquals(4 * 120f, loss(near), .01f)
        assertEquals(3f, near.stunTimer, .01f)
        assertEquals(0f, loss(far), .01f)
        b.classicWalls.step(.4f)
        assertEquals(500f, loss(far), .01f)
        assertEquals(2f, far.freezeTimer, .01f)
    }

    @Test fun coreDriveRequiresRealHpLossAndPulsesFiveTimes() {
        val b = battle("wall_10" to 5)
        val e = enemy()
        b.enemies.add(e)
        b.addWallShield(100f)
        b.resolveWallHit(null, 399f)
        assertEquals(0f, b.wallInvincibleTimer, 0f)
        b.resolveWallHit(null, 1f)
        assertEquals(5f, b.wallInvincibleTimer, 0f)
        b.resolveWallHit(null, 900f)
        assertEquals(700f, b.hp, .01f)
        b.classicWalls.step(4.9f)
        assertEquals(2400f, loss(e), .01f)
        b.classicWalls.step(1.1f)
        assertEquals(3000f, loss(e), .01f)
        assertTrue(e.burnTimer > 0f)
    }

    @Test fun diagonalBeamHasFivePulsesThenAnImmobilizingTrench() {
        val b = battle("wall_11" to 2)
        val e = enemy(z = 1.575f)
        val outside = enemy(2, x = .8f, z = 1.575f)
        b.enemies.addAll(listOf(e, outside))
        b.classicWalls.step(2f)
        assertEquals(1500f, loss(e), .01f)
        assertEquals(0f, loss(outside), 0f)
        assertEquals(1f, e.skinSlow, .001f)
        assertEquals(0f, outside.skinSlow, .001f)
    }

    @Test fun diagonalTriggerHitsAndTrenchShareTheSameNarrowBand() {
        val mid = (BattleSimulation.WALL_CONTACT_Z + BattleSimulation.SPAWN_Z) * .5f
        val b = battle("wall_11" to 2)
        val outside = enemy(1, z = mid).apply { x = .059f + hitRadius + .0001f }
        b.enemies += outside
        b.classicWalls.step(2f)
        assertEquals(0f, b.classicWalls.cooldownHud("wall_11")!!.remainingSec, 0f)
        assertEquals(0f, loss(outside), 0f)
        val edge = enemy(2, z = mid).apply { x = -(.059f + hitRadius) }
        b.enemies += edge
        b.effects.clear()
        b.classicWalls.step(2f)
        assertEquals(1500f, loss(edge), .01f)
        assertEquals(0f, loss(outside), 0f)
        assertEquals(1f, edge.skinSlow, .001f)
        assertEquals(0f, outside.skinSlow, 0f)
        val beams = b.effects.filter { it.kind == BattleSimulation.EffectKind.BEAM }
        assertEquals(12, beams.size)
        assertTrue(beams.all { it.radius == .059f })
        // New arrivals can still be stopped after the last damage pulse.
        outside.x = .059f + outside.hitRadius
        b.classicWalls.step(.1f)
        assertEquals(1f, outside.skinSlow, .001f)
        assertEquals(0f, loss(outside), 0f)
    }

    @Test fun cauldronUsesEachRankAtTriggerReleaseAndAllSixFlames() {
        val leads = listOf(.5f, .55f, .6f, .65f, .7f)
        val landings = listOf(1.3f, 1.4f, 1.5f, 1.6f, 1.7f)
        for (star in 1..5) {
            val b = battle("wall_12" to star)
            b.effects.clear()
            val target = enemy()
            val trigger = target.wallStopZ + leads[star - 1]
            val landing = landings[star - 1]
            target.z = trigger + .0001f
            b.enemies += target
            b.classicWalls.step(.2f)
            assertEquals(0, b.classicWalls.cauldronCasts)
            target.z = trigger
            b.classicWalls.step(2.99f)
            assertEquals(1, b.classicWalls.cauldronCasts)
            assertEquals(0, b.classicWalls.cauldronThrows)
            target.channel = 1f
            target.windupTimer = .5f
            b.classicWalls.step(.01f)
            assertEquals(1, b.classicWalls.cauldronThrows)
            assertEquals(landing, target.z, .00001f)
            assertEquals(0f, target.channel, 0f)
            assertEquals(0f, target.windupTimer, 0f)
            assertEquals(landing, b.effects.single { it.kind == BattleSimulation.EffectKind.MISSILE_ARC }.z2, .00001f)
            val flames = b.effects.filter { it.kind == BattleSimulation.EffectKind.SHOCKWAVE && it.radius == .21f }
            assertEquals(6, flames.size)
            for (flame in flames) {
                val dz = flame.z - landing
                assertEquals(.25f * .25f, flame.x * flame.x + dz * dz, .00001f)
            }
            val onFire = enemy(2, x = .25f, z = landing)
            val atOldBack = enemy(3, x = .25f, z = 2.61f)
            b.enemies.addAll(listOf(onFire, atOldBack))
            b.classicWalls.step(3f)
            assertEquals(300f, loss(onFire), .01f)
            assertEquals(0f, loss(atOldBack), 0f)
        }
    }

    @Test fun cauldronInterruptsRangedBossAlreadyBeyondLandingWithoutPullingItCloser() {
        val b = battle("wall_12" to 1)
        val boss = enemy(z = 1.8f, tier = EnemyTier.BOSS).let {
            it.copy(spec = it.spec.copy(rangedStopZ = 1.4f))
        }
        boss.windupTimer = 1f
        b.enemies += boss
        b.classicWalls.step(3f)
        assertEquals(1, b.classicWalls.cauldronCasts)
        assertEquals(0f, boss.windupTimer, 0f)
        assertEquals(1.8f, boss.z, 0f)
        assertEquals(0, b.classicWalls.cauldronThrows)
        assertEquals(0, b.classicWalls.cauldronBossThrows)
    }

    @Test fun cauldronCapturesRagingBossAndLeavesThreePulsesOfFire() {
        val b = battle("wall_12" to 5)
        val e = enemy(tier = EnemyTier.BOSS).apply {
            enraged = true
            windupTimer = 1f
            channel = 1f
            dashSec = 1f
        }
        b.enemies.add(e)
        b.classicWalls.step(.1f)
        assertTrue(e.isHardControlled)
        assertEquals(0f, e.windupTimer, 0f)
        assertEquals(0f, e.channel, 0f)
        assertEquals(0f, e.dashSec, 0f)
        assertEquals(0, b.classicWalls.cauldronThrows)
        b.classicWalls.step(6f)
        assertEquals(1.7f, e.z, .001f)
        assertTrue(e.pauseSec > 0f)
        assertEquals(1, b.classicWalls.cauldronBossThrows)
        assertEquals(1, b.classicWalls.cauldronThrows)
        assertEquals(300f, loss(e), .01f)
        assertEquals(2f, e.burnTimer, .001f)
        assertEquals(90f, e.burnDps, .001f)
    }

    @Test fun cauldronWaitsForTheAttackLineAndPrioritizesRangedBossOverEliteAndNormal() {
        val b = battle("wall_12" to 1)
        val ordinary = enemy(1, -.8f, z = 2f)
        val elite = enemy(2, -.3f, z = 2f, tier = EnemyTier.ELITE)
        val boss = enemy(3, .45f, z = 2.5f, tier = EnemyTier.BOSS).let {
            it.copy(spec = it.spec.copy(rangedStopZ = .70f, immuneFreeze = true, immuneParalyze = true,
                immuneKnockback = true, immunePull = true, immuneStun = true, immuneSlow = true))
        }
        val nearby = enemy(4, .8f, z = 1.2f)
        b.enemies.addAll(listOf(ordinary, elite, boss, nearby))
        b.classicWalls.step(60f)
        assertEquals(0, b.classicWalls.cauldronCasts)
        ordinary.z = ordinary.wallStopZ
        elite.z = elite.wallStopZ
        boss.z = boss.wallStopZ + .5f
        b.classicWalls.step(2.99f)
        assertTrue(boss.isCcImmune && boss.isHardControlled && nearby.isHardControlled)
        assertFalse(ordinary.isHardControlled || elite.isHardControlled)
        assertEquals(0, b.classicWalls.cauldronThrows)
        b.classicWalls.step(.01f)
        assertEquals(2, b.classicWalls.cauldronThrows)
        assertEquals(1, b.classicWalls.cauldronBossThrows)
        b.classicWalls.step(236.9f)
        assertEquals(1, b.classicWalls.cauldronCasts)
        b.classicWalls.step(.1f)
        assertEquals(2, b.classicWalls.cauldronCasts)
        assertTrue(elite.isHardControlled)
        assertFalse(ordinary.isHardControlled)
        b.begin("wall_12" to 1)
        assertEquals(0, b.classicWalls.cauldronCasts)
        assertEquals(0, b.classicWalls.cauldronThrows)
        assertEquals(0, b.classicWalls.cauldronBossThrows)
    }

    @Test fun cauldronIgnoresTreesAndDoesNotThrowDeadOrAlreadyTeleportedUnits() {
        val b = battle("wall_12" to 1, "wall_19" to 1)
        val tree = enemy(1, x = .25f)
        b.enemies.add(tree)
        b.advancedWalls.contact(tree, false)
        assertTrue(b.advancedWalls.rooted(tree))
        b.classicWalls.step(.2f)
        assertEquals(0, b.classicWalls.cauldronCasts)
        val boss = enemy(2, tier = EnemyTier.BOSS)
        val dead = enemy(3)
        b.enemies.addAll(listOf(boss, dead))
        b.classicWalls.step(.1f)
        assertEquals(.25f, tree.x, .001f)
        dead.hp = 0f
        boss.z = BattleSimulation.SPAWN_Z
        b.classicWalls.step(3f)
        assertEquals(BattleSimulation.SPAWN_Z, boss.z, 0f)
        assertEquals(1, b.classicWalls.cauldronCasts)
        assertEquals(0, b.classicWalls.cauldronThrows)
        assertEquals(0, b.classicWalls.cauldronBossThrows)
    }

    @Test fun duckThrowsOnlyNormalUnitsAndSplashCanHitElites() {
        val b = battle("wall_13" to 5)
        val normal = enemy()
        val boss = enemy(2, tier = EnemyTier.BOSS)
        val elite = enemy(3, z = 2.40f, tier = EnemyTier.ELITE)
        b.enemies.addAll(listOf(normal, boss, elite))
        b.classicWalls.step(.6f)
        assertTrue(normal.z > 2f)
        assertTrue(boss.z < .4f)
        assertEquals(0f, loss(boss), 0f)
        assertEquals(3000f, loss(normal), .01f)
        assertEquals(3000f, loss(elite), .01f)
    }

    @Test fun bronzeColumnsPierceThreeTargetsThenExplodeAndReplaceConsumedLayers() {
        val b = battle("wall_14" to 1)
        val pack = List(4) { enemy(it, z = .5f + it * .5f) }
        b.enemies.addAll(pack)
        b.classicWalls.step(179f)
        assertEquals(0f, b.shieldHp, 0f)
        b.classicWalls.step(3f)
        assertEquals(400f, loss(pack[0]), .01f)
        assertEquals(1000f, loss(pack[2]), .01f)
        assertEquals(0f, loss(pack[3]), 0f)
        assertEquals(30f, b.shieldHp, .01f)
        b.classicWalls.step(360f)
        assertEquals(60f, b.shieldHp, .01f)
        b.resolveWallHit(null, 25f)
        assertEquals(35f, b.shieldHp, .01f)
        b.classicWalls.step(180f)
        assertEquals(60f, b.shieldHp, .01f)
    }
}
