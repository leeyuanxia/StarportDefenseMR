package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.BattleSimulation.ShotEmitter
import com.starport.defense.mr.domain.engine.ChildRole
import com.starport.defense.mr.domain.engine.ChronoMercenary
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.EnemyTier
import org.junit.Assert.*
import org.junit.Test

class ChronoMercenaryTest {
    private val baseline = CombatBonuses(
        atkFlat = 80, mercCodexAtk = 20, critRate = 0f,
        mercLeftId = ChronoMercenary.ID, mercRightId = "",
    )
    private fun battle(stats: CombatBonuses = baseline, coop: Boolean = false) =
        BattleSimulation(287L).apply {
            start(StarportCatalog.stages.first(), stats, mapOf("gun" to 1), coop)
            activeSkills.clear()
            cooldowns["gun"] = 999f
            enemies.clear()
        }

    private fun BattleSimulation.unit(z: Float, tier: EnemyTier = EnemyTier.NORMAL, x: Float = 0f): LiveEnemy {
        val spec = StarportCatalog.enemyMap.getValue("sw_grub").copy(
            tier = tier, weakElements = emptySet(), immuneEnergyRatio = 0f, softDrElemental = 0f)
        return LiveEnemy(10000 + enemies.size, spec, x, z, 0f, 100000f, 100000f, 0f, 0f, 0)
            .also { it.absoluteLockSec = 999f; enemies.add(it) }
    }

    @Test fun threeLocksRefillIndependentlyAndLateMarksOutliveTheCast() {
        val b = battle()
        val reserve = b.unit(2f)
        val first = b.unit(.4f)
        val second = b.unit(.5f)
        val third = b.unit(.6f)
        val extra = b.unit(2.2f)
        val c = b.chronoMercenary
        c.step(19.95f)
        assertNull(c.target(0))
        c.step(.05f)
        assertSame(first, c.target(0))
        assertSame(second, c.target(1))
        assertSame(third, c.target(2))
        assertEquals(4f, c.activeSeconds, .0001f)
        assertEquals(3f, c.markSeconds(1), .0001f)
        repeat(9) { c.step(.1f) }
        first.preciseHp = 0.0
        c.step(.1f)
        assertSame(reserve, c.target(0))
        assertEquals(3f, c.markSeconds(0), .0001f)
        assertEquals(2f, c.markSeconds(1), .0001f)
        repeat(19) { c.step(.1f) }
        assertTrue(second.hp > 0 && third.hp > 0)
        c.step(.1f)
        assertEquals(0f, second.hp, 0f)
        assertEquals(0f, third.hp, 0f)
        assertTrue(reserve.hp > 0)
        assertSame(extra, c.target(1))
        assertNull(c.target(2))
        repeat(10) { c.step(.1f) }
        assertEquals(0f, reserve.hp, 0f)
        assertEquals(0f, c.activeSeconds, 0f)
        assertNull(c.target(1))
        assertSame(extra, c.markedTarget(1))
        assertEquals(2f, c.markSeconds(1), .0001f)
        val remaining = extra.hp
        repeat(19) { c.step(.1f) }
        assertEquals(remaining, extra.hp, 0f)
        c.step(.1f)
        assertEquals(0f, extra.hp, 0f)
        assertNull(c.markedTarget(1))
        val late = b.unit(1f)
        c.step(13.95f)
        assertNull(c.target(0))
        c.step(.05f)
        assertSame(late, c.target(0))
    }

    @Test fun eightEnergyPulsesOnMajorsWithoutExecutionAndNoPropLocks() {
        val b = battle(baseline.copy(energyDmgBonus = .5f, physDmgBonus = 3f))
        val crate = b.unit(.2f).apply { objectRole = ChildRole.CRATE }
        val hidden = b.unit(.21f).apply { burrowed = true }
        val elite = b.unit(.5f, EnemyTier.ELITE)
        val boss = b.unit(.6f, EnemyTier.BOSS)
        val c = b.chronoMercenary
        c.step(20f)
        assertSame(elite, c.target(0))
        assertSame(boss, c.target(1))
        assertNull(c.target(2))
        assertNull(c.markedTarget(0))
        assertNull(c.markedTarget(1))
        assertEquals(90f, elite.maxHp - elite.hp, .01f)
        repeat(80) { c.step(.05f) }
        for (e in listOf(elite,boss)) {
            assertEquals(720f, e.maxHp - e.hp, .01f)
            b.finishChronoMark(e, "merc_left")
            assertTrue(e.hp > 0f)
        }
        assertEquals(hidden.maxHp, hidden.hp, 0f)
        assertEquals(crate.maxHp, crate.hp, 0f)
        assertEquals(0, b.instakillProcs)
    }

    @Test fun aMarkedShieldedMinionDiesOnceWithoutSpendingGemProcs() {
        val b = battle()
        val e = b.unit(1.3f).apply {
            preciseHp = 4_500_000_000.0
            preciseShield = 5_000_000.0
        }
        val c = b.chronoMercenary
        c.step(20f)
        b.pauseBattle()
        repeat(80) { b.step(.05f) }
        assertEquals(3f, c.markSeconds(0), .0001f)
        b.resumeBattle()
        repeat(59) { b.step(.05f) }
        assertTrue(e.hp > 0 && e.shield > 0)
        b.step(.05f)
        assertEquals(0f, e.hp, 0f)
        assertEquals(0f, e.shield, 0f)
        assertEquals(1, b.kills)
        assertTrue(b.xp > 0)
        assertEquals(0, b.instakillFinishes)
        assertTrue(b.dpsMap.getValue("merc_left") > 4_500_000_000f)
        repeat(5) { b.step(.05f) }
        assertEquals(1, b.kills)
    }

    @Test fun fourthAndEighthActualShotsPushFromEitherSlot() {
        for (left in listOf(true, false)) {
            val b = battle(if (left) baseline else baseline.copy(mercLeftId = "", mercRightId = ChronoMercenary.ID))
            val c = b.chronoMercenary
            val side = if (left) ShotEmitter.LEFT else ShotEmitter.RIGHT
            assertEquals(side, c.emitter)
            val e = b.unit(.8f, EnemyTier.ELITE, if (left) -.56f else .56f)
            val seen = linkedMapOf<Int,Boolean>()
            for (frame in 1..520) {
                // Keep wave two from feeding draft XP or intercepting the last projectile.
                b.enemies.removeAll { it !== e }
                b.step(.05f)
                for (shot in b.bullets) if (shot.launch?.emitter == side) seen[shot.id] = shot.chronoPush
                if (seen.size >= 8 && b.bullets.none { it.launch?.emitter == side }) break
            }
            assertEquals(listOf(false,false,false,true,false,false,false,true), seen.values.toList())
            assertEquals(.92f, e.z, .001f)
        }
    }

    @Test fun newBattleClearsMarksCountersAndCoopDisablesBothSlots() {
        val b = battle()
        val e = b.unit(1f)
        val c = b.chronoMercenary
        c.step(20f)
        repeat(3) { assertFalse(c.nextShotPushes(ShotEmitter.LEFT)) }
        b.start(StarportCatalog.stages.first(), baseline, mapOf("gun" to 1), false)
        assertFalse(c.nextShotPushes(ShotEmitter.LEFT))
        assertNull(c.target(0))
        assertNull(c.markedTarget(0))
        c.step(4f)
        assertTrue(e.hp > 0f)
        for (other in listOf(battle(baseline, true), battle(baseline.copy(mercLeftId = "merc_mk4")))) {
            val unit = other.unit(.9f)
            other.chronoMercenary.step(20f)
            assertNull(other.chronoMercenary.emitter)
            assertEquals(unit.maxHp, unit.hp, 0f)
        }
    }
}

