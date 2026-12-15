package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.StarportExpeditionCatalog
import com.starport.defense.mr.domain.catalog.StarportSkillData
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.SkillCosmeticSlotGroup
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ExpeditionTest {
    private val catalog = StarportExpeditionCatalog
    private val stage = StarportCatalog.stageMap.getValue(1)
    private val base = CombatBonuses(atkFlat = 100, critRate = 0f, coreStarDmgBonus = 0f)

    @Test
    fun allNewItemsHaveDistinctModelsPortraitsAndPermanentSkillBindings() {
        val items = catalog.skins + catalog.cores
        assertEquals(60, items.map { it.modelId }.distinct().size)
        assertEquals(60, items.map { it.assetPath }.distinct().size)
        assertEquals(StarportCatalog.cosmetics.size, StarportCatalog.cosmetics.distinctBy { it.id }.size)
        for (item in items) {
            assertTrue(item.id, item in StarportCatalog.activeCosmetics)
            assertTrue(item.id, item.coreSkillId in StarportCatalog.skillMap)
            assertTrue(item.id, File("src/main/assets/models/${item.modelId}.glb").length() > 10000)
            assertTrue(item.id, File("src/main/assets/${item.assetPath}").length() > 1024)
        }
    }

    @Test
    fun regularCoresGrantOneEntryAndCommemorativesUseTheWeaponGroup() {
        for (item in catalog.cores) {
            val sid = requireNotNull(item.coreSkillId)
            val save = StarportCatalog.freshStarterSaveState(1_796_700_000L).copy(
                equippedCoreGroups = listOf(SkillCosmeticSlotGroup(sid, listOf(item.id))),
                cosmeticStars = mapOf(item.id to 3),
            )
            val bonuses = StarportCatalog.computeBonuses(save)
            val sim = BattleSimulation(11L)
            sim.start(stage, bonuses.copy(initialLearnedSkillsFromCores =
                if (sid == "gun") emptyList() else listOf(sid)), mapOf(sid to 1), coop = false)
            assertTrue(item.id, bonuses.perSkillCoreDmgBonus.getValue(sid) >= .4f)
            if (item.generation == 0) {
                assertEquals("gun", sid)
                assertTrue(sim.grantedCoreEntries.isEmpty())
            } else {
                for (name in item.grantedEntryPool) assertEquals(name, sid, StarportSkillData.entryByName[name]?.skillId)
                val grant = sim.grantedCoreEntries.single()
                assertTrue(grant, item.grantedEntryPool.any { grant == "$sid:$it" })
            }
        }
    }

    @Test
    fun groupedWeaponCoresReplaceRatherThanDuplicateLegacyBonus() {
        val sim = BattleSimulation(11L)
        fun value(bonus: CombatBonuses): Float {
            sim.start(stage, bonus, mapOf("gun" to 1), coop = false)
            return sim.computeGunShotBaseDamage()
        }
        val noBonus = value(base)
        assertEquals(noBonus * 1.4f, value(base.copy(coreStarDmgBonus = .2f,
            perSkillCoreDmgBonus = mapOf("gun" to .4f))), .001f)
    }

    @Test
    fun scheduledSkinsTriggerOnTimeAndUnequippingClearsTheirEffects() {
        // The fifth barrage skin runs on individual contacts, covered by CoralMarkTest.
        assertEquals(listOf("skin_star_barrage_g5"), (catalog.themes - catalog.scheduledThemes.toSet()).map { it.skinId })
        for (theme in catalog.scheduledThemes) {
            val sid = theme.skill
            val sim = BattleSimulation(99L)
            fun reset(wear: Boolean) {
                val bonuses = base.copy(
                    equippedRegularSkinIds = if (wear) setOf(theme.skinId) else emptySet(),
                    initialLearnedSkillsFromCores = if (sid == "gun") emptyList() else listOf(sid),
                )
                sim.start(stage, bonuses, mapOf(sid to 1), coop = false)
                sim.enemies.clear()
                sim.cooldowns["gun"] = 999f
                sim.cooldowns[sid] = 999f
            }
            fun cast(): Boolean {
                sim.effects.clear()
                sim.enemies.clear()
                sim.enemies.add(BattleSimulation.LiveEnemy(
                    101, StarportCatalog.enemyMap.getValue("sw_grub").copy(evasionChance = 0f),
                    0f, .7f, 0f, 100000f, 100000f, 0f, 0f, 0))
                sim.cooldowns[sid] = 0f
                sim.step(.02f)
                return sim.effects.any { it.colorHex == theme.tint && it.maxLife == .34f }
            }
            reset(true)
            if (theme.interval < 0) {
                assertFalse(theme.key, cast())
                sim.cooldowns[sid] = 999f
                while (sim.elapsedSec < -theme.interval) {
                    val time = sim.elapsedSec
                    sim.enemies.clear()
                    sim.step(.05f)
                    assertTrue(theme.key, sim.elapsedSec > time)
                }
            } else {
                repeat(theme.interval - 1) { assertFalse(theme.key, cast()) }
            }
            assertTrue(theme.key, cast())
            if (theme.interval != 1) assertFalse(theme.key, cast())
            reset(false)
            repeat(maxOf(1, theme.interval)) { assertFalse(theme.key, cast()) }
        }
    }
}
