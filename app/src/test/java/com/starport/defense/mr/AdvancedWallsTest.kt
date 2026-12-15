package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.BattleSimulation.WallHitFlags
import com.starport.defense.mr.domain.engine.BattleSimulation.WallHitOutcome
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ControlType
import com.starport.defense.mr.domain.model.EnemyTier
import org.junit.Assert.*
import org.junit.Test

class AdvancedWallsTest {
    private val firstStage = StarportCatalog.stages.first()
    private val ordinary = StarportCatalog.enemyMap.getValue("sw_grub")
        .copy(weakElements = emptySet(), negativeDurReduce = 0f, immunePull = false)
    private fun target(id: Int = 1, x: Float = 0f, z: Float = 1f, tier: EnemyTier = EnemyTier.NORMAL) =
        LiveEnemy(id, ordinary.copy(tier = tier), x, z, 0f, 100_000f, 100_000f, 0f, 0f, 0)

    private fun setup(vararg walls: Pair<String, Int>) = BattleSimulation(216L).apply {
        start(firstStage, CombatBonuses(atkFlat = 100, critRate = 0f, wallMaxHp = 1000,
            activeWallStars = walls.toMap()), emptyMap(), false)
        enemies.clear()
    }

    @Test fun dunesSeparateDrawSealAndExplosionAndExcludeElitesFromControl() {
        for (star in 1..5) {
            val sim = setup("wall_15" to star)
            val regular = target()
            val elite = target(2, tier = EnemyTier.ELITE)
            sim.enemies.addAll(listOf(regular, elite))
            sim.advancedWalls.step(44.9f)
            assertTrue(regular.z > 1f)
            assertEquals(1f, elite.z, 0f)
            assertEquals(0f, regular.stunTimer, 0f)
            sim.advancedWalls.step(.1f)
            assertEquals(2f, regular.stunTimer, .001f)
            assertEquals(0f, elite.stunTimer, 0f)
            assertEquals(regular.maxHp, regular.hp, .01f)
            sim.advancedWalls.step(2f)
            val loss = listOf(400f, 600f, 800f, 1800f, 2000f)[star - 1]
            assertEquals(loss, regular.maxHp - regular.hp, .01f)
            assertEquals(loss, elite.maxHp - elite.hp, .01f)
        }
    }

    @Test fun threadsPulseEveryFifthSecondAndCollapseOnlyWhenStretched() {
        for (star in 1..5) {
            val sim = setup("wall_16" to star)
            val near = target()
            val far = target(2, z = 1.2f)
            sim.enemies.addAll(listOf(near, far))
            sim.advancedWalls.step(50.19f)
            assertEquals(near.maxHp, near.hp, 0f)
            sim.advancedWalls.step(.01f)
            val pulse = (4 + (star - 1) / 2) * (40f + 20f * star)
            assertEquals(pulse, near.maxHp - near.hp, .1f)
            assertEquals(near.hp, far.hp, .01f)
            far.z = 2.3f
            sim.advancedWalls.step(.2f)
            assertEquals(far.z, near.z, .01f)
            assertEquals(2 * pulse + 450f + 50f * star, near.maxHp - near.hp, .1f)
            far.hp = 0f
            val left = near.hp
            sim.advancedWalls.step(1f)
            assertEquals(left, near.hp, .01f)
        }
    }

    @Test fun musicRefreshesOneSuppressionAndOnlyFiveStarsSuppressMajors() {
        for (star in 1..5) {
            val sim = setup("wall_17" to star)
            val ordinary = target()
            val major = target(2, tier = EnemyTier.BOSS)
            sim.enemies.addAll(listOf(ordinary, major))
            val n = listOf(3, 4, 5, 5, 5)[star - 1]
            val interval = if (star == 5) 2f else 1f
            val damage = 100f * (3 + star)
            sim.advancedWalls.step(59.99f)
            for (wave in 1..n) {
                if (wave > 1) sim.advancedWalls.step(interval - .01f)
                assertEquals(damage * (wave - 1), ordinary.maxHp - ordinary.hp, .01f)
                sim.advancedWalls.step(.01f)
                assertEquals(damage * wave, ordinary.maxHp - ordinary.hp, .01f)
            }
            assertEquals(.8f, sim.advancedWalls.movementScale(ordinary), .001f)
            assertEquals(0f, ordinary.slowTimer, 0f)
            assertEquals(1.25f + .05f * star, sim.advancedWalls.attackIntervalScale(ordinary), .001f)
            assertEquals(if (star == 5) .60f else 1f, sim.advancedWalls.attackScale(major), .001f)
            sim.resolveWallHit(ordinary, 100f)
            assertEquals(85f - 5f * star, sim.maxHp - sim.hp, .01f)
            sim.advancedWalls.step(interval - .01f)
            assertTrue(sim.advancedWalls.attackScale(ordinary) < 1f)
            sim.advancedWalls.step(.01f)
            assertEquals(1f, sim.advancedWalls.attackScale(ordinary), 0f)
            assertEquals(1f, sim.advancedWalls.movementScale(ordinary), 0f)
            assertEquals(damage * n, ordinary.maxHp - ordinary.hp, .01f)
            sim.advancedWalls.step(60f - n * interval)
            assertEquals(damage * (n + 1), ordinary.maxHp - ordinary.hp, .01f)
        }
    }

    @Test fun soundRadiusCountsBodySizeAtEachRankAndSuppressionRespectsResistance() {
        for ((i, radius) in listOf(1f, 1.233f, 1.467f, 1.7f, 1.933f).withIndex()) {
            val sim = setup("wall_17" to i + 1)
            val inside = target().copy(spec = ordinary.copy(negativeDurReduce = .5f))
            val boundary = BattleSimulation.WALL_Z + radius + inside.hitRadius
            inside.z = boundary - .001f
            val outside = target(2, z = boundary + .001f)
            sim.enemies.addAll(listOf(inside, outside))
            sim.advancedWalls.step(60f)
            assertTrue(inside.hp < inside.maxHp)
            assertTrue(sim.advancedWalls.attackScale(inside) < 1f)
            assertEquals(outside.maxHp, outside.hp, .01f)
            assertEquals(1f, sim.advancedWalls.attackScale(outside), 0f)
            sim.advancedWalls.step(if (i == 4) 1f else .5f)
            assertEquals(1f, sim.advancedWalls.attackScale(inside), 0f)
        }
    }

    @Test fun puppetGhostCollisionAndClosingFlashAreSeparate() {
        for (star in 1..5) {
            val sim = setup("wall_18" to star)
            val e = target(z = 2.4f)
            sim.enemies.addAll(listOf(e, target(2)))
            sim.advancedWalls.step(60.95f)
            assertEquals(800f, e.maxHp - e.hp, .01f)
            assertEquals(listOf(1f, 1.5f, 2f, 2.5f, 3f)[star - 1], e.fearTimer, .001f)
            assertEquals(0f, e.stunTimer, 0f)
            val before = e.hp
            sim.advancedWalls.step(.05f)
            assertEquals(1000f, before - e.hp, .01f)
        }
    }

    @Test fun everyTheatreRankHoldsOneReadyCastUntilAnEnemyEntersTheSameDepth() {
        for (star in 1..5) {
            val sim = setup("wall_18" to star)
            val far = target(1, x = .85f, z = BattleSimulation.WALL_CONTACT_Z + 1.301f)
            val entrant = target(2, z = BattleSimulation.WALL_CONTACT_Z + 1.30f)
            entrant.burrowed = true
            sim.enemies.addAll(listOf(far, entrant))
            sim.advancedWalls.step(185f)
            assertEquals(0f, sim.wallCooldownHud().single().remainingSec, .001f)
            assertEquals(far.maxHp, far.hp, 0f)
            sim.advancedWalls.refund(.5f)
            entrant.burrowed = false
            sim.advancedWalls.step(.95f)
            assertEquals(59.05f, sim.wallCooldownHud().single().remainingSec, .001f)
            assertEquals(800f, entrant.maxHp - entrant.hp, .01f)
            assertEquals(.5f + .5f * star, entrant.fearTimer, .001f)
            sim.advancedWalls.step(.05f)
            assertEquals(1800f, entrant.maxHp - entrant.hp, .01f)
            sim.advancedWalls.refund(.5f)
            assertEquals(29.5f, sim.wallCooldownHud().single().remainingSec, .001f)
            sim.advancedWalls.step(29.5f)
            assertEquals(60f, sim.wallCooldownHud().single().remainingSec, .001f)
            sim.advancedWalls.step(1f)
            assertEquals(3600f, entrant.maxHp - entrant.hp, .01f)
        }
    }

    @Test fun fearWorksThroughRageImmunityAndPhysicalBlocksWithoutDealingImmuneDamage() {
        for (tier in EnemyTier.entries) {
            val sim = setup("wall_18" to 4)
            val e = target(tier = tier).copy(spec = ordinary.copy(tier = tier, codexId = "N16",
                immuneFreeze = true, immuneStun = true, immuneParalyze = true, immuneSlow = true,
                immunePull = true, immuneKnockback = true, absoluteImmunePhysical = true))
            e.phaseArmor = 1f
            e.enraged = tier == EnemyTier.BOSS
            e.windupTimer = .2f
            e.channel = 1f
            e.dashSec = .7f
            sim.enemies.add(e)
            sim.advancedWalls.step(61f)
            assertEquals(e.maxHp, e.hp, 0f)
            assertEquals(2.5f, e.fearTimer, .001f)
            assertEquals(1f, e.phaseArmor, 0f)
            assertTrue(e.isHardControlled && !e.isFrozenAny)
            assertEquals(0f, e.channel + e.dashSec + e.windupTimer, 0f)
            assertEquals(WallHitOutcome.NO_HIT, sim.resolveWallHit(e, 100f))
        }
    }

    @Test fun curtainOnlyRollsBelowEachRanksHealthThresholdAfterTheFixedHit() {
        for ((i, line) in listOf(500f, 1000f, 2000f, 4000f, 6000f).withIndex()) {
            val sim = setup("wall_18" to i + 1)
            // Spawn the targets behind the trails, after even the larger boss body is clear.
            fun victim(id: Int, after: Float, tier: EnemyTier = EnemyTier.NORMAL) =
                target(id, x = .38f, z = 2.8f, tier = tier).apply { hp = 1000f + after }
            val below = List(96) { victim(10 + it, line - 1f) }
            val at = List(32) { victim(200 + it, line) }
            val majors = List(32) { victim(300 + it, line - 1f, if (it % 2 == 0) EnemyTier.BOSS else EnemyTier.ELITE) }
            sim.enemies.add(target())
            sim.advancedWalls.step(60.9f)
            sim.enemies.addAll(below + at + majors)
            sim.advancedWalls.step(.1f)
            assertTrue(below.count { it.hp <= 0f } in 28..68)
            assertTrue(at.all { it.hp == line })
            for (e in majors) assertEquals("rank ${i + 1} ${e.spec.tier}", line - 1f, e.hp, .01f)
        }
    }

    @Test fun curseIsMeleeOnlyStopsDisplacementBurstsAndRespectsRecharge() {
        for (star in 1..5) {
            val sim = setup("wall_19" to star)
            val e = target()
            sim.enemies.add(e)
            sim.resolveWallHit(e, 10f, WallHitFlags(isRanged = true, isMelee = false))
            assertFalse(sim.advancedWalls.rooted(e))
            sim.resolveWallHit(e, 10f)
            assertTrue(sim.advancedWalls.rooted(e))
            assertEquals(WallHitOutcome.NO_HIT, sim.resolveWallHit(e, 10f))
            assertFalse(sim.applyControl(e, ControlType.PULL, .1f))
            assertFalse(sim.applyControl(e, ControlType.KNOCKBACK, .1f))
            sim.advancedWalls.step(3f)
            assertFalse(sim.advancedWalls.rooted(e))
            assertEquals(maxOf(0, star - 3) * 300f, e.maxHp - e.hp, .01f)
            sim.advancedWalls.step(191f - 15f * star)
            sim.resolveWallHit(e, 10f)
            assertFalse(sim.advancedWalls.rooted(e))
            sim.advancedWalls.step(1f)
            sim.resolveWallHit(e, 10f)
            assertTrue(sim.advancedWalls.rooted(e))
        }
    }

    @Test fun arkHonoursChargeCadenceVulnerabilityAndCrossCoverage() {
        for (star in 1..5) {
            val sim = setup("wall_22" to star)
            val mid = target()
            val side = target(2, x = .74f, z = .45f)
            sim.enemies.addAll(listOf(mid, side))
            sim.advancedWalls.step(60.49f)
            assertEquals(mid.maxHp, mid.hp, .01f)
            sim.advancedWalls.step(.01f)
            val first = 2500f + 500 * star
            val amp = when (star) { 5 -> .20f; 3,4 -> .15f; else -> .1f }
            assertEquals(first, mid.maxHp - mid.hp, .01f)
            assertEquals(amp, mid.vulnerablePct, .001f)
            assertEquals(10f, mid.vulnerableTimer, .001f)
            assertEquals(if (star >= 3) first else 0f, side.maxHp - side.hp, .01f)
            sim.advancedWalls.step(2.5f)
            assertEquals(first * (1 + 5 * (1 + amp)), mid.maxHp - mid.hp, .1f)
        }
    }

    @Test fun moonlightAccumulatesToLimitThenReplacesSpentBlock() {
        for (star in 1..5) {
            val sim = setup("wall_23" to star)
            val e = target()
            sim.enemies.add(e)
            sim.advancedWalls.step(90f)
            assertEquals(4500f + 500f * star, e.maxHp - e.hp, .01f)
            assertEquals(1, sim.wallBlockStacks)
            sim.advancedWalls.step(8 * 90f)
            assertEquals(3 + star, sim.wallBlockStacks)
            sim.resolveWallHit(e, 500f)
            assertEquals(2 + star, sim.wallBlockStacks)
            assertEquals(sim.maxHp, sim.hp, .01f)
            sim.advancedWalls.step(90f)
            assertEquals(3 + star, sim.wallBlockStacks)
        }
    }

    @Test fun harvestAccountsForRowsFiveTicksScythePercentWaveAndOwnShieldCap() {
        for (star in 1..5) {
            val sim = setup("wall_24" to star)
            val e = target(z = .6f)
            sim.enemies.add(e)
            sim.addWallShield(500f)
            sim.advancedWalls.step(110.5f)
            assertEquals(.5f, sim.advancedWalls.movementScale(e), .001f)
            assertEquals(1f, sim.advancedWalls.movementScale(target(z = 2.75f)), .001f)
            assertEquals(1f, sim.advancedWalls.movementScale(target(z = .8f).apply { enraged = true }), .001f)
            assertEquals(e.maxHp, e.hp, .01f)
            sim.advancedWalls.step(4.5f)
            assertEquals(1f, sim.advancedWalls.movementScale(e), .001f)
            val damage = 5 * (400f + 100f * star) + 2500f + 500f * star + if (star >= 3) 1000f else 0f
            assertEquals(damage, e.maxHp - e.hp, .01f)
            assertEquals(500f + (3 + (star - 1) / 2) * (15f + 5f * star), sim.shieldHp, .1f)
            sim.advancedWalls.step(110f)
            val cap = listOf(60f, 90f, 120f, 160f, 200f)[star - 1]
            assertEquals(500f + cap, sim.shieldHp, .1f)
            sim.resolveWallHit(null, 10f)
            sim.advancedWalls.step(110f)
            assertEquals(500f + cap, sim.shieldHp, .1f)
        }
    }

    @Test fun templeIsOneShotPerThresholdWithDelayedTeleportAndHeal() {
        for (star in 1..5) {
            val sim = setup("wall_26" to star)
            val e = target(z = .6f)
            sim.enemies.add(e)
            sim.resolveWallHit(null, 340f)
            assertEquals(4f, sim.wallInvincibleTimer, .01f)
            assertEquals(WallHitOutcome.INVINCIBLE, sim.resolveWallHit(e, 100f))
            sim.advancedWalls.step(3.99f)
            assertEquals(.6f, e.z, .01f)
            sim.advancedWalls.step(.01f)
            assertEquals(when (star) { 1 -> 1.1f; 2,3 -> 1.6f; else -> 2.1f }, e.z, .01f)
            assertEquals(if (star >= 3) 1000f else 660f, sim.hp, .01f)
            e.z = .6f
            sim.advancedWalls.hpChanged(1000f, 660f)
            sim.advancedWalls.step(4f)
            assertEquals(.6f, e.z, .01f)
            sim.advancedWalls.hpChanged(660f, 330f)
            sim.advancedWalls.step(4f)
            assertEquals(star == 5, e.z > .6f)
            e.z = .6f
            sim.advancedWalls.hpChanged(330f, 100f)
            sim.advancedWalls.step(4f)
            assertTrue(e.z > .6f)
        }
    }

    @Test fun threeIndependentWallTimersCancelWhenStartingAnEmptyLoadout() {
        val sim = setup("wall_15" to 3, "wall_23" to 4, "wall_24" to 5)
        sim.enemies.add(target())
        sim.advancedWalls.step(112f)
        assertEquals(1, sim.wallBlockStacks)
        assertTrue(sim.shieldHp > 0f)
        assertTrue(sim.enemies.first().hp < 100_000f)
        sim.start(firstStage, CombatBonuses(activeWallStars = emptyMap()), emptyMap(), false)
        sim.enemies.clear()
        val e = target()
        sim.enemies.add(e)
        sim.advancedWalls.step(240f)
        assertEquals(0, sim.wallBlockStacks)
        assertEquals(0f, sim.shieldHp, 0f)
        assertEquals(100_000f, e.hp, .01f)
    }

    @Test fun harvestWaveHasItsOwnTenThousandAttackCapOutsideTheFields() {
        val sim = setup("wall_24" to 3)
        val e = target(z = 2.5f).apply {
            maxHp = 1_000_000_000f
            hp = 5_000_000f
        }
        sim.enemies.add(e)
        sim.advancedWalls.step(115f)
        // A normal 1% hit would be ten million. 100 attack allows a maximum of one million.
        assertEquals(4_000_000f, e.hp, .1f)
    }

    @Test fun musicAndHarvestDoNotAffectImmuneMovementOrDoubleSlowTheAttackInterval() {
        val sim = setup("wall_17" to 5, "wall_24" to 5)
        val e = target().copy(spec = ordinary.copy(immuneSlow = true))
        sim.enemies.add(e)
        sim.advancedWalls.step(61f)
        assertEquals(1f, sim.advancedWalls.movementScale(e), .0001f)
        assertEquals(1.5f, sim.advancedWalls.attackIntervalScale(e), .0001f)
        assertEquals(0f, e.slowTimer, 0f)
        sim.advancedWalls.step(50f)
        assertEquals(1f, sim.advancedWalls.movementScale(e), .0001f)
        assertEquals(1f, sim.advancedWalls.attackIntervalScale(e), .0001f)
    }

    @Test fun crossingThreeThresholdsInOneImpactOnlyHealsOnceAndNeverResurrects() {
        val sim = setup("wall_26" to 5)
        sim.resolveWallHit(null, 925f)
        sim.advancedWalls.step(4f)
        assertEquals(425f, sim.hp, .01f)
        val lethal = setup("wall_26" to 5)
        lethal.resolveWallHit(null, 1100f)
        lethal.advancedWalls.step(4f)
        assertEquals(0f, lethal.hp, 0f)
    }
}
