package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveOrb
import com.starport.defense.mr.domain.engine.BattleSimulation.EffectKind
import com.starport.defense.mr.domain.model.CombatBonuses
import org.junit.Assert.*
import org.junit.Test

class EnergyGemTest {
    private val catalog = StarportCatalog
    private val save = catalog.defaultSaveState(0)
    private val spec = catalog.enemyMap.getValue("sw_grub").copy(negativeDurReduce = 0f, weakElements = emptySet())
    private fun gear(vararg keys: String, rarity: Int = 7): CombatBonuses {
        val items = keys.map { k -> catalog.createGemFromTemplate(catalog.affixByKey.getValue(k), rarity, k) }
        return catalog.computeBonuses(save.copy(gemPresets = listOf(items.groupBy { it.slot }))).copy(
            critRate = 0f, atkFlat = 100, atkPct = 0f, ccDurationBonus = 0f,
        )
    }
    private fun target(id: Int, x: Float = 0f, z: Float = 1f) =
        LiveEnemy(id, spec, x, z, 0f, 100_000f, 100_000f, 0f, 0f, 0)

    private fun sim(skill: String, stats: CombatBonuses, seed: Long = 85L) = BattleSimulation(seed).apply {
        start(catalog.stages.first(), stats, mapOf("gun" to 1, skill to 1), coop = false)
        enemies.clear()
        enemies.add(target(501))
        cooldowns["gun"] = 999f
        activeSkills.clear()
        activeSkills.add(skill)
        cooldowns[skill] = 0f
    }
    private val arc = "arc"
    private val beam = "antimatter"
    private val orb = "quantum_orb"
    private val laser = "orbital_laser"

    @Test fun allSixArcCoefficientSlotsAndEveryRarityGiveTheFullValue() {
        for (r in 1..7) {
            val set = arrayOf("arc_coeff_h","arc_coeff_a","arc_coeff_ag","arc_coeff_g","arc_coeff_p","arc_coeff_b")
            assertEquals(.05f * r * set.size, gear(*set, rarity = r).perSkillGemDmgBonus.getValue(arc), .0001f)
        }
        val triggerOnly = gear("arc_extra_a","orb_split_b","laser_refract_a","beam_hits_p","beam_sweep_ag")
        assertTrue(triggerOnly.perSkillGemDmgBonus.isEmpty())
    }

    @Test fun arcSplashHasItsOwnDamageRadiusAndParalysisExtension() {
        fun run(vararg keys: String) = sim(arc, gear(*keys)).apply {
            enemies.add(target(502, .2f))
            // Between the configured base radius (0.244) and the +100% gem radius (0.488).
            enemies.add(target(503, .40f))
            step(.02f)
        }
        val base = run()
        val splash = run("arc_splash_a","elec_burn_pct")
        assertEquals(base.enemies[0].hp, splash.enemies[0].hp, .01f)
        assertEquals(100_000f, base.enemies[2].hp, .01f)
        assertTrue(splash.enemies[2].hp < 100_000f)
        assertEquals((100_000f - base.enemies[1].hp) * 1.21f, 100_000f - splash.enemies[1].hp, .02f)
        assertTrue(splash.enemies.all { it.elecBurnTimer > 4.9f && it.elecBurnSnapshotHp == it.maxHp })
        val para = run("arc_para_g")
        for (i in 0..1) assertEquals(base.enemies[i].paralyzeTimer + 1f, para.enemies[i].paralyzeTimer, .001f)
    }

    @Test fun arcExtraStrikeIsNonRecursiveAndItsOrbHasOnlyTheRolledJumps() {
        val rolls = gear("arc_extra_a", "arc_extra_b")
        var extras = 0
        repeat(48) {
            val battle = sim(arc, rolls, it.toLong())
            battle.step(.02f)
            val strikes = battle.effects.count { fx -> fx.kind == EffectKind.LIGHTNING }
            assertTrue(strikes in 1..2)
            if (strikes == 2) extras++
        }
        assertTrue(extras in 1..47)
        val battle = sim(arc, gear("arc_spawn_orb_g", "orb_jump_a"))
        battle.enemies.add(target(502, .5f))
        battle.step(.02f)
        val o = battle.orbs.single()
        assertTrue(o.isSecondary && o.fromArc)
        assertEquals(8, o.jumpsLeft + o.jumpsDone)
    }

    @Test fun arcKillOnlyReducesRunningCooldowns() {
        val battle = sim(arc, gear("arc_kill_all_cd"))
        battle.enemies.first().hp = 1f
        battle.activeSkills.add(laser)
        battle.cooldowns[laser] = 4f
        battle.step(.02f)
        assertEquals(3.98f * .88f, battle.cooldowns.getValue(laser), .0001f)
    }

    @Test fun genericGemsChangeRealWallClocksWithoutScalingThresholdsOrOngoingEffects() {
        val walls = linkedMapOf("wall_12" to 1, "wall_10" to 1, "wall_23" to 1, "wall_festival" to 1)
        val stats = gear("cd", "cd_a", "cd_b", "laser_cd_h").copy(activeWallStars = walls)
        assertEquals(.21f, stats.wallGemCdReduction, .00001f)
        assertEquals(0f, gear("laser_cd_h", "beam_cd_g").wallGemCdReduction, 0f)
        val b = sim(arc, stats)
        val enemy = b.enemies.single()
        val before = b.snapshot().wallCooldowns
        assertEquals(listOf("wall_12", "wall_23", "wall_festival"), before.map { it.wallId })
        assertEquals(0f, before[0].remainingSec, 0f)
        assertEquals(189.6f, before[0].totalSec, .001f)
        assertEquals(71.1f, before[1].remainingSec, .001f)
        enemy.z = enemy.wallStopZ
        b.classicWalls.step(.1f)
        b.prismWalls.step(.1f)
        assertEquals(1, b.classicWalls.cauldronCasts)
        assertEquals(189.5f, b.wallCooldownHud().first().remainingSec, .001f)
        assertEquals(189.6f, b.wallCooldownHud().last().remainingSec, .001f)
        b.classicWalls.step(2.8f)
        assertEquals(0, b.classicWalls.cauldronThrows)
        b.classicWalls.step(.1f)
        assertEquals(1, b.classicWalls.cauldronThrows)
        b.classicWalls.step(186.6f)
        assertEquals(0f, b.snapshot().wallCooldowns.first().remainingSec, .001f)
        enemy.z = enemy.wallStopZ
        b.classicWalls.step(.1f)
        assertEquals(2, b.classicWalls.cauldronCasts)
    }

    @Test fun arcKillRefundsRemainingWallTimersOnlyAndPreservesNextFullPeriod() {
        val stats = gear("arc_kill_all_cd").copy(activeWallStars = linkedMapOf(
            "wall_07" to 1, "wall_23" to 1, "wall_02" to 1, "wall_festival" to 1))
        val b = sim(arc, stats)
        b.enemies.first().hp = 1f
        b.step(.02f)
        val timers = b.snapshot().wallCooldowns
        assertEquals(59.98f * .88f, timers[0].remainingSec, .0001f)
        assertEquals(89.98f * .88f, timers[1].remainingSec, .0001f)
        assertEquals(0f, timers[2].remainingSec, 0f)
        assertEquals(240f * .88f, timers[3].remainingSec, .0001f)
        b.advancedWalls.step(timers[1].remainingSec + .1f)
        assertEquals(89.9f, b.wallCooldownHud()[1].remainingSec, .001f)
        val stacks = b.wallBlockStacks
        b.advancedWalls.step(12f)
        assertEquals(stacks, b.wallBlockStacks)
    }

    @Test fun laserFrostbiteCutsMaximumAtRateWithoutLeakingToAntimatter() {
        val stats = gear("laser_pct","laser_dur_p","laser_cd_h")
        val battle = sim(laser, stats)
        val victim = battle.enemies.first()
        battle.applyFrostbite(victim, 8)
        repeat(10) { battle.step(.05f) }
        assertEquals(99_750f, victim.maxHp, .1f)
        val activeBeam = battle.effects.single { it.kind == EffectKind.SKY_LASER }
        assertEquals(.86f * 1.30f, activeBeam.maxLife, .0001f)
        val other = sim(beam, stats)
        other.applyFrostbite(other.enemies.first(), 8)
        other.step(.05f)
        assertEquals(100_000f, other.enemies.first().maxHp, .1f)
        val plain = sim(laser, gear()).apply { step(.05f) }
        assertEquals((plain.cooldowns.getValue(laser)) * .8f, battle.cooldowns.getValue(laser) + .45f, .001f)
    }

    @Test fun largeHpLaserPreservesFrameFractionsAcrossHealingAndStopsOnRevival() {
        fun expose(fps: Int): LiveEnemy {
            val battle = sim(laser, gear("laser_pct"))
            val e = battle.enemies.first()
            e.maxHp = 10_000_000f
            e.hp = 8_000_000f
            battle.applyFrostbite(e)
            repeat(fps / 4) { battle.step(1f / fps) }
            e.hp = 9_000_000f
            repeat(fps / 4) { battle.step(1f / fps) }
            assertEquals(8_987_500f, e.hp, 1f)
            e.revivingSec = 4f
            battle.step(.02f)
            return e
        }
        for (fps in listOf(20, 72, 120)) assertEquals(9_975_000f, expose(fps).maxHp, 1f)
    }

    @Test fun laserRefractsOnlyNearbyAndLimitsTargetsByRarity() {
        for (r in 4..7) {
            val battle = sim(laser, gear("laser_refract_a", rarity = r))
            repeat(5) { battle.enemies.add(target(502 + it, .10f + .03f * it)) }
            battle.enemies.add(target(507, .5f))
            battle.step(.02f)
            val mainDamage = 100_000f - battle.enemies.first().hp
            val secondary = battle.enemies.drop(1).filter { it.hp < it.maxHp }
            assertEquals(r - 3, secondary.size)
            for (e in secondary) assertEquals(mainDamage * .1f, e.maxHp - e.hp, .015f)
        }
    }

    @Test fun beamDamageSegmentsAndExplosionAreActualHits() {
        val battle = sim(beam, gear("beam_hits_stun_ag", "beam_hits_g", "beam_hits_p", "beam_fire_boom_b"))
        val initial = battle.enemies.first()
        initial.burnTimer = 1f
        var count = 0
        battle.skillContactSink = BattleSimulation.SkillContactSink { e, source, _ ->
            if (source == beam && e === initial) count++
        }
        battle.step(.02f)
        assertEquals(1 + 3 + 5 + 5 + 1, count)
        assertTrue(initial.stunTimer > 2.9f)
        assertEquals(1, battle.effects.count { it.kind == EffectKind.BOOM })
    }

    @Test fun sweepOnlyHitsOffAxisOnSixthCast() {
        val battle = sim(beam, gear("beam_sweep_ag", "beam_cd_g"))
        val side = target(502, .6f)
        battle.enemies.add(side)
        // Pin the axis to isolate the sixth-cast sweep from ordinary pack re-targeting.
        battle.setPriorityAim(0f, 1f)
        repeat(5) { battle.cooldowns[beam] = 0f; battle.step(.02f) }
        assertEquals(side.maxHp, side.hp, .01f)
        battle.cooldowns[beam] = 0f
        battle.step(.02f)
        assertTrue(side.hp < side.maxHp)
        val plain = sim(beam, gear()).apply { step(.02f) }
        assertEquals(plain.cooldowns.getValue(beam) * .8f, battle.cooldowns.getValue(beam), .001f)
    }

    @Test fun additionalOrbTargetsAndJumpsExcludeOtherKindsOfPiercing() {
        val stats = gear("orb_jump_ag", "orb_jump_a", "orb_jump_g", "orb_extra_init_h", "pierce", "all_pierce_g")
        val battle = sim(orb, stats)
        battle.enemies.add(target(502, .3f))
        battle.step(.02f)
        assertEquals(setOf(501,502), battle.orbs.map { it.targetId }.toSet())
        assertTrue(battle.orbs.all { it.jumpsLeft == 21 })
    }

    @Test fun orbSplitChildrenDoNotSplitAndPathDamageIsOncePerLeg() {
        val battle = sim(orb, gear("orb_split_p","orb_split_b","orb_split_h"))
        battle.cooldowns[orb] = 99f
        repeat(20) { battle.orbs.add(LiveOrb(it, 0f, 1f, 501, 1, 1f, 2f)) }
        battle.step(.02f)
        assertTrue(battle.orbs.isNotEmpty())
        assertTrue(battle.orbs.all { it.isSecondary && it.jumpsDone == 0 })
        battle.step(.02f)
        assertTrue(battle.orbs.isEmpty())
        val path = sim(orb, gear("orb_path_dmg_ag"))
        path.cooldowns[orb] = 99f
        path.orbs.add(LiveOrb(1, 0f, .5f, 501, 1, 1f, 2f))
        val crossing = target(502, z = .7f)
        path.enemies.add(crossing)
        var count = 0
        path.skillContactSink = BattleSimulation.SkillContactSink { e, source, _ ->
            if (source == orb && e === crossing) count++
        }
        repeat(16) { path.step(.02f) }
        assertEquals(1, count)
    }

    @Test fun orbKillSpawnsElectricFieldWithoutWindPullOrElectricBurnLeak() {
        val battle = sim(orb, gear("orb_kill_field_h", "elec_burn_pct"))
        battle.cooldowns[orb] = 99f
        battle.orbs.add(LiveOrb(1, 0f, 1f, 501, 1, 100f, 2f))
        battle.enemies.first().hp = 1f
        val nearby = target(502, .1f)
        battle.enemies.add(nearby)
        repeat(8) { battle.step(.05f) }
        assertTrue(nearby.hp < nearby.maxHp)
        assertEquals(0f, nearby.elecBurnTimer, .0001f)
        assertEquals(.1f, nearby.x, .0001f)
        assertTrue(battle.pools.isEmpty())
    }

    @Test fun extraLaserRollDoesNotRecurseAndBaseLaserDamageTracksExtraDuration() {
        val rolls = gear("laser_extra_b")
        var extra = 0
        repeat(32) { seed ->
            val battle = sim(laser, rolls, seed.toLong())
            val other = target(502, .7f)
            battle.enemies.add(other)
            battle.step(.02f)
            val beams = battle.effects.count { it.kind == EffectKind.SKY_LASER }
            assertTrue(beams in 1..2)
            if (beams == 2) {
                extra++
                assertTrue(other.hp < other.maxHp)
            } else assertEquals(other.maxHp, other.hp, .001f)
        }
        assertTrue(extra in 1..31)
        val plain = sim(laser, gear())
        val longer = sim(laser, gear("laser_dur_p"))
        repeat(24) { plain.step(.05f); longer.step(.05f) }
        assertEquals(plain.dpsMap.getValue(laser) * 1.3f, longer.dpsMap.getValue(laser), .01f)
    }

    @Test fun beamAndLaserIceReflectionRequireIceAndDoNotChain() {
        val rolls = gear("beam_ice_ref_ag", "laser_ice_ref_ag", "beam_stun_a")
        var stuns = 0
        var beamReflections = 0
        for (id in listOf(beam,laser)) {
            repeat(48) { seed ->
                val battle = sim(id, rolls, seed.toLong())
                val primary = battle.enemies.first()
                val other = target(502, .5f)
                other.freezeTimer = 1f
                battle.enemies.add(other)
                val frozen = seed > 1
                if (frozen) primary.freezeTimer = 1f
                battle.step(.02f)
                if (!frozen) assertEquals(other.maxHp, other.hp, .001f)
                else if (id == laser) assertTrue(other.hp < other.maxHp)
                else if (other.hp < other.maxHp) beamReflections++
                if (id == beam && primary.stunTimer > 0f) stuns++
            }
        }
        assertTrue(stuns in 1..47)
        assertTrue(beamReflections in 1..45)
    }

    @Test fun orbIgnitionAndSpeedFollowGemsWithoutBuffingOrdinaryDamage() {
        val itemStats = gear("orb_ignite_a","skill_speed_b","cc_ext_a").copy(ccDurationBonus = .5f)
        val plain = sim(orb, gear())
        val faster = sim(orb, itemStats)
        plain.step(.02f)
        faster.step(.02f)
        val base = plain.orbs.first()
        val quick = faster.orbs.first()
        assertEquals(base.damage, quick.damage, .001f)
        assertTrue(quick.z > base.z)
        quick.z = faster.enemies.first().z
        faster.step(.02f)
        assertEquals(4.48f, faster.enemies.first().burnTimer, .001f)
    }
}
