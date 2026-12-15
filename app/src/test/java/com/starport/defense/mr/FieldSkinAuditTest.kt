package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.*
import com.starport.defense.mr.domain.engine.PercentTrial
import com.starport.defense.mr.domain.engine.panelAttack
import com.starport.defense.mr.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class FieldSkinAuditTest {
    private val cat = StarportCatalog
    private val normal = cat.enemyMap.getValue("sw_grub").copy(evasionChance = 0f, weakElements = emptySet())
    private fun target(n: Int = 1, hp: Float = 100_000f) = LiveEnemy(n, normal, 0f, 1f, 0f, hp, hp, 0f, 0f, 0)
    private fun battle(vararg skins: String, star: Int = 1) = BattleSimulation(42).apply {
        start(cat.stages.first(), CombatBonuses(
            atkFlat = 100, critRate = 0f, equippedRegularSkinIds = skins.toSet(),
            equippedSkinStars = skins.associateWith { star }, commanderSkinId = "",
            coreSkinId = "", coreStarDmgBonus = 0f,
        ), cat.skills.associate { it.id to 31 }, false)
        enemies.clear()
        cooldowns["gun"] = 9999f
    }
    @Test fun everyCommanderSkinUsesStarLevelAndRequiresAnEffectSlot() {
        val all = cat.activeCosmetics.filter { it.category == CosmeticCategory.COMMANDER }
        assertEquals(98, all.size)
        val fresh = cat.freshStarterSaveState(1L).copy(
            commanderLevel = 100, skillLevels = cat.skills.associate { it.id to 31 },
            equippedSkinGroups = emptyList(), equippedPrismaticSkinIds = emptyList(),
            cosmeticStars = all.associate { it.id to 5 },
        )
        for (item in all) for (stars in 1..5) {
            val id = item.id
            val original = fresh.copy(cosmeticStars = fresh.cosmeticStars + (id to stars))
            val before = cat.computeBonuses(original)
            assertEquals(id, before, cat.computeBonuses(original.copy(commanderSkinId = id)))
            val worn = cat.toggleCommanderSkinSlot(original, item).first
            val after = cat.computeBonuses(worn)
            assertEquals(id, mapOf(id to stars), after.equippedSkinStars)
            if (id == "cmd_dawn" && stars == 1) {
                // The free 1★ suit grants a percentage only, as listed in its first-star description.
                assertEquals(.08f, after.atkPct - before.atkPct, .0001f)
                assertEquals(before.atkFlat, after.atkFlat)
            } else {
                assertTrue(id, after.perSkillSkinDmgBonus.getValue(requireNotNull(item.coreSkillId)) > 0f)
                assertEquals(id, item.skinAtkPerStar * stars, after.atkFlat - before.atkFlat)
            }
            assertTrue(id, after.panelAttack() > before.panelAttack())
            assertEquals(id, before, cat.computeBonuses(cat.toggleCommanderSkinSlot(worn, item).first))
        }
    }
    @Test fun percentComponentsUseDifferentFinalCeilings() {
        val s = battle()
        val e = target(hp = 1_000_000_000f)
        assertEquals(10_000f, BattleSimulation.NON_GEM_PERCENT_CAP, 0f)
        assertEquals(1_000_000f, s.applyNonGemPercent(e, 50_000_000f, ElementType.FIRE, "mech"), 0f)
        assertEquals(15_000_000f, BattleSimulation.calcL2ElementPercentDamage(e.maxHp, .03f, 100f), 0f)
        assertEquals(10_000_000f, BattleSimulation.calcL2ElementPercentDamage(e.maxHp, .08f, 100f, BattleSimulation.AIRSTRIKE_GEM_CAP), 0f)
        assertEquals(60f, BattleSimulation.nonGemPercent(3000f, .02f, 100f), .01f)
    }
    @Test fun hitOnlyTrialHasPerTargetDebounceAndNeverLeaksToNormalPlay() {
        val s = BattleSimulation(1L)
        fun reset() = s.start(cat.stages.first(), CombatBonuses(atkFlat=100, critRate=0f, pctHpThermo=.02f), mapOf("thermo" to 1), false)
        reset()
        val a = target()
        val b = target(2)
        s.percentTrial = PercentTrial.THERMO_HIT_1S
        repeat(12) { s.thermoTrialHit(a) }
        s.thermoTrialHit(b)
        assertEquals(98_000f, a.hp, .01f)
        assertEquals(a.hp, b.hp, 0f)
        reset()
        assertEquals(PercentTrial.LIVE, s.percentTrial)
        val c = target().apply { thermoBurnTimer = 4f }
        s.tickNegativeDamage(c, 4f)
        assertEquals(92_000f, c.hp, .01f)
        s.percentTrial = PercentTrial.THERMO_2S
        val d = target().apply { thermoBurnTimer = 4f }
        s.tickNegativeDamage(d, 4f)
        assertEquals(96_000f, d.hp, .01f)
    }
    @Test fun windExtensionBelongsToOneEyeAndIsCappedAtNineKills() {
        for (st in 1..5) {
            val s = battle("skin_singularity_g1", star=st)
            val p = LivePool(55, 0f, 1f, .4f, PoolKind.VORTEX, 5f, 5f, 1f)
            val p2 = p.copy(id=54)
            s.pools.addAll(listOf(p, p2))
            repeat(20) { i ->
                val e = target(i)
                s.fieldSkins.windContact(p,e)
                s.fieldSkins.windKill(e)
                s.fieldSkins.windKill(e)
            }
            assertEquals(5f + st * 4.5f, p.life, .01f)
            assertEquals(5f, p2.life, .01f)
        }
    }
    @Test fun eachWindEyeUsesDistinctTargetsAndItsOwnFiveSecondTimer() {
        val s = battle("skin_singularity_g2","skin_singularity_g3")
        val p = LivePool(11,0f,1f,.35f, PoolKind.VORTEX, 6f,6f,5f)
        val e = target()
        s.enemies.add(e)
        repeat(25) { s.fieldSkins.windContact(p,e) }
        s.fieldSkins.step(.5f)
        assertEquals(e.maxHp,e.hp,0f)
        for (id in 2..25) s.fieldSkins.windContact(p,target(id))
        s.fieldSkins.step(.5f)
        assertTrue(e.hp < e.maxHp)
        val before = e.hp
        s.fieldSkins.windTick(p,4.9f)
        assertEquals(before,e.hp,0f)
        s.fieldSkins.windTick(p,.1f)
        assertTrue(e.hp < before)
    }
    @Test fun droneThornsStayOnEachTargetAndSawUsesContactTime() {
        val s = battle("skin_drone_g4","skin_drone_g3")
        val a = target()
        val b = target(2)
        repeat(19) { s.fieldSkins.hit("swarm_drone",a,it+1,35f) }
        s.fieldSkins.hit("swarm_drone",b,20,35f)
        assertEquals(100_000f, b.hp, 0f)
        s.fieldSkins.hit("swarm_drone",a,21,35f)
        assertEquals(99_000f, a.hp, .1f)
        assertEquals(1, b.droneThorns)
        val d = LiveDrone(8,.2f,1f,0f,10f)
        s.enemies.add(b)
        s.fieldSkins.saw(d,.29f)
        assertEquals(100_000f,b.hp,0f)
        s.fieldSkins.saw(d,.01f)
        assertTrue(b.hp < 100_000f)
    }
    @Test fun expiryEffectsRequireNativeOilOrFrostField() {
        val s = battle("skin_napalm_g3", "skin_zero_g3")
        val e = target()
        s.enemies.add(e)
        val p = LivePool(1,0f,1f,.40f,PoolKind.ICE,.01f,1f,0f)
        s.fieldSkins.expire(p)
        s.fieldSkins.step(.20f)
        assertEquals(e.maxHp,e.hp,0f)
        s.fieldSkins.expire(p.copy(nativeZeroField=true))
        repeat(24) { s.fieldSkins.step(.05f) }
        assertEquals(8,e.frostbiteStacks)
        e.x = .18f
        val before = e.hp
        s.fieldSkins.expire(p.copy(kind=PoolKind.FIRE,nativeNapalm=true))
        s.fieldSkins.step(.05f)
        assertTrue(e.hp < before)
    }
    @Test fun laserPulsesAndMeteorBarrageUseActualCadence() {
        val s = battle("skin_laser_g3","skin_barrage_g3")
        val e = target()
        s.enemies.add(e)
        s.fieldSkins.cast("orbital_laser",2,e,100f)
        repeat(60) { s.fieldSkins.step(.05f) }
        assertEquals(99_600f,e.hp,.1f)
        s.fieldSkins.hit("star_barrage",e,15,100f)
        repeat(60) { s.fieldSkins.step(.05f) }
        assertEquals(94_800f,e.hp,.1f)
        assertTrue(e.stunTimer>0)
    }
    @Test fun timedPrismaticEffectsResetBetweenBattles() {
        val s = battle("skin_barrage_p","skin_drone_p","skin_zero_p","skin_singularity_p","skin_napalm_p")
        val e = target()
        s.enemies.add(e)
        repeat(159) { s.fieldSkins.step(.05f) }
        assertEquals(e.maxHp, e.hp, 0f)
        s.fieldSkins.step(.05f)
        assertTrue(e.hp < e.maxHp)
        repeat(650) { s.fieldSkins.step(.05f) }
        assertTrue(e.deepFreezeTimer > 0f)
        assertTrue(e.evasionDown > 0f)
        assertTrue(e.skinSlow >= .6f)
        assertTrue(s.pools.any { it.nativeNapalm })
        val before = e.hp
        s.fieldSkins.reset()
        repeat(100) { s.fieldSkins.step(.05f) }
        assertEquals(before,e.hp,0f)
    }
}
