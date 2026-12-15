package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.elementDamageBonus
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier

class AllGemTest {
    private val catalog = StarportCatalog
    private val empty = PlayerSaveState()
    private val base = catalog.computeBonuses(empty)
    private fun stats(vararg keys: String): CombatBonuses {
        val preset = keys.map { k -> catalog.createGemFromTemplate(catalog.affixByKey.getValue(k), 7, k) }
        return catalog.computeBonuses(empty.copy(gemPresets = listOf(preset.groupBy { it.slot })))
    }

    // Effects that trigger on a hit, a kill or a specific cast use the exact equipped roll.
    // No passive damage is expected from those gems.
    private val eventOnly = setOf(
        "arc_extra_a", "arc_extra_b", "orb_extra_init_h", "orb_path_dmg_ag",
        "orb_split_h", "orb_split_p", "orb_split_b", "beam_fire_boom_b", "beam_hits_g",
        "beam_hits_p", "beam_hits_stun_ag", "beam_sweep_ag", "laser_extra_b", "laser_refract_a",
        "drone_boom_ag", "drone_speed_g", "drone_speed_p", "crawler_kill_cd_h", "thermo_pool_b",
        "blade_fire_boom_a", "barrage_frag_ag", "barrage_frag_p",
    )

    @Test fun everyCatalogRollReachesTheSelectedBuildOnly() {
        val fields = CombatBonuses::class.java.declaredFields.filter {
            !Modifier.isStatic(it.modifiers) && !it.isSynthetic && it.name !in setOf("equippedGems", "playerPower")
        }.onEach { it.isAccessible = true }
        // Include retired, still-equippable items from existing saves in the wiring audit.
        val templates = catalog.affixByKey.values
        assertEquals(241, catalog.affixPool.size)
        assertEquals(242, templates.size)
        assertEquals(242, templates.map { it.key }.toSet().size)
        val rows = mutableListOf<String>()
        val unhandled = mutableSetOf<String>()
        for (t in templates) for ((r, v) in t.valuesByRarity) {
            val key = t.key
            val gem = catalog.createGemFromTemplate(t, r, "audit-${key}-$r", 0)
            val save = empty.copy(gemPresets = listOf(emptyMap(), mapOf(t.slot to listOf(gem))), activePreset = 1)
            val modified = catalog.computeBonuses(save)
            assertEquals(key, v, modified.gemValue(key), 0f)
            assertEquals(key, t.secondaryByRarity[r] ?: 0f, modified.gemSecondary(key), 0f)
            assertEquals(key, t.effectTextByRarity.getValue(r), gem.fullName)
            assertEquals(key, base, catalog.computeBonuses(save.copy(activePreset = 0, gemBag = listOf(gem))))
            val changed = fields.filter { it.get(modified) != it.get(base) }.map { it.name }.sorted()
            if (changed.isEmpty() && key !in eventOnly) unhandled.add(key)
            if (key in eventOnly) assertTrue("Event effect $key changed passive stats $changed", changed.isEmpty())
            rows.add(listOf(t.slot.name, key, r, gem.fullName, v, gem.secondaryValue,
                changed.joinToString(" + ").ifEmpty { "按战斗事件读取" }).joinToString("\t"))
        }
        assertEquals("No effect channel", emptySet<String>(), unhandled)
        assertEquals(1180, rows.size)
        System.getenv("STARPORT_GEM_AUDIT")?.takeIf { it == "1" }?.let {
            File("build/reports/gem-audit.tsv").apply {
                parentFile?.mkdirs()
                writeText("部位\t词条\t品质\t说明\t主值\t附加值\t装备后更新的战斗字段\n" + rows.joinToString("\n"))
            }
        }
    }

    private fun target() = LiveEnemy(108, catalog.enemyMap.getValue("sw_grub"), 0f, 1.5f, 0f,
        100_000f, 100_000f, 0f, 0f, 0)
    private fun battle(b: CombatBonuses) = BattleSimulation(153L).apply {
        start(catalog.stages.first(), b.copy(critRate = 0f, initialLearnedSkillsFromCores = emptyList()), mapOf("gun" to 1), false)
        enemies.clear()
    }

    @Test fun everyElementalSlotAndRarityChangesItsOwnDamageChannel() {
        val types = mapOf("fire" to ElementType.FIRE, "ice" to ElementType.ICE, "wind" to ElementType.WIND,
            "elec" to ElementType.ELECTRIC, "phys" to ElementType.PHYSICAL, "energy" to ElementType.ENERGY)
        var keys = 0
        for (t in catalog.affixPool) {
            val type = types[t.key.substringBefore("_dmg")] ?: continue
            if (!t.key.contains("_dmg")) continue
            keys++
            for ((r, v) in t.valuesByRarity) {
                val gem = catalog.createGemFromTemplate(t, r, "test")
                val b = catalog.computeBonuses(empty.copy(gemPresets = listOf(mapOf(t.slot to listOf(gem)))))
                val sim = battle(b)
                val initial = battle(base)
                for (element in ElementType.entries) {
                    val hit = sim.applyDamage(target(), 100f, element, "arc", false)
                    val before = initial.applyDamage(target(), 100f, element, "arc", false)
                    assertEquals("${t.key} $r $element", before * if (element == type) 1f + v / (1f + base.elementDamageBonus(type)) else 1f, hit, .001f)
                }
            }
        }
        assertEquals(36, keys)
    }

    @Test fun conditionalDamageGemsRequireTheirOwnConditions() {
        val sim = battle(stats("full_hp_dmg", "near_wall_dmg_g", "status_dmg", "expl_dmg_h",
            "out_dmg_g", "boss_dmg", "per_skill_dmg", "low_wall_dmg_g"))
        val e = target().apply { hp = maxHp * .7f }
        fun hit(explosion: Boolean = false) = sim.applyDamage(e, 100f, ElementType.WIND, "singularity",
            allowProc = false, explosion = explosion)
        assertEquals(114f, hit(), .001f)
        e.hp = e.maxHp
        assertEquals(114f * 1.70f, hit(), .001f)
        e.z = 1.24f
        assertEquals(114f * 1.70f * 1.42f, hit(), .001f)
        e.z = 1.5f
        e.hp = 50_000f
        e.grievousTimer = 1f
        assertEquals(114f * 1.42f, hit(), .001f)
        e.grievousTimer = 0f
        assertEquals(114f * 1.21f, hit(true), .001f)
        sim.activeSkills.add("arc")
        assertEquals(114f * 1.18f, hit(), .001f)
        sim.resolveWallHit(null, sim.maxHp * .75f)
        assertEquals(114f * 1.18f * 2.1f, hit(), .001f)
    }

    @Test fun aGemNeverTurnsAnAlmostFullTargetIntoAGuaranteedCritical() {
        val sim = battle(stats("full_hp_crit"))
        val e = target()
        assertTrue(sim.applyDamage(e, 1f, ElementType.FIRE, "napalm") < 0f)
        assertTrue(sim.applyDamage(e, 1f, ElementType.FIRE, "napalm") > 0f)
    }

    @Test fun crowdControlBurnAndFrostbiteShareExtensionAndResistance() {
        val sim = battle(stats("cc_ext_h", "cc_ext", "cc_ext_ag", "cc_ext_a", "cc_ext_p", "cc_ext_g"))
        val e = target()
        val n = e.copy(spec = e.spec.copy(negativeDurReduce = .25f))
        assertTrue(sim.applyIceFreeze(n, 1f))
        sim.applyFrostbite(n, 1, 1f)
        sim.applyGrievous(n, 1f)
        assertEquals(3f, n.freezeTimer, .0001f)
        assertEquals(3f, n.frostbiteTimer, .0001f)
        assertEquals(3f, n.grievousTimer, .0001f)
    }

    @Test fun oneReleaseRollIsSharedAcrossAllProjectilesButNotTheNextCast() {
        val b = stats("ignore_dr", "cryo_init_extra", "skill_speed_b")
        val sim = battle(b)
        sim.activeSkills.add("cryo")
        sim.enemies.add(target())
        val rolls = mutableSetOf<Boolean>()
        repeat(50) {
            sim.bullets.clear()
            sim.cooldowns["gun"] = 999f
            sim.cooldowns["cryo"] = 0f
            sim.step(.01f)
            val volley = sim.bullets.filter { it.sourceSkill == "cryo" }
            assertEquals(2, volley.size)
            val first = checkNotNull(volley.first().bypassReduction)
            assertEquals(first, volley.last().bypassReduction)
            assertEquals(2.9f * BattleSimulation.SKILL_PROJECTILE_SPEED_SCALE * 1.56f,
                kotlin.math.hypot(volley.first().vx, volley.first().vz), .0001f)
            rolls.add(first)
        }
        assertEquals(setOf(true, false), rolls)
    }

    @Test fun extraCastAndCooldownApplyToTheRealReleaseAndNeverRecurse() {
        val b = stats("extra_cast", "cd", "cd_a", "cd_b")
        assertEquals(.06f, b.extraCastChance, .0001f)
        val sim = battle(b.copy(extraCastChance = 1f))
        sim.activeSkills.add("singularity")
        sim.enemies.add(target())
        sim.cooldowns["gun"] = 999f
        sim.cooldowns["singularity"] = 0f
        sim.step(.01f)
        assertEquals(2, sim.pools.size)
        assertEquals(7f * .79f, sim.cooldowns.getValue("singularity"), .001f)
    }
}
