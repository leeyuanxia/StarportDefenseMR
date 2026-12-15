package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.model.CombatBonuses
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BulletSkillOwnershipTest {
    @Test
    fun conversionsAndFollowUpsBelongToGunWithoutTakingAnActiveSlot() {
        val routes = mapOf(
            "thermo" to "evo_fire_gun", "arc" to "evo_elec_gun",
            "cryo" to "evo_ice_gun", "zero_field" to "evo_ice_gun",
        )
        for ((source, conversion) in routes) {
            val sim = BattleSimulation(181L)
            sim.start(
                StarportCatalog.stageMap.getValue(1), CombatBonuses(atkFlat = 200),
                mapOf("gun" to 15, source to 15), coop = false, commanderLv = 18,
            )
            val elementalCards = routes.values.flatMap { listOf(it, "${it}_plus") }.toSet() + "evo_ice_shards"
            repeat(48) {
                sim.openDraft()
                assertFalse(sim.draftOptions.any { it.id in elementalCards })
            }
            sim.activeSkills.add(source)
            val wanted = mutableSetOf(conversion, "${conversion}_plus")
            if (conversion == "evo_ice_gun") wanted += "evo_ice_shards"
            for (attempt in 1..1024) {
                sim.openDraft()
                for (candidate in sim.draftOptions.filter { it.id in elementalCards }) {
                    assertTrue("$source offered an unrelated or repeated ${candidate.id}", candidate.id in wanted)
                    if (conversion in wanted) assertEquals(conversion, candidate.id)
                }
                val index = sim.draftOptions.indexOfFirst { it.id in wanted }
                if (index < 0) continue
                val option = sim.draftOptions[index]
                assertEquals(option.id, "gun", option.skillId)
                assertFalse(option.isNewLearn)
                assertTrue(sim.pickDraft(index, sim.draftOptions))
                assertEquals(listOf(source), sim.activeSkills.toList())
                wanted.remove(option.id)
                if (wanted.isEmpty()) break
            }
            assertTrue("Missing $source route cards $wanted", wanted.isEmpty())
            assertEquals(1, sim.gunElementTier)
            assertEquals(1.70f, sim.gunDmgMul, .0001f)
            repeat(96) {
                sim.openDraft()
                assertFalse("$source must stop after one follow-up", sim.draftOptions.any { it.id in elementalCards })
            }
        }
    }
}
