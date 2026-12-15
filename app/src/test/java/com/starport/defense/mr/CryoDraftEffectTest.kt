package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.StarportSkillData
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.model.CombatBonuses
import org.junit.Assert.*
import org.junit.Test

class CryoDraftEffectTest {
    private val burst = "cryo_burst"
    private val volley = "cryo_volley"

    private fun cast(level: Int, vararg entries: String): BattleSimulation {
        // Single-entry core pools use the same named-entry handler as a draft pick.
        val bonus = CombatBonuses(
            atkFlat = 100, critRate = 0f,
            initialLearnedSkillsFromCores = listOf("cryo"),
            coreGrantedEntriesBySkill = mapOf("cryo" to entries.map {
                listOf(StarportSkillData.entryById.getValue(it).name)
            }),
        )
        return BattleSimulation(945L).apply {
            start(StarportCatalog.stageMap.getValue(7), bonus, mapOf("gun" to 1, "cryo" to level), coop = false)
            assertTrue(takenEntryIds.containsAll(entries.toList()))
            enemies.clear()
            enemies.add(dummy())
            cooldowns["gun"] = 999f
            cooldowns["cryo"] = 0f
            step(0f) // Trigger the first cast at exactly t = 0.
        }
    }

    private fun dummy() = LiveEnemy(
        9001, StarportCatalog.enemyMap.getValue("sw_grub"),
        0f, 1.5f, 0f, 100_000f, 100_000f, 0f, 0f, 0,
    )

    private fun BattleSimulation.cones() = bullets.filter { it.sourceSkill == "cryo" && !it.isSplitChild }

    @Test fun eachBurstLayerRepeatsTheWholeVolleyAtTwoHundredMillisecondIntervals() {
        // Include one excess core grant of each type to verify the shared stack caps.
        for (bursts in 0..4) for (volleys in 0..3) {
            val entries = List(bursts) { burst } + List(volleys) { volley }
            val sim = cast(14, *entries.toTypedArray())
            val repeats = bursts.coerceAtMost(3)
            val count = 1 + volleys.coerceAtMost(2)
            assertEquals(repeats, sim.cardStacks[burst] ?: 0)
            assertEquals(count - 1, sim.cardStacks[volley] ?: 0)
            val first = sim.cones().sortedBy { it.vx }
            assertEquals(count, first.size)
            assertEquals(1, first.distinctBy { it.vx to it.vz }.size)
            val ids = first.mapTo(mutableSetOf()) { it.id }
            sim.enemies.first().x = .65f // A moving target must not cause the repeats to re-aim.
            for (wave in 1..4) {
                val context = "$bursts burst, $volleys volley, delayed wave $wave"
                sim.bullets.clear()
                repeat(3) { sim.step(.05f) }
                sim.step(.049f)
                assertTrue("$context fired early", sim.cones().isEmpty())
                sim.step(.001f)
                val next = sim.cones().sortedBy { it.vx }
                assertEquals(context, if (wave <= repeats) count else 0, next.size)
                next.forEachIndexed { i, shot ->
                    assertTrue(context, ids.add(shot.id))
                    assertNotSame(context, first[i].hitIds, shot.hitIds)
                    assertEquals(context, first[i].vx, shot.vx, .00001f)
                    assertEquals(context, first[i].vz, shot.vz, .00001f)
                    assertEquals(context, first[i].damage, shot.damage, .001f)
                }
            }
            assertEquals((1 + repeats) * count, ids.size)
        }
    }

    @Test fun burstPenaltyAppliesToBothShotsOnlyBeforeLevelSix() {
        for (level in listOf(1, 5, 6, 14)) {
            val ordinary = cast(level).cones().single().damage
            val sim = cast(level, burst)
            repeat(4) { sim.step(.05f) }
            val shots = sim.cones()
            assertEquals(2, shots.size)
            val expected = ordinary * if (level < 6) .80f else 1f
            shots.forEach { assertEquals("level $level, cone ${it.id}", expected, it.damage, .001f) }
        }
    }

    @Test fun pauseFreezesTheDelayAndDoubleSpeedUsesBattleTime() {
        val sim = cast(14, burst)
        sim.step(.045f)
        sim.pauseBattle()
        repeat(10) { sim.step(.05f) }
        assertEquals(1, sim.cones().size)
        sim.resumeBattle()
        sim.speedMultiplier = 2
        sim.step(.045f)
        sim.step(.032f) // 45 + 90 + 64 = 199 ms of battle time.
        assertEquals(1, sim.cones().size)
        sim.step(.001f)
        assertEquals(2, sim.cones().size)
    }

    @Test fun restartDropsAllPendingVolleys() {
        val sim = cast(14, burst, burst, burst, volley, volley)
        assertEquals(3, sim.cones().size)
        sim.step(.045f)
        sim.start(StarportCatalog.stageMap.getValue(7), CombatBonuses(), mapOf("gun" to 1), coop = false)
        sim.enemies.clear()
        sim.enemies.add(dummy())
        sim.cooldowns["gun"] = 999f
        repeat(15) {
            sim.step(.045f)
            assertTrue(sim.cones().isEmpty())
        }
    }

    @Test fun aRealScatterFragmentNeedsItsOwnEntryForTenSecondFrostbite() {
        for (level in listOf(14, 31)) for (upgraded in listOf(false, true)) {
            val context = "cryo level $level, fragment frostbite $upgraded"
            val entries = mutableListOf("cryo_freeze", "cryo_frostbite_inf", "cryo_scatter")
            if (upgraded) entries.add("cryo_mini_frost")
            val sim = cast(level, *entries.toTypedArray())
            val main = sim.enemies.first { it.id == 9001 }
            sim.cones().single().apply { x = main.x; z = main.z }
            sim.step(.001f)
            assertEquals(context, sim.negativeDuration(main, 10f), main.frostbiteTimer, .01f)
            val shards = sim.bullets.filter { it.sourceSkill == "cryo" && it.fragment && it.isSplitChild }
            assertEquals(context, 3, shards.size)

            // Isolate a fragment emitted by the hit above, including its actual flags and level.
            // Remove the original projectile and the level-26 field to exclude other frost sources.
            val target = dummy().copy(id = 9002)
            sim.enemies.clear()
            sim.enemies.add(target)
            sim.pools.clear()
            sim.bullets.clear()
            sim.bullets.add(shards.first().apply { x = target.x; z = target.z })
            sim.step(.001f)
            assertTrue("$context must hit the second target", target.hp < target.maxHp)
            assertEquals(context, if (!upgraded) 0 else if (level == 31) 3 else 2, target.frostbiteStacks)
            val expected = if (upgraded) sim.negativeDuration(target, 10f) else 0f
            assertEquals(context, expected, target.frostbiteTimer, .01f)
        }
    }

    @Test fun levelTwentyTwoReturnsTheSameConeWithoutGrantingAnExtraShot() {
        val before = cast(21).cones().single()
        assertEquals(0, before.reboundLeft)
        val sim = cast(22)
        val shot = sim.cones().single()
        assertEquals(1, shot.reboundLeft)
        assertTrue(shot.vz > 0f)
        shot.z = BattleSimulation.SPAWN_Z - .05f
        sim.step(.01f)
        assertTrue(shot.vz > 0f)
        assertEquals(1, shot.reboundLeft)
        sim.step(.05f)
        assertSame(shot, sim.cones().single())
        assertTrue(shot.vz < 0f)
        assertEquals(0, shot.reboundLeft)
        repeat(4) { sim.step(.05f) }
        assertSame(shot, sim.cones().single())
    }
}
