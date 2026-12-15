package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.model.CombatBonuses
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class FireEntriesTest {
    private fun target(id: Int, hp: Float = 100_000f, immune: Boolean = false) = LiveEnemy(
        id, StarportCatalog.enemyMap.getValue("sw_grub").copy(
            speedFactor = 0f, weakElements = emptySet(), negativeDurReduce = 0f, immuneFire = immune),
        0f, .85f, 0f, hp, hp, 0f, 0f, 0, stunTimer = 20f,
    )

    private fun cast(skill: String, vararg cards: String, unit: LiveEnemy = target(901)) =
        BattleSimulation(716L).apply {
            val stats = CombatBonuses(
                atkFlat = 100, critRate = 0f, mercLeftId = "", mercRightId = "",
                commanderSkinId = "", coreSkinId = "", startCoreSkill = "",
                initialLearnedSkillsFromCores = listOf(skill),
                coreGrantedEntriesBySkill = mapOf(skill to cards.map { listOf(it) }),
            )
            start(StarportCatalog.stages.first(), stats, mapOf(skill to 1), coop = false)
            assertTrue(takenEntryIds.containsAll(cards.toList()))
            enemies.clear()
            enemies.add(unit)
            cooldowns["gun"] = 999f
            cooldowns[skill] = 0f
            step(.01f)
            cooldowns[skill] = 999f
            if (skill == "thermo") {
                bullets.single { it.sourceSkill == skill }.apply { x = unit.x; z = unit.z }
                step(0f)
            }
        }

    @Test fun thermalBurnIsSixSecondsAndUsesItsOwnThreePercentClockWithoutAGem() {
        val sim = cast("thermo", "thermo_burn", "thermo_hp_burn")
        val unit = sim.enemies.first()
        assertEquals(6f, unit.thermoIgnition, .001f)
        assertEquals(0f, unit.thermoBurnTimer, 0f)
        unit.burnDps = 0f // isolate the percentage from the regular ignition
        val before = unit.hp
        sim.tickNegativeDamage(unit, .5f)
        assertEquals(before, unit.hp, 0f)
        sim.tickNegativeDamage(unit, .5f)
        assertEquals(3000f, before - unit.hp, .01f)
        unit.purgeOneDebuff()
        sim.tickNegativeDamage(unit, 1f)
        assertEquals(3000f, before - unit.hp, .01f)

        val large = target(902, 100_000_000f)
        val capped = cast("thermo", "thermo_burn", "thermo_hp_burn", unit = large)
        large.burnDps = 0f
        val high = large.hp
        capped.tickNegativeDamage(large, 1f)
        assertEquals(1_000_000f, high - large.hp, 8f)
    }

    @Test fun enhancedBlastDoesNotBuffTheBurnOrSpawnRecursiveSparks() {
        val normal = cast("thermo").enemies.first()
        val boosted = cast("thermo", "thermo_dmg", "thermo_spark")
        val unit = boosted.enemies.first()
        // The impact stays at 100% and only the extra blast grows from 10% to 18%.
        assertEquals((normal.maxHp - normal.hp) * (1.18f / 1.10f), unit.maxHp - unit.hp, .02f)
        assertEquals(normal.burnDps, unit.burnDps, .001f)
        assertEquals(3, boosted.bullets.count { it.fragment && it.sourceSkill == "thermo" })
    }

    @Test fun oilAreaAndIgnitionAreIndependentAndSulfurDoublesBoth() {
        fun oil(vararg cards: String) = cast("napalm", *cards).pools.first { it.nativeNapalm }
        val base = oil()
        val hot = oil("napalm_pool_dmg")
        assertEquals(base.dps * 1.6f, hot.dps, .001f)
        assertEquals(base.ignitionDps, hot.ignitionDps, .001f)
        val burning = oil("napalm_burn_dmg")
        assertEquals(base.dps, burning.dps, .001f)
        assertEquals(base.ignitionDps * 1.6f, burning.ignitionDps, .001f)
        val sulfur = oil("napalm_pool_dmg", "napalm_burn_dmg", "napalm_sulfur")
        assertEquals(hot.dps * 2f, sulfur.dps, .001f)
        assertEquals(burning.ignitionDps * 2f, sulfur.ignitionDps, .001f)
        val twice = cast("napalm", "napalm_double")
        assertEquals(2, twice.pools.count { it.nativeNapalm })
        val unit = twice.enemies.first()
        assertEquals(base.dps * .75f, twice.pools.first().dps, .001f)
        assertEquals(base.ignitionDps, unit.oilIgnitionDps, .001f)
        val before = unit.hp
        twice.tickNegativeDamage(unit, 1f)
        assertTrue(unit.hp < before)
        assertEquals("napalm", unit.lastHitSkill)
    }

    @Test fun burningVictimsExplodeEvenWhenTheFinalHitWasFromAnotherSource() {
        fun kill(sim: BattleSimulation): LiveEnemy {
            val victim = sim.enemies.first()
            val nearby = target(920).apply { x = victim.x + .12f; z = victim.z }
            sim.enemies.add(nearby)
            sim.pools.clear()
            victim.lastHitSkill = "gun"
            victim.hp = 0f
            sim.step(.01f)
            return nearby
        }
        val thermal = kill(cast("thermo", "thermo_burn", "thermo_death_boom"))
        assertEquals("thermo", thermal.lastHitSkill)
        val wrong = kill(cast("thermo", "thermo_death_boom").apply {
            enemies.first().purgeOneDebuff()
            enemies.first().burnTimer = 3f
        })
        assertEquals(wrong.maxHp, wrong.hp, 0f)
        val oil = cast("napalm", "napalm_death_boom")
        val burned = kill(oil)
        assertEquals("napalm", burned.lastHitSkill)
        assertEquals(20f, burned.maxHp - burned.hp, .01f)
        val rays = oil.bullets.filter { it.sourceSkill == "napalm" && it.fragment }
        assertEquals(4, rays.size)
        assertEquals(2, rays.count { abs(it.vx) < .001f })
        assertEquals(2, rays.count { abs(it.vz) < .001f })
    }

    @Test fun nukeHasSeparateFireImpactAndOnlyItsFieldGetsDamageAndDurationBonuses() {
        fun nuke(vararg cards: String, immune: Boolean = false) =
            cast("star_barrage", "barrage_nuke", *cards, unit = target(901, immune = immune))
        val plain = nuke()
        val hot = nuke("barrage_nuke_dmg", "barrage_nuke_dur")
        val fireproof = nuke(immune = true)
        val basePool = plain.pools.single { it.barrageBurn }
        val hotPool = hot.pools.single { it.barrageBurn }
        assertEquals(4.5f, basePool.maxLife, .001f)
        assertEquals(9.5f, hotPool.maxLife, .001f)
        assertEquals(basePool.dps * 1.8f, hotPool.dps, .001f)
        val protected = fireproof.enemies.first()
        assertTrue(protected.hp < protected.maxHp)
        assertTrue(plain.enemies.first().hp < protected.hp)
        assertEquals(plain.enemies.first().hp, hot.enemies.first().hp, 1f)
        repeat(10) { hot.step(.05f) }
        assertEquals(0f, hot.enemies.first().grievousTimer, 0f)
        assertEquals(0f, hot.enemies.first().oilIgnition, 0f)
        assertFalse(hot.dpsMap.containsKey("napalm"))
    }

    @Test fun barrageRainRetargetsAndStopsAfterSixHalfSecondPulses() {
        val sim = cast("star_barrage", "barrage_rain")
        val next = target(902)
        sim.enemies.clear()
        sim.enemies.add(next)
        var hits = 0
        sim.skillContactSink = BattleSimulation.SkillContactSink { enemy, source, _ ->
            if (enemy === next && source == "star_barrage") hits++
        }
        repeat(6) { index ->
            repeat(9) { sim.step(.05f) }
            assertEquals(index, hits)
            sim.step(.05f)
            assertEquals(index + 1, hits)
        }
        repeat(12) { sim.step(.05f) }
        assertEquals(6, hits)
    }
}
