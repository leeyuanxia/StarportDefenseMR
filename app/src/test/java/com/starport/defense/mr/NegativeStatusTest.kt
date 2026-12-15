package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.model.BattleModeConfig
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ControlType
import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.domain.model.EnemySpec
import com.starport.defense.mr.domain.model.EnemyTier
import com.starport.defense.mr.domain.model.SortieMode
import com.starport.defense.mr.domain.model.StageMutator
import org.junit.Assert.*
import org.junit.Test

class NegativeStatusTest {
    private val normal = StarportCatalog.enemyMap.getValue("sw_grub").copy(weakElements = emptySet())
    private val bonuses = CombatBonuses(atkFlat = 100, critRate = 0f)

    private fun sim(
        stats: CombatBonuses = bonuses, mode: SortieMode = SortieMode.CAMPAIGN,
        mutators: List<StageMutator> = emptyList(),
    ) = BattleSimulation(150L).apply {
        start(StarportCatalog.stageMap.getValue(1).copy(mutators = mutators),
            stats, mapOf("gun" to 1), false, customSeed = 150L, battleMode = BattleModeConfig(mode))
        enemies.clear()
        cooldowns["gun"] = 999f
    }

    private fun target(spec: EnemySpec = normal, hp: Float = 10_000f, id: Int = 700) =
        LiveEnemy(id, spec, 0f, 2.7f, 0f, hp, hp, 0f, 0f, 0)

    @Test fun burnBleedAndStaggeredIceUseWholeSecondsAndProratedExpiry() {
        for (fps in listOf(20, 30, 72, 90, 120)) {
            val s = sim(bonuses.copy(fireDmgBonus = .5f))
            val e = target().apply {
                burnTimer = 1.25f
                burnDps = 20f
                bleedTimer = 1.25f
                bleedDps = 60f
            }
            s.applyFrostbite(e, 1, 1.25f)
            repeat(fps / 2) { s.tickNegativeDamage(e, 1f / fps) }
            s.applyFrostbite(e, 2, .75f)
            repeat(fps / 2 - 1) { s.tickNegativeDamage(e, 1f / fps) }
            assertEquals(10_000f, e.hp, .01f)
            s.tickNegativeDamage(e, 1f / fps)
            assertEquals(9_906f, e.hp, .01f)
            repeat(fps) { s.tickNegativeDamage(e, 1f / fps) }
            // At 2s the younger layers have each hit once, and only the first has paid its half tick.
            assertEquals("fps=$fps", 9_872.5f, e.hp, .02f)
            assertEquals(1, e.frostbiteStacks)
            assertEquals(.75f, e.frostbiteTimer, .0001f)
            assertEquals(0f, e.burnDps, 0f)
            assertEquals(0f, e.bleedDps, 0f)
            repeat(fps) { s.tickNegativeDamage(e, 1f / fps) }
            // The final layer ran from 0.5s to 2.75s and earned 2.25 seconds of damage.
            assertEquals("fps=$fps", 9_867.5f, e.hp, .02f)
            assertEquals(0, e.frostbiteStacks)
        }
    }

    @Test fun refreshingPreservesPhaseAndPurgingClearsOnlyOneSource() {
        val s = sim()
        val e = target()
        repeat(20) {
            e.burnTimer = .6f
            e.burnDps = maxOf(e.burnDps, if (it == 6) 60f else 12f)
            s.tickNegativeDamage(e, .05f)
        }
        assertEquals(9_940f, e.hp, .01f)
        e.bleedTimer = 1f
        e.bleedDps = 35f
        s.tickNegativeDamage(e, .3f)
        e.purgeOneDebuff()
        assertEquals(0f, e.burnTimer, 0f)
        e.burnTimer = 1f
        e.burnDps = 10f
        s.tickNegativeDamage(e, .7f)
        assertEquals(9_905f, e.hp, .01f)
        s.tickNegativeDamage(e, .3f)
        assertEquals(9_895f, e.hp, .01f)
    }

    @Test fun everyDamagingStatusCanCritWithoutSpawningAdditionalHitsOrWallHealing() {
        val s = sim(bonuses.copy(fullHpGuaranteedCrit = true, critDmg = 2f, critHealWall = 100f,
            pctHpGeneric = .04f, pctHpCrit = .08f, pctHpElecBurn = .05f, pctHpThermo = .02f))
        s.resolveWallHit(null, 150f)
        val wall = s.hp
        val burn = target().apply { burnTimer = 1f; burnDps = 30f }
        val bleed = target().apply { bleedTimer = 1f; bleedDps = 60f }
        val thermo = target().apply { thermoBurnTimer = 1f }
        val arc = target().apply { elecBurnTimer = 1f; elecBurnSnapshotHp = 9_000f }
        for (e in listOf(burn, bleed, thermo, arc)) s.tickNegativeDamage(e, 1f)
        assertEquals(9_940f, burn.hp, .01f)
        assertEquals(9_880f, bleed.hp, .01f)
        assertEquals(9_600f, thermo.hp, .01f)
        assertEquals(9_820f, arc.hp, .01f)
        assertEquals(wall, s.hp, .01f)
    }

    @Test fun percentageBurnKeepsThePostCritCapAndProratesItAtExpiry() {
        val s = sim(bonuses.copy(atkFlat = 1, fullHpGuaranteedCrit = true, critDmg = 2f,
            pctHpThermo = .06f, pctHpBurn = .06f, pctHpElecBurn = .30f))
        for (tier in EnemyTier.entries) {
            val spec = normal.copy(tier = tier)
            val oil = target(spec, 2_000_000f).apply { burnTimer = 1f }
            val thermo = target(spec, 2_000_000f).apply { thermoBurnTimer = .25f }
            val arc = target(spec, 2_000_000f).apply { elecBurnTimer = 1f; elecBurnSnapshotHp = maxHp }
            for (e in listOf(oil, thermo, arc)) s.tickNegativeDamage(e, 1f)
            assertEquals("Oil is a core burn capped at 10,000 panel ATK", 1_990_000f, oil.hp, .1f)
            assertEquals(1_962_500f, thermo.hp, .1f)
            assertEquals(1_850_000f, arc.hp, .1f)
        }
    }

    @Test fun independentKillRollsBypassOnlyTheDirectHitCooldown() {
        val s = sim(bonuses.copy(atkFlat = 1, instantKillChance = 1f, teleportChance = 1f,
            pctHpBurn = .0001f, pctHpThermo = .0001f, pctHpElecBurn = .0005f))
        val e = target(hp = 2_000_000f).apply {
            z = 1f
            instakillIcd = 2f
            burnTimer = 1f
            burnDps = 4f
            bleedTimer = 1f
            bleedDps = 6f
            elecBurnTimer = 1f
            elecBurnSnapshotHp = hp
            thermoBurnTimer = 1f
        }
        s.applyFrostbite(e, 2, 1f)
        s.tickNegativeDamage(e, 1f)
        assertEquals(7, s.instakillProcs)
        assertEquals(1, s.teleportProcs)
        assertEquals(2f, e.instakillIcd, 0f)
        assertEquals(1_982_500f, e.hp, .01f)
        e.instakillIcd = 0f
        e.bleedTimer = 1f
        e.bleedDps = 6f
        assertEquals(1, e.frostbiteStacks)
        s.tickNegativeDamage(e, 1f)
        assertEquals(0, e.frostbiteStacks)
        assertEquals(9, s.instakillProcs) // both the second frostbite layer and bleed roll
        s.applyDamage(e, 1f, ElementType.ICE, "cryo")
        assertEquals(10, s.instakillProcs)
    }

    @Test fun immuneAndNondamagingStatusesNeverExecuteAndLethalDamageStopsRolls() {
        val s = sim(bonuses.copy(instantKillChance = 1f, pctHpThermo = .02f))
        val blocked = target(normal.copy(absoluteImmuneAllElem = true, absoluteImmunePhysical = true))
        for (e in listOf(blocked, target(normal.copy(tier = EnemyTier.ELITE)), target(normal.copy(tier = EnemyTier.BOSS)))) {
            e.burnTimer = 1f
            e.burnDps = 1f
            e.bleedTimer = 1f
            e.bleedDps = 1f
            e.thermoBurnTimer = 1f
            s.tickNegativeDamage(e, 1f)
            assertTrue(e.hp > 0f)
        }
        assertEquals(blocked.maxHp, blocked.hp, 0f)
        val other = target()
        s.applyGrievous(other)
        s.applyControl(other, ControlType.PARALYZE, 1f)
        s.tickNegativeDamage(other, 1f)
        assertEquals(0, s.instakillProcs)
        val doomed = target().apply { bleedTimer = 1f; bleedDps = 1f; thermoBurnTimer = 1f }
        s.applyFrostbite(doomed, 99)
        s.tickNegativeDamage(doomed, 1f)
        assertEquals(1, s.instakillProcs)
        assertTrue(doomed.hp <= 0f)
    }

    @Test fun deepControlInterruptsChannelsAndIgnoresEveryCombinationOfImmunityAndRage() {
        val s = sim()
        for (innate in listOf(false, true)) for (rage in listOf(false, true)) {
            val spec = normal.copy(immuneFreeze = innate, immuneParalyze = innate, immuneStun = innate,
                immuneSlow = innate, immunePull = innate, immuneKnockback = innate)
            for (type in ControlType.entries) {
                val e = target(spec).apply { enraged = rage; windupTimer = .7f; channel = .5f }
                val expected = type == ControlType.DEEP_FREEZE || type == ControlType.FEAR || !innate && !rage
                assertEquals("$innate/$rage/$type", expected, s.applyControl(e, type, 1f))
                if (type == ControlType.DEEP_FREEZE || type == ControlType.FEAR) {
                    assertTrue(e.isHardControlled)
                    assertEquals(type == ControlType.DEEP_FREEZE, e.isDeepFrozen)
                    assertEquals(type == ControlType.DEEP_FREEZE, e.isFrozenAny)
                    assertEquals(type == ControlType.FEAR, e.fearTimer > 0f)
                    assertEquals(0f, e.stunTimer, 0f)
                    assertEquals(0f, e.channel, 0f)
                    assertEquals(0f, e.windupTimer, 0f)
                    assertEquals(0f, e.freezeTimer, 0f)
                }
            }
        }
    }

    @Test fun enragePreservesDeepFreezeAtTheWallAndDoesNotRestartTheClock() {
        val s = sim(mode = SortieMode.ENDLESS)
        val e = target(normal.copy(tier = EnemyTier.BOSS, blinkCooldown = 2f)).apply {
            spawnAge = 299.98f
            attackCooldown = 0f
            blinkTimer = 0f
            z = wallStopZ
        }
        s.enemies.add(e)
        s.applyControl(e, ControlType.DEEP_FREEZE, .2f)
        val before = s.hp
        repeat(2) { s.step(.05f) }
        assertTrue(e.enraged && e.isDeepFrozen)
        assertEquals(0f, e.blinkTimer, 0f)
        assertEquals(before, s.hp, 0f)
        assertTrue(s.applyControl(e, ControlType.DEEP_FREEZE, .25f))
        repeat(4) { s.step(.05f) }
        assertEquals(before, s.hp, 0f)
        repeat(3) { s.step(.05f) }
        assertTrue(e.enraged && !e.isDeepFrozen)
        assertEquals(0f, e.enrageTimer, 0f)
        assertTrue(e.blinkTimer > 0f)
        assertTrue(s.hp < before)
    }

    @Test fun fearSurvivesEnrageStopsBlinkAndWallAttacksThenExpires() {
        val s = sim(mode = SortieMode.ENDLESS)
        val e = target(normal.copy(tier = EnemyTier.BOSS, blinkCooldown = 2f)).apply {
            spawnAge = 299.98f
            attackCooldown = 0f
            blinkTimer = 0f
            z = wallStopZ
        }
        s.enemies.add(e)
        val before = s.hp
        assertTrue(s.applyControl(e, ControlType.FEAR, .2f))
        repeat(2) { s.step(.05f) }
        assertTrue(e.enraged && e.isHardControlled && !e.isDeepFrozen)
        assertEquals(.1f, e.fearTimer, .001f)
        assertEquals(before, s.hp, 0f)
        assertEquals(0f, e.blinkTimer, 0f)
        assertTrue(s.applyControl(e, ControlType.FEAR, .25f))
        repeat(4) { s.step(.05f) }
        assertEquals(before, s.hp, 0f)
        repeat(3) { s.step(.05f) }
        assertTrue(e.enraged && !e.isHardControlled && e.blinkTimer > 0f)
        assertTrue(s.hp < before)
    }

    @Test fun fearInterruptsTheGapBetweenAttacksAndRefreshesWithoutStacking() {
        val s = sim(bonuses.copy(ccDurationBonus = .50f))
        for (code in listOf("N08", "N13", "E02", "E08", "B06")) {
            val e = target(normal.copy(codexId = code, negativeDurReduce = .20f)).apply {
                attackCount = 1
                attackCooldown = .08f
            }
            assertTrue(s.applyControl(e, ControlType.FEAR, 2f))
            assertTrue(s.applyControl(e, ControlType.FEAR, 1f))
            assertEquals(2.4f, e.fearTimer, .001f)
            assertEquals(2, e.attackCount)
            assertEquals(e.spec.attackIntervalSec, e.attackCooldown, 0f)
        }
    }

    @Test fun innateControlImmunityPreventsSlowButDoesNotPreventFrostbiteDamage() {
        val s = sim()
        val spec = normal.copy(immuneFreeze = true, immuneParalyze = true, immuneStun = true,
            immuneSlow = true, immunePull = true, immuneKnockback = true)
        val a = target(spec)
        val b = target(spec, id = 701)
        s.enemies.addAll(listOf(a, b))
        s.applyFrostbite(a, 2)
        repeat(20) { s.step(.05f) }
        assertEquals(a.z, b.z, .0001f)
        assertEquals(8f, b.hp - a.hp, .01f)
    }

    @Test fun recoveryFollowsRecipientAndCountsOnlyTimeSpentWounded() {
        for (reverse in listOf(false, true)) {
            val s = sim()
            val patient = target().apply { hp = 5_000f; burnTimer = 2f; grievousTimer = .025f }
            val medic = target(normal.copy(healPerSecRatio = .008f), id = 701).apply { grievousTimer = 2f }
            val pair = listOf(medic, patient)
            s.enemies.addAll(if (reverse) pair.reversed() else pair)
            s.step(.05f)
            assertEquals(5_003f, patient.hp, .01f)
            s.step(.05f)
            assertEquals(5_007f, patient.hp, .01f)
            patient.revivingSec = .5f
            assertEquals(0f, patient.healingMultiplier(), 0f)
        }
        val s = sim()
        val dying = target(normal.copy(deathHealRatio = .1f), id = 702).apply { hp = 0f; grievousTimer = 2f }
        val healthy = target().apply { hp = 5_000f; burnTimer = 2f }
        val wounded = target(id = 701).apply { hp = 5_000f; grievousTimer = 2f }
        s.enemies.addAll(listOf(dying, healthy, wounded))
        s.step(.05f)
        assertEquals(6_000f, healthy.hp, .01f)
        assertEquals(5_500f, wounded.hp, .01f)
    }

    @Test fun wallLifestealFromAnEnragedAttackerIsReducedByWoundsOnly() {
        for (wounded in listOf(false, true)) {
            val s = sim(mutators = listOf(StageMutator.VAMPIRIC))
            val e = target().apply {
                hp = 5_000f
                burnTimer = 2f
                z = wallStopZ
                attackCooldown = 0f
                enraged = true
            }
            if (wounded) s.applyGrievous(e)
            s.enemies.add(e)
            s.step(.05f)
            assertEquals(if (wounded) 5_125f else 5_250f, e.hp, .01f)
        }
    }
}
