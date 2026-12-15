package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.*
import com.starport.defense.mr.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class WallVehicleGemTest {
    private val save = StarportCatalog.freshStarterSaveState(1_796_700_000L)
    private fun equipped(vararg keys: String, rarity: Int = 7): CombatBonuses {
        val records = keys.map { key ->
            val detail = StarportCatalog.affixByKey.getValue(key)
            StarportCatalog.createGemFromTemplate(detail, minOf(rarity, detail.maxRarity), key)
        }
        val preset = records.groupBy { StarportCatalog.affixByKey.getValue(it.affixKey).slot }
        return StarportCatalog.computeBonuses(save.copy(gemPresets = listOf(preset), activePreset = 0))
    }

    private fun team(vararg keys: String): CombatBonuses {
        val b = equipped(*keys)
        // Isolate changes in live behaviour from the starter gear and research.
        return CombatBonuses(atkFlat = 400, wallMaxHp = 1000, critRate = 0f, equippedChipSet = "",
            equippedGems = b.equippedGems, iceFirstHitCdRefund = b.iceFirstHitCdRefund,
            deepFreezeChance = b.deepFreezeChance, perSkillGemDmgBonus = b.perSkillGemDmgBonus,
            perSkillGemRadiusBonus = b.perSkillGemRadiusBonus, perSkillGemKbBonus = b.perSkillGemKbBonus,
            perSkillGemDurBonus = b.perSkillGemDurBonus, perSkillGemCdBonus = b.perSkillGemCdBonus,
            droneWallBounceDmgPct = b.droneWallBounceDmgPct, crawlerExtraSlowSec = b.crawlerExtraSlowSec,
            killCdReduce = b.killCdReduce, defLoss20CrawlerCount = b.defLoss20CrawlerCount,
            defLossCrawlerPct = b.defLossCrawlerPct, defLossAirstrikePct = b.defLossAirstrikePct,
            levelUpHealWallPct = b.levelUpHealWallPct, killHealWallFlat = b.killHealWallFlat,
            eliteBossKillHealPct = b.eliteBossKillHealPct, lowWall25InvulnSec = b.lowWall25InvulnSec)
    }

    private fun monster(id: Int = 4000, spec: String = "sw_grub") =
        LiveEnemy(id, StarportCatalog.enemyMap.getValue(spec), 0f, 1f, 0f,
            100000f, 100000f, 0f, 0f, 0)

    private fun battle(b: CombatBonuses, skill: String = ""): BattleSimulation {
        val sim = BattleSimulation(62003L)
        sim.start(StarportCatalog.stages.first(), b, mapOf("gun" to 1, skill to 1), coop = false)
        sim.enemies.clear()
        sim.enemies.add(monster())
        sim.cooldowns["gun"] = 999f
        if (skill.isNotEmpty()) {
            sim.activeSkills.add(skill)
            sim.cooldowns[skill] = 0f
        }
        return sim
    }

    @Test fun allSixWallSlotsHaveIndividualFlatReductionsAndCounterRates() {
        val empty = equipped()
        val health = StarportCatalog.affixPool.filter { it.key.startsWith("wall_hp_dr_") }
        assertEquals(6, health.size)
        health.forEach {
            val b = equipped(it.key)
            assertTrue(b.wallMaxHp >= empty.wallMaxHp + 1400)
            assertEquals(14, b.flatWallDr - empty.flatWallDr)
            val sim = battle(team().copy(flatWallDr = b.flatWallDr - empty.flatWallDr))
            sim.resolveWallHit(null, 20f)
            assertEquals(994f, sim.hp, .001f)
        }
        val immunity = StarportCatalog.affixPool.filter { it.key.startsWith("wall_imm") }
        assertEquals(6, immunity.size)
        for (type in immunity) for (r in 2..7) {
            val b = equipped(type.key, rarity = r)
            val sim = battle(team().copy(equippedGems = b.equippedGems, wallBlocks70 = b.wallBlocks70,
                wallBlocks60 = b.wallBlocks60))
            assertEquals(r, sim.wallBlocksLeft)
            repeat(r) {
                val target = monster()
                assertEquals(WallHitOutcome.BLOCKED_IMMUNITY, sim.resolveWallHit(target, 100f))
                val expected = if (type.key == "wall_imm_b" && r == 7) .6f else r / 10f
                assertEquals(type.key, 400f * expected, target.maxHp - target.hp, .02f)
            }
            assertEquals(0, sim.wallBlocksLeft)
        }
    }

    @Test fun lossTriggersEveryCrossingAndOnlyBelowQuarterStartsInvulnerability() {
        val b = team("loss_hp_crawler_h", "loss_20_crawler_a", "loss_hp_barrage_a")
        val sim = battle(b)
        sim.enemies.single().enraged = true // keep the barrage target within range
        sim.resolveWallHit(null, 415f)
        assertEquals(10 + 7 * 2, sim.crawlers.size)
        assertEquals(30, sim.effects.count { it.kind == EffectKind.METEOR })
        sim.resolveWallHit(null, 25f)
        assertEquals(11 + 7 * 2, sim.crawlers.size)
        assertEquals(33, sim.effects.count { it.kind == EffectKind.METEOR })
        val gated = battle(team("low_wall_invuln"))
        gated.resolveWallHit(null, 750f)
        assertEquals(0f, gated.wallInvincibleTimer, .001f)
        gated.resolveWallHit(null, 1f)
        assertEquals(6f, gated.wallInvincibleTimer, .001f)
        assertEquals(WallHitOutcome.INVINCIBLE, gated.resolveWallHit(null, 600f))
        assertEquals(249f, gated.hp, .001f)
    }

    @Test fun killLevelAndBossHealsAllContribute() {
        val b = team("kill_heal_wall", "elite_kill_heal", "lvup_heal_wall")
        val sim = battle(b)
        sim.resolveWallHit(null, 500f)
        sim.enemies.single().hp = 0f
        sim.step(.02f)
        assertEquals(505f, sim.hp, .01f)
        sim.enemies.add(monster(4001, "si_boss_titan").apply { hp = 0f })
        sim.step(.02f)
        assertEquals(690f, sim.hp, .01f)
    }

    @Test fun napalmUsesPercentageLifetimeAndStrongerSlowOnlyOnItsOwnPools() {
        val b = team("napalm_dur_h", "napalm_dur_a", "napalm_dur_b", "napalm_dmg_ag", "napalm_dmg_g", "napalm_dmg_p")
        val sim = battle(b, "napalm")
        val e = sim.enemies.single()
        sim.step(.02f)
        val pool = sim.pools.single()
        assertEquals(5.4f * 2.5f, pool.maxLife, .001f)
        assertEquals(400f * 1.15f * .44f * 1.84f, pool.dps, .01f)
        assertTrue(e.slowTimer > 0f && e.oilSlowRemaining > 0f)
        val other = battle(b)
        other.pools.add(pool.copy(nativeNapalm = false))
        other.step(.02f)
        assertEquals(0f, other.enemies.first().slowTimer, .001f)
    }

    @Test fun frostFieldCountsDistinctFirstPulseHitsAndRespectsDamageAndRadius() {
        val b = team("ice_first_cd", "zero_field_dmg_a", "zero_field_dmg_b", "deep_freeze")
        val single = battle(b, "zero_field")
        single.step(.02f)
        val base = StarportCatalog.skillMap.getValue("zero_field").baseCooldown
        assertEquals(base * .20f, single.cooldowns.getValue("zero_field"), .001f)
        val p = single.pools.single()
        assertEquals(400f * 1.15f * .34f * 1.88f, p.dps, .001f)
        assertEquals(.42f * BattleSimulation.SKILL_AREA_SCALE * 1.56f, p.radius, .001f)
        single.cooldowns["zero_field"] = 0f
        single.step(.02f)
        assertEquals(base, single.cooldowns.getValue("zero_field"), .001f)
        val pair = battle(b, "zero_field")
        pair.enemies.add(monster(4001))
        pair.step(.02f)
        assertEquals(base, pair.cooldowns.getValue("zero_field"), .001f)
        assertEquals(.30f, b.deepFreezeChance, .001f)
        val immune = monster(spec = "si_boss_titan")
        repeat(80) { single.applyDamage(immune, 10f, ElementType.ICE, "zero_field") }
        assertTrue(immune.isDeepFrozen)
    }

    @Test fun vehicleKillsReduceOnlyTheirOwnCooldownAndCrawlerStacksCap() {
        val b = team("drone_kill_cd_p", "crawler_kill_cd_h")
        assertTrue(b.perSkillGemCdBonus.isEmpty())
        val sim = battle(b)
        sim.activeSkills.addAll(listOf("crawler", "swarm_drone"))
        sim.cooldowns["crawler"] = 6.8f
        sim.cooldowns["swarm_drone"] = 5.8f
        sim.enemies.add(monster(4010).apply { hp = 0f; lastHitSkill = "swarm_drone" })
        sim.enemies.add(monster(4011).apply { hp = 0f; lastHitSkill = "gun" })
        sim.enemies.add(monster(4012).apply { hp = 0f; lastHitSkill = "crawler" })
        sim.step(.02f)
        assertEquals(5.8f - .02f - .1f, sim.cooldowns.getValue("swarm_drone"), .001f)
        assertEquals((6.8f - .02f) * .98f, sim.cooldowns.getValue("crawler"), .001f)
        val many = battle(b, "crawler")
        many.cooldowns["crawler"] = 6.8f
        repeat(20) { many.enemies.add(monster(4100 + it).apply { hp = 0f; lastHitSkill = "crawler" }) }
        many.step(.02f)
        assertEquals((6.8f - .02f) * .75f, many.cooldowns.getValue("crawler"), .001f)
    }

    @Test fun crawlerDamageKnockbackAndSlowStack() {
        val b = team("crawler_dmg_ag", "crawler_dmg_p", "crawler_dmg_g", "crawler_slow_a")
        val sim = battle(b, "crawler")
        val e = sim.enemies.single()
        sim.step(.02f)
        val c = sim.crawlers.single()
        assertEquals(400f * 1.15f * .625f * 2.26f, c.damagePerSec, .001f)
        // Knockback is probabilistic. Verify the magnitude of a successful proc.
        val before = e.z
        for (frame in 1..20) {
            c.z = e.z
            sim.step(.05f)
            if (e.z > before) break
        }
        assertEquals(before + .55f * 1.84f * .05f * BattleSimulation.KNOCKBACK_DISTANCE_SCALE, e.z, .001f)
        assertTrue(e.slowTimer > 2.9f)
    }

    @Test fun droneSpeedFlightHitCountAndWallStacksAreIndependent() {
        val b = team("drone_speed_g", "drone_speed_p", "drone_wall_ag", "drone_boom_ag")
        assertTrue(b.perSkillGemDmgBonus.isEmpty())
        val sim = battle(b, "swarm_drone")
        val target = sim.enemies.single()
        sim.step(.02f)
        val d = sim.drones.first()
        assertEquals(2f * 2.8f * .02f, d.angle, .0001f)
        assertTrue(sim.drones.all { it.flight === d.flight })
        assertEquals(0f, d.bounceBonus, .0001f)
        sim.drones.retainAll { it === d }
        val nearby = monster(4010).apply { x = .10f; z = target.z + .10f }
        sim.enemies.add(nearby)
        d.flight.hits = 19
        d.fireCd = 0f
        sim.step(.02f)
        assertEquals(20, d.flight.hits)
        assertEquals(nearby.maxHp, nearby.hp, .01f)
        d.fireCd = 0f
        sim.step(.02f)
        assertEquals(0, d.flight.hits)
        assertTrue(nearby.hp < nearby.maxHp)
        sim.enemies.clear()
        target.x = .85f
        sim.enemies.add(target)
        repeat(7) { i ->
            d.x = .8799f
            d.angle = 0f
            sim.step(.02f)
            assertTrue(d.x <= .88f)
            assertEquals(minOf((i + 1) * .08f, .40f), d.bounceBonus, .001f)
        }
    }
}
