package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.BattleSimulation.LivePool
import com.starport.defense.mr.domain.engine.BattleSimulation.PoolKind
import com.starport.defense.mr.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class WindGemTest {
    private fun stats(vararg keys: String, rarity: Int = 7): CombatBonuses {
        val items = keys.map { k ->
            StarportCatalog.createGemFromTemplate(StarportCatalog.affixByKey.getValue(k), rarity, k)
        }
        return StarportCatalog.computeBonuses(PlayerSaveState(gemPresets = listOf(items.groupBy { it.slot })))
            .copy(atkFlat = 400, critRate = 0f)
    }

    private fun enemy(id: Int = 10) = LiveEnemy(id, StarportCatalog.enemyMap.getValue("sw_grub"),
        0f, 1f, 0f, 100_000f, 100_000f, 0f, 0f, 0)
    private fun battle(b: CombatBonuses, level: Int = 1): BattleSimulation {
        val sim = BattleSimulation(seed = 1730L)
        sim.start(StarportCatalog.stages.first(), b, mapOf("gun" to 1, "singularity" to level), coop = false)
        sim.enemies.clear()
        sim.cooldowns["gun"] = 999f
        return sim
    }
    private fun eye(kind: PoolKind = PoolKind.VORTEX) =
        LivePool(170, 0f, 1f, .55f, kind, 6f, 6f, 10f, nativeZeroField = kind == PoolKind.ICE)

    @Test fun windDamagePullAndSpeedUseSeparateChannelsAtAllRarities() {
        for (rarity in 5..7) {
            fun cast(options: CombatBonuses): LivePool {
                val sim = battle(options.copy(initialLearnedSkillsFromCores = listOf("singularity")), 6)
                sim.enemies.add(enemy())
                sim.cooldowns["singularity"] = 0f
                sim.step(.02f)
                return sim.pools.single()
            }
            val base = cast(stats())
            val boost = stats("wind_pull_g", "skill_speed_b", rarity = rarity)
            val enhanced = cast(boost)
            assertEquals(base.maxLife, enhanced.maxLife, .00001f)
            assertEquals(1f + (rarity - 4) * .10f, enhanced.dps / base.dps, .0001f)
            assertEquals(1f + (rarity - 4) * .20f, enhanced.pullScale / base.pullScale, .0001f)
            assertEquals(base.vx * (1 + boost.skillSpeedBonus), enhanced.vx, .0001f)
            assertEquals(base.vz * (1 + boost.skillSpeedBonus), enhanced.vz, .0001f)
            val card = cast(boost.copy(coreGrantedEntriesBySkill = mapOf("singularity" to listOf(listOf("wind_pull")))))
            assertEquals(enhanced.pullScale * 1.5f, card.pullScale, .0001f)
        }
    }

    @Test fun windBonusRequiresExistingNegativeStatusAndMatchesOnlyWindEye() {
        val sim = battle(stats("wind_status_h", "wind_status_a", "wind_status_b"))
        val e = enemy()
        fun hit(id: String) = sim.applyDamage(e, 100f, ElementType.WIND, id, allowProc = false)
        val plain = hit("singularity")
        assertEquals(100f, plain, .001f)
        e.stunTimer = 1f
        assertEquals(plain * 3.52f, hit("singularity"), .001f)
        assertEquals(plain, hit("vibro_blade"), .001f)
    }

    @Test fun tenthContactCreatesOneTwoTargetCycloneAndEachSuccessfulBladeRollCreatesTwoChildren() {
        val sim = battle(stats("wind_mini_h", "wind_spawn_blade_g").copy(windSpawnBladeChance = 1f))
        repeat(10) { sim.enemies.add(enemy(it + 20).apply { x = .01f * it }) }
        sim.pools.add(eye())
        sim.step(.01f)
        val mini = sim.bullets.single { it.sourceSkill == "singularity" }
        assertEquals(2, mini.pierceLeft)
        assertEquals(.60f * sim.effectiveSkillAtk(ElementType.WIND), mini.damage, .001f)
        assertEquals(20, sim.bullets.count { it.sourceSkill == "vibro_blade" && it.isSplitChild })
        sim.step(.01f)
        assertEquals(0, mini.pierceLeft)
        // Origin is excluded and the two actual contacts consume both pierces on this frame.
        assertEquals(3, mini.hitIds.size)
        assertTrue(sim.bullets.none { it.sourceSkill == "singularity" })
    }

    @Test fun windBurnPersistsOutsideEyeUsesMaximumLifeAndCanBePurged() {
        val sim = battle(stats("wind_pct"))
        val e = enemy().apply { hp = 40_000f; burnTimer = .15f }
        val unlit = enemy(11)
        sim.enemies.addAll(listOf(e, unlit))
        sim.pools.add(eye())
        sim.step(.02f)
        assertTrue(e.windBurnTimer > 2.9f)
        assertEquals(0f, unlit.windBurnTimer, 0f)
        sim.pools.clear()
        val before = e.hp
        sim.tickNegativeDamage(e, 3.1f)
        assertEquals(4000f, before - e.hp, .1f)
        e.windBurnTimer = 2f
        e.purgeOneDebuff()
        assertEquals(0f, e.windBurnTimer, 0f)
    }

    @Test fun fieldHitsGrantFrostbiteOnTheSkillClockInsteadOfOncePerFrame() {
        for (hz in listOf(30, 60, 90)) {
            val sim = battle(stats("ice_frostbite_gem", "cc_ext_h"))
            val e = enemy()
            sim.enemies.add(e)
            sim.pools.add(eye(PoolKind.ICE))
            repeat(hz / 3) { sim.step(1f / hz) }
            assertTrue(e.frostbiteStacks in 6..10)
            assertTrue(e.frostbiteTimer > 14f)
        }
    }
}
