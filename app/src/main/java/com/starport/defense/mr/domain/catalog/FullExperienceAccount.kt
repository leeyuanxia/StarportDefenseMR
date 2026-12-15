package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.domain.engine.GearForging
import com.starport.defense.mr.domain.engine.GlobalRescue
import com.starport.defense.mr.domain.model.*
import kotlin.random.Random

/** A fresh, deterministic showcase save. No resources or identifiers come from the player's save. */
internal object FullExperienceAccount {
    private val openingSkills = listOf("cryo", "thermo", "orbital_laser")

    private fun groups(items: List<CosmeticItem>) = openingSkills.map { id ->
        val generations = items.filter { it.coreSkillId == id && !it.isPrismatic }.sortedBy { it.generation }
        SkillCosmeticSlotGroup(id, generations.take(StarportCatalog.MAX_REGULAR_PER_SKILL).map { it.id })
    }

    fun create(nowEpochSec: Long): PlayerSaveState = with(StarportCatalog) {
        val checkpoints = GlobalRescue.difficulties.map(GlobalRescue::checkpoint).toSet()
        val mechs = sanitizeEquippedMechs(listOf("mech_helios", "mech_titan", "mech_frost"))
        // Nine blue gems per slot support two consecutive rounds of 3:1 synthesis.
        val rng = Random(1214)
        val bag = EquipSlot.entries.flatMap { slot ->
            List(9) { index -> rollGem(3, slot, "full_bag_${slot.id}_$index", rng) }
        }
        val save = freshStarterSaveState(nowEpochSec).copy(
            nickname = "满配体验号",
            userId = "guest-full-experience",
            commanderLevel = 100,
            diamonds = 20_000_000,
            potions = 10_000,
            gold = 1_000_000,
            supplyKeys = 10,
            brilliantKeys = 10,
            selectedStageId = stages.last().id,
            stageStars = stages.associate { it.id to 3 },
            claimedFirstClearStages = stageMap.keys.toSet(),
            claimedMilestoneChests = milestoneStages.toSet(),
            encounteredEnemyIds = enemyMap.keys.toSet(),
            claimedCodexIds = enemyMap.keys.toSet(),
            eliteClearedStages = checkpoints,
            rescueCleared = GlobalRescue.difficulties.toSet(),
            battlesPlayed = stages.size + checkpoints.size + GlobalRescue.difficulties.count(),
            totalKills = stages.size * 1_500,
            skillLevels = skills.associate { it.id to 31 },
            skillFragments = emptyMap(),
            gunResearchLevel = 150,
            wallLevel = 108,
            wallTechs = wallMechanisms.map { it.id }.toSet(),
            wallMechLevels = wallMechanisms.associate { it.id to it.maxLevel },
            cosmeticStars = activeCosmetics.associate { it.id to 5 },
            mercAdvanceLevels = activeCosmetics.filter { it.category == CosmeticCategory.MERC }.associate { it.id to 11 },
            commanderSkinId = "skin_cryo_g4",
            coreSkinId = "core_cryo_g4",
            equippedSkinGroups = groups(StarportCosmeticsCatalog.originalSkins),
            equippedCoreGroups = groups(StarportCosmeticsCatalog.originalCores),
            equippedPrismaticSkinIds = listOf("skin_prism_valkyrie", "skin_prism_phoenix", "skin_laser_p"),
            equippedPrismaticCoreIds = listOf("core_prism_frost", "core_prism_solar", "core_laser_p"),
            equippedMechs = mechs,
            mechId = mechs.firstOrNull().orEmpty(),
            equippedChipSet = if (mechs.isEmpty()) "" else "chip_status",
            wallSkinId = "wall_12",
            activeWallId = "wall_12",
            additionalWallIds = listOf("wall_10", "wall_18", "wall_festival"),
            equipSlots = EquipSlot.entries.associateWith {
                EquipSlotState(it, level = 150, rarity = GearForging.MAX_RARITY, tier = GearForging.MAX_TIER)
            },
            spareGear = EquipSlot.entries.associateWith { mapOf(GearForging.MAX_TIER - 1 to 3) },
            forgeStones = 500,
            // Fifty active days. Six slots each consumed 20 points going from +90 to +100.
            dailyForge = DailyForgeState(
                today = ForgeDay(dayKey = DailyForge.dayKey(nowEpochSec)),
                lifetimeForgePoints = 200,
                forgeBalance = 80,
            ),
            gemPresets = List(3, ::preset),
            gemBag = bag,
            mergeableBagGems = bag.size,
        )
        // Clear historical rewards only. Today's activities and free packs stay available.
        return GemInventory.reconcile(save.copy(
            claimedChapterChests = claimableChapterChests(save).map { (ch, spec) -> "ch${ch}_${spec.threshold}" }.toSet(),
            claimedTaskIds = claimableTasks(save).map { it.id }.toSet(),
        ))
    }

    // Preserve all 90 physical gifts. Reconciliation places identical spares in the bag.
    private fun preset(page: Int): Map<EquipSlot, List<GemItem>> {
        val rows = when (page) {
            0 -> mapOf(
                EquipSlot.HELMET to listOf("hp_pct_dmg", "pct_crit", "pierce", "cd", "crit_rate"),
                EquipSlot.ARMOR to listOf("volley", "ice_frostbite_gem", "thermo_burn_a", "crit_rate_a", "cd_a"),
                EquipSlot.ARMGUARD to listOf("pct_crit_ag", "gun_dmg", "ignore_dr", "deep_freeze", "status_dmg_ag"),
                EquipSlot.GLOVES to listOf("thermo_pct", "extra_cast", "crit_dmg_g", "pierce_g", "out_dmg_g"),
                EquipSlot.PANTS to listOf("instakill", "inf_fire", "pct_crit_p", "laser_dur_p", "out_dmg_p"),
                EquipSlot.BOOTS to listOf("teleport", "laser_pct", "gun_grievous", "cc_ext", "cryo_init_extra"),
            )
            1 -> mapOf(
                EquipSlot.HELMET to listOf("cryo_pierce_h", "ice_dmg_h", "cryo_coeff_h", "laser_cd_h", "crit_rate"),
                EquipSlot.ARMOR to listOf("ice_frostbite_gem", "ice_dmg_a", "cryo_coeff_a", "cc_ext_a", "laser_refract_a"),
                EquipSlot.ARMGUARD to listOf("deep_freeze", "cryo_freeze_ag", "ice_dmg", "cc_ext_ag", "laser_ice_ref_ag"),
                EquipSlot.GLOVES to listOf("extra_cast", "ice_dmg_g", "cryo_coeff_g", "status_dmg_g", "all_pierce_g"),
                EquipSlot.PANTS to listOf("instakill", "cryo_end_boom_p", "ice_dmg_p", "status_dmg", "laser_dur_p"),
                EquipSlot.BOOTS to listOf("teleport", "laser_pct", "cryo_init_extra", "ice_first_cd", "gun_freeze"),
            )
            else -> mapOf(
                EquipSlot.HELMET to listOf("wall_imm_h", "wall_hp_dr_h", "low_wall_invuln", "elite_kill_heal", "cd"),
                EquipSlot.ARMOR to listOf("wall_imm_a", "wall_hp_dr_a", "volley", "cd_a", "crit_rate_a"),
                EquipSlot.ARMGUARD to listOf("wall_imm", "wall_hp_dr_ag", "kill_heal_wall", "gun_stun", "ignore_dr"),
                EquipSlot.GLOVES to listOf("wall_imm_g", "wall_hp_dr_g", "near_wall_dmg_g", "thermo_pct", "boss_dmg_g"),
                EquipSlot.PANTS to listOf("wall_imm_p", "wall_hp_dr_p", "instakill", "inf_fire", "near_wall_dmg_p"),
                EquipSlot.BOOTS to listOf("wall_imm_b", "wall_hp_dr_b", "teleport", "gun_grievous", "cd_b"),
            )
        }
        return rows.mapValues { (slot, keys) ->
            keys.mapIndexed { col, key ->
                StarportCatalog.createGemFromTemplate(StarportCatalog.affixByKey.getValue(key), 7, "full_${page}_${slot.id}_$col", col)
            }
        }
    }
}
