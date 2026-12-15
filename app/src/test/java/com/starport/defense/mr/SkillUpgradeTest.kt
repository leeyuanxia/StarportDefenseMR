package com.starport.defense.mr

import com.starport.defense.mr.data.PlayerSaveCodec
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.PlayerSaveState
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillUpgradeTest {
    private val catalog = StarportCatalog

    private fun roundTrip(save: PlayerSaveState): PlayerSaveState =
        PlayerSaveCodec.fromJson(JSONObject(PlayerSaveCodec.toJson(save).toString()))

    @Test
    fun fragmentCostsIncreaseEveryLevelAndEndAtOneThousand() {
        val costs = (0..30).map(catalog::skillUpgradeFragmentCost)
        assertTrue(costs.first() > 0)
        assertTrue(costs.zipWithNext().all { (a, b) -> b > a })
        assertEquals(1_000, costs.last())
        assertEquals(0, catalog.skillUpgradeFragmentCost(31))
    }

    @Test
    fun eachSkillSpendsOnlyItsOwnFragmentsAndKeepsOriginalCurrencyCosts() {
        val base = catalog.demoVeteranSaveState(123L)
        for (skill in catalog.skills) {
            val id = skill.id
            val ready = base.copy(
                skillLevels = base.skillLevels + (id to 30),
                skillFragments = base.skillFragments + (id to 1_007),
            )
            assertTrue(catalog.canUpgradeSkill(ready, id))
            val upgraded = catalog.upgradeSkill(ready, id)
            assertEquals(
                ready.copy(
                    gold = ready.gold - catalog.skillUpgradeGoldCost(30),
                    manuals = ready.manuals - catalog.skillUpgradeManualCost(30),
                    skillLevels = ready.skillLevels + (id to 31),
                    skillFragments = ready.skillFragments + (id to 7),
                ),
                upgraded,
            )
            assertFalse(catalog.canUpgradeSkill(upgraded, id))
            assertSame(upgraded, catalog.upgradeSkill(upgraded, id))
        }
    }

    @Test
    fun shortagesAndLockedSkillsNeverConsumeAnyResources() {
        val ready = catalog.demoVeteranSaveState(123L).copy(
            skillLevels = mapOf("cryo" to 30),
            skillFragments = mapOf("cryo" to 1_000, "arc" to 2_000, "star_barrage" to 1_000),
        )
        for (blocked in listOf(
            ready.copy(skillFragments = ready.skillFragments + ("cryo" to 999)),
            ready.copy(skillFragments = mapOf("arc" to 5_000)),
            ready.copy(gold = catalog.skillUpgradeGoldCost(30) - 1),
            ready.copy(manuals = catalog.skillUpgradeManualCost(30) - 1),
        )) {
            assertFalse(catalog.canUpgradeSkill(blocked, "cryo"))
            assertSame(blocked, catalog.upgradeSkill(blocked, "cryo"))
        }
        val locked = ready.copy(commanderLevel = 1)
        for (id in listOf("star_barrage", "unknown")) {
            assertFalse(catalog.canUpgradeSkill(locked, id))
            assertSame(locked, catalog.upgradeSkill(locked, id))
        }
    }

    @Test
    fun starterReceivesFirstUpgradeOnlyForUnlockedSkills() {
        val starter = catalog.freshStarterSaveState(123L)
        val unlocked = catalog.skills.filter { it.unlockLevel == 1 }.map { it.id }
        assertTrue("gun" in unlocked)
        assertEquals(unlocked.associateWith { catalog.skillUpgradeFragmentCost(0) }, starter.skillFragments)
        assertEquals(starter.skillFragments, roundTrip(starter).skillFragments)
        assertTrue(roundTrip(starter.copy(skillFragments = emptyMap())).skillFragments.isEmpty())
    }

    @Test
    fun legacyInventoryGetsOneUpgradePerUnlockedUnfinishedSkillExactlyOnce() {
        val previous = catalog.demoVeteranSaveState(123L).copy(
            commanderLevel = 2,
            skillLevels = catalog.skills.associate { it.id to if (it.id == "gun") 31 else 14 },
        )
        val legacy = PlayerSaveCodec.toJson(previous).apply { remove("skillFragments") }
        val migrated = PlayerSaveCodec.fromJson(legacy)
        val eligible = catalog.skills.filter { it.unlockLevel <= 2 && it.id != "gun" }
        assertEquals(eligible.associate { it.id to catalog.skillUpgradeFragmentCost(14) }, migrated.skillFragments)
        assertEquals(previous.skillLevels, migrated.skillLevels)
        assertEquals(previous.gold, migrated.gold)
        assertEquals(previous.manuals, migrated.manuals)
        val spent = catalog.upgradeSkill(migrated, "cryo")
        val saved = roundTrip(spent)
        assertEquals(15, saved.skillLevels.getValue("cryo"))
        assertEquals(0, saved.skillFragments["cryo"] ?: 0)
        assertEquals(spent.skillFragments, saved.skillFragments)
        assertFalse(catalog.canUpgradeSkill(saved, "cryo"))
    }
}
