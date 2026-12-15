package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.Companion.SPAWN_Z
import com.starport.defense.mr.domain.engine.BattleSimulation.Companion.WALL_Z
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveBullet
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.advanceFieldShot
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ElementType
import org.junit.Assert.*
import org.junit.Test

class FieldRicochetTest {
    private val sim = BattleSimulation(98L).apply {
        val stats = CombatBonuses(mercLeftId = "", mercRightId = "",
            equippedRegularSkinIds = setOf("skin_cryo_g4"))
        start(StarportCatalog.stages.first(), stats, mapOf("gun" to 1), false)
        enemies.clear()
        cooldowns["gun"] = 999f
    }

    private fun shot(x: Float, z: Float, vx: Float, vz: Float, skill: String = "gun", bounces: Int = 2) =
        LiveBullet(800, x, z, .1f, vx, vz, damage = 10f, element = ElementType.PHYSICAL,
            colorHex = 0L, pierceLeft = 2, canSplit = false, sourceSkill = skill, life = 1f,
            wallBounceLeft = bounces, reboundLeft = if (skill == "cryo") 1 else 0)

    @Test fun allFourWallsReflectOnlyTheNormalAndPreserveTheDistanceTravelled() {
        for (skill in listOf("gun", "thermo")) for (sign in listOf(-1, 1)) {
            val side = shot(.90f * sign, 1.5f, 2f * sign, .5f, skill)
            sim.advanceFieldShot(side, .05f)
            assertEquals(.92f * sign, side.x, .00001f)
            assertEquals(1.525f, side.z, .00001f)
            assertEquals(-2f * sign, side.vx, 0f)
            assertEquals(.5f, side.vz, 0f)
            assertEquals(1, side.wallBounceLeft)

            val wall = if (sign > 0) SPAWN_Z else WALL_Z
            val end = shot(0f, wall - .06f * sign, .5f, 2f * sign, skill)
            sim.advanceFieldShot(end, .05f)
            assertEquals(.025f, end.x, .00001f)
            assertEquals(wall - .04f * sign, end.z, .00001f)
            assertEquals(.5f, end.vx, 0f)
            assertEquals(-2f * sign, end.vz, 0f)
            assertEquals(1, end.wallBounceLeft)
        }
    }

    @Test fun aCornerCostsOneBounceButTwoDistinctContactsCostTwo() {
        val corner = shot(.92f, SPAWN_Z - .04f, 2f, 2f)
        sim.advanceFieldShot(corner, .05f)
        assertEquals(1, corner.wallBounceLeft)
        assertEquals(.90f, corner.x, .00001f)
        assertEquals(SPAWN_Z - .06f, corner.z, .00001f)

        val both = shot(.94f, SPAWN_Z - .06f, 2f, 2f)
        val split = both.copy()
        sim.advanceFieldShot(both, .05f)
        repeat(5) { sim.advanceFieldShot(split, .01f) }
        assertEquals(0, both.wallBounceLeft)
        assertEquals(0, split.wallBounceLeft)
        assertEquals(both.x, split.x, .00001f)
        assertEquals(both.z, split.z, .00001f)
        val last = shot(.94f, SPAWN_Z - .06f, 2f, 2f, bounces = 1)
        sim.advanceFieldShot(last, .05f)
        assertEquals(0, last.wallBounceLeft)
        assertTrue(last.vx < 0f && last.vz > 0f && last.z > SPAWN_Z)
    }

    @Test fun enteringFromBehindTheWallOrLeavingBeyondAnEdgeDoesNotSpendACharge() {
        for (b in listOf(shot(0f, .118f, 0f, 2f), shot(0f, .118f, 0f, -2f),
            shot(.96f, 1f, -2f, 0f), shot(.95f, .10f, 2f, .1f))) {
            sim.advanceFieldShot(b, .05f)
            assertEquals(2, b.wallBounceLeft)
        }
        val plain = shot(0f, SPAWN_Z - .01f, 0f, 1f, bounces = 0)
        sim.advanceFieldShot(plain, .05f)
        assertTrue(plain.z > SPAWN_Z)
    }

    @Test fun cryoRetracesFromASideWallAndLaysItsNextCircleOnTheReturnLeg() {
        val cone = shot(.94f, 1f, 2f, 1f, "cryo", bounces = 0)
        cone.hitIds.add(18)
        cone.iceCircleIn = .03
        sim.advanceFieldShot(cone, .05f)
        assertEquals(0, cone.reboundLeft)
        assertTrue(cone.hitIds.isEmpty())
        assertEquals(.88f, cone.x, .00001f)
        assertEquals(.97f, cone.z, .00001f)
        val circle = sim.frostTrails.single()
        assertEquals(.92f, circle.x, .00001f)
        assertEquals(.99f, circle.z, .00001f)
        circle.advance(.05f)
        assertEquals(3.98f, circle.life, .00001f)
        assertEquals(.48, cone.iceCircleIn, .00001)
    }

    @Test fun slowConesRetraceTheLaneAndLongShotsReachSuccessiveOppositeWalls() {
        val cone = shot(0f, SPAWN_Z - .01f, 0f, 1.015f, "cryo", bounces = 0)
        sim.advanceFieldShot(cone, .02f)
        assertTrue(cone.life > 2.6f)
        repeat(52) { sim.advanceFieldShot(cone, .05f) }
        assertTrue(cone.z < WALL_Z + .09f && cone.life > 0f)
        for (skill in listOf("gun", "thermo")) {
            val long = shot(0f, SPAWN_Z - .01f, 0f, 1.5f, skill, bounces = 3)
            repeat(75) { sim.advanceFieldShot(long, .05f) }
            assertEquals(0, long.wallBounceLeft)
            assertTrue(long.vz < 0f && long.life > 0f)
        }
    }

    @Test fun hittingAMonsterUsesPierceWithoutRedirectingToNearbyMonsters() {
        for (i in 0..1) sim.enemies.add(LiveEnemy(101 + i, StarportCatalog.enemyMap.getValue("sw_grub"),
            i * .3f, 1f, 0f, 10000f, 10000f, 0f, 0f, 0))
        val b = shot(0f, .95f, 0f, 1f)
        sim.bullets.add(b)
        sim.step(.05f)
        assertEquals(setOf(101), b.hitIds)
        assertEquals(1, b.pierceLeft)
        assertEquals(2, b.wallBounceLeft)
        assertEquals(0f, b.vx, 0f)
        assertEquals(1f, b.vz, 0f)
    }
}
