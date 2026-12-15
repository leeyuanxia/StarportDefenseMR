package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.model.CombatBonuses
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GunDraftCoverageTest {
    private fun battle(bonuses: CombatBonuses = CombatBonuses()) = BattleSimulation(945L).apply {
        start(
            // Keep the default cosmetic's draft preference out of prerequisite checks.
            StarportCatalog.stageMap.getValue(7), bonuses.copy(coreSkinId = "", coreStar = 0),
            StarportCatalog.skills.associate { it.id to 8 },
            coop = false, customSeed = 945L, commanderLv = 32,
        )
    }

    // Never pick filler cards: they could lock the bullet path or satisfy a prerequisite.
    private fun BattleSimulation.takeCard(id: String) {
        val before = activeSkills.toList()
        repeat(2048) {
            openDraft()
            val hand = draftOptions
            val index = hand.indexOfFirst { it.id == id }
            if (index < 0) return@repeat
            val card = hand[index]
            assertEquals(id, 1, hand.count { it.id == id })
            assertTrue(id, pickDraft(index, hand))
            if (id.startsWith("learn_")) {
                assertEquals(id, before + id.removePrefix("learn_"), activeSkills)
            } else {
                assertEquals(id, "gun", card.skillId)
                assertFalse(id, card.isNewLearn)
                assertEquals(id, before, activeSkills)
                assertTrue(id, id in takenEntryIds)
            }
            return
        }
        throw AssertionError("Missing $id after $takenEntryIds with $activeSkills")
    }

    private fun BattleSimulation.exclude(vararg ids: String) {
        repeat(160) {
            openDraft()
            assertEquals(3, draftOptions.size)
            for (card in draftOptions) {
                if (card.id in ids) throw AssertionError("Unexpected ${card.id} after $takenEntryIds with $activeSkills")
            }
        }
    }

    @Test fun allTwelveShotsKeepTheFirstLineEvenAfterTargetLossAndManualRetarget() {
        val sim = battle(CombatBonuses(gunResearchLevel = 60, extraVolley = 1, mercLeftId = "", mercRightId = ""))
        sim.takeCard("learn_crawler")
        repeat(2) { sim.takeCard("gun_burst_plus") }
        sim.takeCard("gun_volley")
        sim.takeCard("gun_volley_plus")
        sim.cooldowns["crawler"] = 500f
        sim.cooldowns["gun"] = 0f
        sim.enemies.clear()
        for ((i, x) in listOf(-.6f, -.2f, .2f, .6f).withIndex()) {
            sim.enemies.add(BattleSimulation.LiveEnemy(800+i, StarportCatalog.enemyMap.getValue("sw_grub"),
                x, 1f, 0f, 10000f, 10000f, 0f, 0f, 0, stunTimer = 10f))
        }
        val ammo = sim.gunAmmo
        sim.setPriorityAim(-.6f, 1f)
        sim.step(0f)
        val first = sim.bullets.first { it.sourceSkill == "gun" }
        assertTrue(first.vx < 0f)
        assertEquals(4, sim.bullets.count { it.sourceSkill == "gun" })
        sim.enemies.first().x = .8f
        sim.setPriorityAim(.6f, 1f)
        repeat(2) { sim.step(.04f) }
        assertEquals(8, sim.bullets.count { it.sourceSkill == "gun" })
        sim.enemies.clear()
        repeat(2) { sim.step(.04f) }
        val shots = sim.bullets.filter { it.sourceSkill == "gun" }
        assertEquals(12, shots.size)
        assertEquals(12, shots.map { it.id }.distinct().size)
        assertEquals(1, shots.map { Triple(it.vx, it.vy, it.vz) }.distinct().size)
        assertTrue(shots.all { it.launch == first.launch })
        first.hitIds.add(998)
        assertTrue(shots.drop(1).all { 998 !in it.hitIds })
        assertEquals(ammo - 1, sim.gunAmmo)

        sim.enemies.add(BattleSimulation.LiveEnemy(999, StarportCatalog.enemyMap.getValue("sw_grub"),
            .6f, 1f, 0f, 10000f, 10000f, 0f, 0f, 0, stunTimer = 10f))
        sim.cooldowns["gun"] = 0f
        sim.step(0f)
        assertTrue(sim.bullets.filter { it.sourceSkill == "gun" }.takeLast(4).all { it.vx > 0f })
        assertEquals(ammo - 2, sim.gunAmmo)
    }

    @Test fun researchUnlocksTwoPicksAtTheExactThresholds() {
        for (level in listOf(49, 50, 59, 60)) {
            val sim = battle(CombatBonuses(gunResearchLevel = level))
            sim.takeCard("learn_crawler")
            if (level >= 50) repeat(2) { sim.takeCard("gun_volley_plus") }
            if (level >= 60) repeat(2) { sim.takeCard("gun_burst_plus") }
            assertEquals(if (level >= 50) 3 else 1, sim.gunVolley)
            assertEquals(if (level >= 60) 3 else 1, sim.gunBurst)
            assertEquals(1f, sim.gunDmgMul, .0001f)
            sim.exclude("gun_burst", "gun_volley_plus", "gun_burst_plus")
        }
    }

    @Test fun baseAndResearchVolleyShareTheTwoPickCapWithAndWithoutAGem() {
        for (gem in 0..1) {
            val sim = battle(CombatBonuses(gunResearchLevel = 60, extraVolley = gem))
            sim.takeCard("learn_crawler")
            repeat(2) { sim.takeCard("gun_burst_plus") }
            sim.takeCard("gun_volley")
            sim.takeCard(if (gem == 0) "gun_volley" else "gun_volley_plus")
            assertEquals(2, sim.gunBurstDraftPicks)
            assertEquals(2, sim.gunVolleyDraftPicks)
            assertEquals(3, sim.gunBurst)
            assertEquals(3 + gem, sim.gunVolley)
            assertEquals(1f, sim.gunDmgMul, .0001f)
            sim.exclude("gun_burst", "gun_volley", "gun_burst_plus", "gun_volley_plus")
        }
    }

    @Test fun rapidFireIsSingleUseAndDamageStillStacksThreeTimes() {
        val sim = battle()
        sim.takeCard("learn_crawler")
        sim.takeCard("gun_rapid")
        repeat(3) { sim.takeCard("gun_dmg") }
        assertEquals(1, sim.gunRapidFireTier)
        assertEquals(3, sim.gunDmgTier)
        assertEquals(2.80f, sim.gunDmgMul, .0001f)
        sim.exclude("gun_rapid", "gun_dmg", "gun_burst")
    }

    @Test fun pierceAndRicochetRequireTheActualBaseCards() {
        val sim = battle()
        sim.takeCard("learn_cryo")
        sim.takeCard("learn_swarm_drone")
        sim.exclude("gun_pierce_plus", "gun_pierce_ricochet")
        sim.takeCard("gun_pierce")
        sim.exclude("gun_pierce_ricochet")
        val damage = sim.gunDmgMul
        repeat(2) { sim.takeCard("gun_pierce") }
        assertEquals(4, sim.gunPierce)
        assertEquals(damage + .60f, sim.gunDmgMul, .0001f)
        repeat(2) { sim.takeCard("gun_ricochet") }
        sim.exclude("gun_pierce", "gun_ricochet", "gun_pierce_plus")
        sim.takeCard("gun_pierce_ricochet")
        assertEquals(5, sim.gunPierce)
        assertEquals(3, sim.gunRicochet)
        sim.exclude("gun_pierce", "gun_ricochet", "gun_pierce_plus", "gun_pierce_ricochet")
    }

    @Test fun bonusPierceCannotSubstituteForTheCardOrExceedTheCap() {
        val sim = battle(CombatBonuses(extraPierce = 4))
        sim.takeCard("learn_swarm_drone")
        sim.takeCard("gun_ricochet")
        sim.takeCard("learn_cryo")
        sim.exclude("gun_pierce_plus", "gun_pierce_ricochet")
        sim.takeCard("gun_pierce")
        assertEquals(6, sim.gunPierce)
        sim.exclude("gun_pierce", "gun_pierce_plus", "gun_pierce_ricochet")
    }

    @Test fun combinedCardIsSingleUseEvenBeforeReachingEitherAbsoluteCap() {
        val sim = battle()
        sim.takeCard("learn_swarm_drone")
        sim.takeCard("gun_ricochet")
        sim.takeCard("learn_cryo")
        sim.takeCard("gun_pierce")
        sim.takeCard("gun_pierce_ricochet")
        assertEquals(2, sim.gunRicochet)
        assertEquals(3, sim.gunPierce)
        sim.exclude("gun_pierce_plus", "gun_pierce_ricochet")
    }

    @Test fun explosiveDamageAndAreaAreIndependentSinglePicks() {
        val sim = battle()
        sim.takeCard("learn_thermo")
        sim.takeCard("gun_dmg")
        sim.takeCard("gun_split")
        sim.exclude("gun_explosive_dmg", "gun_explosive_area")
        sim.takeCard("gun_explosive")
        assertTrue(sim.gunExplosive)
        assertEquals(1f, sim.gunExplosionDamageMul, .0001f)
        assertEquals(1f, sim.gunExplosionRadiusMul, .0001f)
        sim.takeCard("gun_explosive_dmg")
        assertEquals(1.8f, sim.gunExplosionDamageMul, .0001f)
        assertEquals(1f, sim.gunExplosionRadiusMul, .0001f)
        sim.takeCard("gun_explosive_area")
        assertEquals(1.8f, sim.gunExplosionDamageMul, .0001f)
        assertEquals(1.6f, sim.gunExplosionRadiusMul, .0001f)
        sim.exclude("gun_explosive_dmg", "gun_explosive_area")
    }

    @Test fun fireCoreUnlocksExplosiveButDoesNotReplaceThermoForFollowUps() {
        val sim = battle(CombatBonuses(equippedCoreStars = mapOf("core_thermo" to 1)))
        sim.takeCard("learn_crawler")
        sim.takeCard("gun_dmg")
        sim.takeCard("gun_split")
        sim.takeCard("gun_explosive")
        sim.exclude("gun_explosive_dmg", "gun_explosive_area")
        sim.takeCard("learn_thermo")
        sim.takeCard("gun_explosive_area")
        sim.takeCard("gun_explosive_dmg")
    }
}
