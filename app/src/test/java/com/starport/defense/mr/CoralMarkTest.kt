package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.CoralMark
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.CoralMarks
import com.starport.defense.mr.domain.engine.threatHud
import com.starport.defense.mr.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class CoralMarkTest {
    private val skill = "star_barrage"
    private val base = CombatBonuses(
        atkFlat = 100, critRate = 0f, mercLeftId = "", mercRightId = "",
        commanderSkinId = "", coreSkinId = "", startCoreSkill = "",
        initialLearnedSkillsFromCores = listOf(skill),
    )

    private fun battle(star: Int, bonus: CombatBonuses = base, level: Int = 1) = BattleSimulation(812L).apply {
        val stats = if (star == 0) bonus else bonus.copy(
            equippedRegularSkinIds = setOf(CoralMark.ID), equippedSkinStars = mapOf(CoralMark.ID to star),
        )
        start(StarportCatalog.stages.first(), stats, mapOf(skill to level), coop = false)
        enemies.clear()
        cooldowns["gun"] = 999f
        cooldowns[skill] = 999f
    }

    private fun unit(id: Int, x: Float = 0f, tier: EnemyTier = EnemyTier.NORMAL, hp: Float = 100_000f,
                     fireImmune: Boolean = false, physicalImmune: Boolean = false) =
        LiveEnemy(id, StarportCatalog.enemyMap.getValue("sw_grub").copy(
            weakElements = emptySet(), speedFactor = 0f, negativeDurReduce = 0f, immuneKnockback = true,
            immuneFire = fireImmune, absoluteImmunePhysical = physicalImmune, tier = tier,
        ), x, .85f, 0f, hp, hp, 0f, 0f, 0)

    private fun nuke(sim: BattleSimulation) {
        sim.takenEntryIds.add("barrage_nuke")
        sim.cooldowns[skill] = 0f
        sim.step(.01f)
    }

    @Test fun onlyMainBombContactsChargeAndEveryNuclearComponentHasToConnect() {
        for (rank in 0..5) {
            val sim = battle(rank, level = 31)
            val normal = unit(901)
            val resistant = unit(902, fireImmune = true)
            val immune = unit(903, fireImmune = true, physicalImmune = true)
            sim.enemies.addAll(listOf(normal, resistant, immune))
            sim.takenEntryIds.add("barrage_rain")
            nuke(sim)
            repeat(8) { sim.step(.05f) }
            val layers = if (rank == 0) 0 else if (rank == 5) 2 else 1
            assertEquals(2 * layers, normal.coralStacks)
            assertEquals(layers, resistant.coralStacks)
            assertEquals(0, immune.coralStacks)
        }
    }

    @Test fun ordinaryBombContactsAndOverlapsCountPerVictimEvenBeyondFourTargets() {
        val sim = battle(1, base.copy(perSkillGemRadiusBonus = mapOf(skill to 2f)))
        val crowd = List(6) { unit(it + 901, it * .02f).apply { coralStacks = 9 } }
        sim.enemies.addAll(crowd)
        val counts = mutableMapOf<Int, Int>()
        sim.skillContactSink = BattleSimulation.SkillContactSink { e, source, _ ->
            if (source == skill) counts[e.id] = counts.getOrDefault(e.id, 0) + 1
        }
        sim.cooldowns[skill] = 0f
        sim.step(.01f)
        for (victim in crowd) {
            // Three primary bombs, six overlapping detonations, no recursive charges.
            assertEquals(9, counts[victim.id])
            assertEquals(2, victim.coralStacks)
        }
    }

    @Test fun oneExplosionPerCenterEvenWhenTheFirstBlastKillsTheSecondSource() {
        val sim = battle(1)
        val marks = CoralMarks(sim, 1)
        val first = unit(901)
        val second = unit(902, .05f, hp = 800f)
        val near = unit(903, .10f)
        val far = unit(904, .89f)
        sim.enemies.addAll(listOf(first, second, near, far))
        for (unit in listOf(first, second)) {
            unit.coralStacks = 9
            marks.hit(unit, -1f)
        }
        marks.resolve(100f)
        assertEquals(94_000f, first.hp, .1f)
        assertTrue(second.hp <= 0f)
        assertEquals(94_000f, near.hp, .1f)
        assertEquals(100_000f, far.hp, .1f)
        assertTrue(sim.enemies.all { it.coralStacks == 0 })
        marks.resolve(100f)
        assertEquals(94_000f, first.hp, .1f)
    }

    @Test fun critRateCritDamagePhysicalAndExplosionBonusesAreEachAppliedOnce() {
        val sim = battle(5, base.copy(critRate = .50f, critDmg = 2.5f, physDmgBonus = .5f, allExplosionDmgBonus = .2f))
        val center = unit(901).apply { coralStacks = 8 }
        sim.enemies.add(center)
        repeat(99) { sim.enemies.add(unit(902 + it)) }
        val marks = CoralMarks(sim, 5)
        marks.hit(center, 1f)
        marks.resolve(100f)
        val critical = sim.enemies.count { it.hp == 77_500f }
        val regular = sim.enemies.count { it.hp == 91_000f }
        assertTrue(critical in 25..75)
        assertEquals(100, critical + regular)
        assertTrue(sim.enemies.all { it.coralAftershock == 10f })
    }

    @Test fun perRankVulnerabilityAndTimedDebuffDoNotMultiplyTheSameBonusTwice() {
        for (rank in 1..5) {
            val sim = battle(rank)
            val target = unit(901, tier = EnemyTier.BOSS)
            sim.enemies.add(target)
            val marks = CoralMarks(sim, rank)
            target.coralStacks = 4
            val badge = threatHud(sim.enemies, 0f, false, 1f).single().debuffs.single()
            assertEquals(EnemyDebuff.VULNERABLE, badge.kind)
            assertEquals(4, badge.stacks)
            assertNull(badge.seconds)
            val hit = sim.applyDamage(target, 100f, ElementType.ICE, "cryo", allowProc = false)
            assertEquals(100f + 4 * (3.5f + .5f * rank), hit, .01f)
            target.coralStacks = if (rank == 5) 8 else 9
            marks.hit(target, 1f)
            val before = target.hp
            marks.resolve(100f)
            assertEquals(100f * (25 + 5 * rank), before - target.hp, .01f)
            assertEquals(0, target.coralStacks)
            val after = sim.applyDamage(target, 100f, ElementType.ICE, "cryo", allowProc = false)
            assertEquals(if (rank == 5) 130f else 100f, after, .01f)
        }
    }

    @Test fun deathPassTransfersToPriorityTargetAndDetonatesAtItsPosition() {
        val sim = battle(1)
        val dead = unit(901).apply { coralStacks = 6; hp = 0f }
        val small = unit(902, .01f)
        val elite = unit(903, .80f, EnemyTier.ELITE).apply { coralStacks = 4 }
        sim.enemies.addAll(listOf(dead, small, elite))
        sim.step(.01f)
        assertEquals(0, dead.coralStacks)
        assertEquals(0, elite.coralStacks)
        assertTrue(elite.hp < 100_000f)
        assertEquals(100_000f, small.hp, .1f)
    }
}
