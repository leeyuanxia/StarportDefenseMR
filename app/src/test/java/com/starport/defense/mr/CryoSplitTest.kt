package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.advanceFieldShot
import com.starport.defense.mr.domain.model.CombatBonuses
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.*
import org.junit.Test

class CryoSplitTest {
    private fun dummy(id: Int, x: Float = 0f, z: Float = 1f) = LiveEnemy(
        id, StarportCatalog.enemyMap.getValue("sw_grub"), x, z, 0f, 10_000f, 10_000f, 0f, 0f, 0,
    )

    private fun cast(ice: Float = 0f, trail: Boolean = false): BattleSimulation {
        val cards = listOf("cryo_mega", "cryo_pierce", "cryo_scatter", "cryo_frostbite_inf", "cryo_slow_heavy")
        val stats = CombatBonuses(
            atkFlat = 100, critRate = 0f, iceDmgBonus = ice, initialLearnedSkillsFromCores = listOf("cryo"),
            coreGrantedEntriesBySkill = mapOf("cryo" to cards.map { listOf(it) }),
            equippedRegularSkinIds = if (trail) setOf("skin_cryo_g4") else emptySet(),
            equippedSkinStars = if (trail) mapOf("skin_cryo_g4" to 1) else emptyMap(),
        )
        return BattleSimulation(903L).apply {
            start(StarportCatalog.stageMap.getValue(7), stats, mapOf("cryo" to 22, "gun" to 1), coop = false)
            enemies.clear()
            enemies.add(dummy(701))
            cooldowns["gun"] = 999f
            cooldowns["cryo"] = 0f
            step(0f)
            enemies.removeAll { it.id != 701 }
            bullets.single().z = 1f
        }
    }

    @Test fun everyGiantContactCanLaunchFiveNewConesButOnlyTheFirstEmitsShards() {
        val sim = cast()
        val original = sim.bullets.single()
        val rear = (-4..4).map { dummy(800 + it, it * .2f, 2f) }
        sim.enemies.addAll(rear)
        sim.step(0f)
        val children = sim.bullets.filter { it.isSplitChild && !it.fragment }
        assertEquals(5, children.size)
        val aimIds = children.map { child ->
            assertTrue(child.vz > 0f)
            assertEquals(original.damage, child.damage, .001f)
            assertEquals(original.vz, hypot(child.vx, child.vz), .001f)
            assertEquals(original.bypassReduction, child.bypassReduction)
            assertEquals(1, child.reboundLeft)
            assertEquals(22, child.skillMetaLv)
            rear.single { abs(child.vx / child.vz - it.x) < .001f }.id
        }
        assertEquals(5, aimIds.distinct().size)
        val second = dummy(702, z = 1.5f)
        sim.enemies.add(second)
        original.z = second.z
        sim.step(0f)
        val all = sim.bullets.filter { it.isSplitChild && !it.fragment }
        assertEquals(10, all.size)
        val next = all.filter { second.id in it.hitIds }
        assertEquals(5, next.size)
        val nextIds = next.map { child ->
            assertTrue(child.vz > 0f)
            assertEquals(second.z, child.z, .001f)
            rear.single { abs(child.vx / child.vz - it.x / (it.z - second.z)) < .001f }.id
        }
        assertEquals(5, nextIds.distinct().size)
        assertEquals(3, sim.bullets.count { it.cryoConeFragment })
    }

    @Test fun onlyMainConeLaysFrostButChildrenStillFreezeAndScatterWithoutRecursion() {
        val sim = cast(trail = true)
        val original = sim.bullets.single()
        val rear = dummy(702, z = 2f)
        sim.enemies.add(rear)
        sim.step(0f)
        val child = sim.bullets.single { it.isSplitChild && !it.fragment }
        val shard = sim.bullets.first { it.fragment }
        sim.advanceFieldShot(shard, .5f)
        assertTrue(sim.frostTrails.isEmpty())
        sim.advanceFieldShot(child, .5f)
        assertTrue(sim.frostTrails.isEmpty())
        sim.advanceFieldShot(original, .5f)
        assertEquals(1, sim.frostTrails.size)
        sim.bullets.retainAll(listOf(child))
        sim.pools.clear()
        sim.enemies.add(dummy(703, z = 2.6f))
        child.z = 2f
        sim.step(0f)
        assertTrue(rear.isFrozenAny)
        assertTrue(rear.frostbiteStacks >= 2)
        assertEquals(sim.negativeDuration(rear, 10f), rear.frostbiteTimer, .01f)
        assertTrue(sim.pools.single().hitsFlying)
        assertEquals(3, sim.bullets.count { it.cryoConeFragment })
        assertEquals(1, sim.bullets.count { !it.fragment })
    }

    @Test fun isolatedImpactDoesNotFireDummyConesAndShardUsesIceBonusOnce() {
        fun damage(bonus: Float): Float {
            val sim = cast(ice = bonus)
            sim.step(0f)
            assertTrue(sim.bullets.none { it.isSplitChild && !it.fragment })
            val shard = sim.bullets.first { it.fragment }
            assertEquals(10f, shard.damage, .001f)
            val rear = dummy(702)
            sim.enemies.clear()
            sim.enemies.add(rear)
            sim.pools.clear()
            sim.bullets.retainAll(listOf(shard))
            sim.step(0f)
            return rear.maxHp - rear.hp
        }
        val base = damage(0f)
        assertTrue(base > 0f)
        assertEquals(base * 1.5f, damage(.5f), .002f)
    }
}
