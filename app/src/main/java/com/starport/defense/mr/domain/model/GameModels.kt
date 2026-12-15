package com.starport.defense.mr.domain.model

import androidx.compose.ui.graphics.Color
import com.starport.defense.mr.ui.theme.AppColors

enum class Faction(val id: String, val displayName: String, val color: Color) {
    SWARM("swarm", "喀嚓虫群", AppColors.factionSwarm),
    SILICA("silica", "晶核硅族", AppColors.factionSilica),
    AEGIS("aegis", "穹顶智械", AppColors.factionAegis),
    VOID("void", "虚空裂隙体", AppColors.factionVoid),
}

enum class ElementType(val id: String, val displayName: String, val color: Color) {
    PHYSICAL("physical", "物理", AppColors.elemPhysical),
    FIRE("fire", "火", AppColors.elemFire),
    ICE("ice", "冰", AppColors.elemIce),
    ELECTRIC("electric", "电", AppColors.elemElectric),
    WIND("wind", "风", AppColors.elemWind),
    ENERGY("energy", "能量", AppColors.elemEnergy),
}

enum class Biome(val id: String, val displayName: String, val mapAsset: String, val ledHex: Long, val ledHex2: Long) {
    SWARM("swarm", "赤砂前哨 · 红岩矿道", "art/maps/swarm.png", 0xFFF59E0B, 0xFFFF6B35),
    SILICA("silica", "晶簇裂谷 · 紫晶栈桥", "art/maps/silica.png", 0xFF7B5CFF, 0xFF4CC9F0),
    AEGIS("aegis", "穹顶残骸 · 星舰跑道", "art/maps/aegis.png", 0xFF3B82F6, 0xFF7DD3FC),
    VOID("void", "虚空边陲 · 黑曜裂隙", "art/maps/void.png", 0xFFF72585, 0xFFA855F7),
}

enum class EnemyTier(val label: String, val sizeMultiplier: Float, val heightMeters: Float) {
    NORMAL("小怪", 1.00f, 0.0585f),
    ELITE("精英", 1.92f, 0.1125f),
    BOSS("BOSS", 2.90f, 0.1695f),
}

enum class MoveLayer {
    GROUND,
    FLYING,
    BURROW,
}

/** Deep controls ignore normal control immunity, shields and enrage. */
enum class ControlType(val label: String, val isDeep: Boolean = false) {
    FREEZE("冻结"),
    DEEP_FREEZE("深冻", isDeep = true),
    PARALYZE("麻痹"),
    STUN("眩晕"),
    KNOCKBACK("击退"),
    PULL("牵引"),
    SLOW("减速"),
    FEAR("恐惧", isDeep = true),
}

data class EnemySpec(
    val id: String,
    val name: String,
    val faction: Faction,
    val tier: EnemyTier,
    val layer: MoveLayer,
    val weaknessLabel: String,
    val weakElements: Set<ElementType>,
    val immuneLabel: String,
    val immuneFire: Boolean = false,
    val immuneFreeze: Boolean = false,
    val immuneParalyze: Boolean = false,
    val immuneStun: Boolean = false,
    val immuneSlow: Boolean = false,
    val immunePhysicalRatio: Float = 0f,     // Soft physical DR (bypassable up to 70% by Armguard ignoreSoftDr!)
    val immuneEnergyRatio: Float = 0f,       // Soft energy DR (bypassable up to 70% by Armguard ignoreSoftDr!)
    val immuneIceRatio: Float = 0f,          // Soft ice DR (bypassable up to 70% by Armguard ignoreSoftDr!)
    val softDrProjectile: Float = 0f,        // Soft projectile DR (50%-90%, bypassable by ignoreSoftDr!)
    val softDrElemental: Float = 0f,         // Soft all-elemental DR (up to 99%, bypassable by ignoreSoftDr!)
    val absoluteImmunePhysical: Boolean = false, // Hard immunity: NEVER skipped by ignoreSoftDr!
    val absoluteImmuneAllElem: Boolean = false,  // Hard immunity: NEVER skipped by ignoreSoftDr (only Broken pierces!)
    val strippableFinalDrStacks: Int = 0,    // Each stack = 20% strippable Final DR (stripped on phase/adds!)
    val evasionChance: Float = 0f,           // Up to 50% projectile/beam evasion (bypassed by AbsoluteHit!)
    val negativeDurReduce: Float = 0f,       // Monster debuff duration reduction (0..0.99)
    val immuneKnockback: Boolean = false,
    val immunePull: Boolean = false,
    val shieldRatio: Float = 0f,
    val frontShieldRatio: Float = 0f,
    val blockCount: Int = 0,
    val rangedStopZ: Float = 0f,
    val deathHealRatio: Float = 0f,
    val splitChildId: String? = null,
    val splitCount: Int = 0,
    val blinkCooldown: Float = 0f,
    val healPerSecRatio: Float = 0f,
    val attackIntervalSec: Float = 1.25f,    // Real Boss intervals: 6.66s..21.73s!
    val attackWindupSec: Float = 0f,         // Real Boss windup telegraph: 0.53s..1.86s (interruptible by hard CC!)
    val wallShieldBreakMul: Float = 1.0f,    // e.g. self-destruct = 2.0× vs wall shields
    val speedFactor: Float = 1.0f,
    val hpFactor: Float = 1.0f,
    val description: String,
    val codexId: String = id,
) {
    val assetPath: String get() = "art/enemies/$id.png"

    fun isImmuneTo(cc: ControlType): Boolean = when (cc) {
        ControlType.FREEZE -> immuneFreeze
        ControlType.DEEP_FREEZE, ControlType.FEAR -> false
        ControlType.PARALYZE -> immuneParalyze
        ControlType.STUN -> immuneStun
        ControlType.KNOCKBACK -> immuneKnockback
        ControlType.PULL -> immunePull
        ControlType.SLOW -> immuneSlow
    }

    val isFullCcImmune: Boolean
        get() = immuneFreeze && immuneParalyze && immuneStun && immuneKnockback && immunePull && immuneSlow

    val isZeroCcImmune: Boolean
        get() = !immuneFreeze && !immuneParalyze && !immuneStun && !immuneKnockback && !immunePull && !immuneSlow

    val ccTierTag: String
        get() = when {
            isFullCcImmune -> "免疫普通控制，可深冻、恐惧"
            isZeroCcImmune -> "✓全可控"
            else -> "◐部分免控"
        }
}

/** Main-route environmental modifiers for stages 11–150. */
enum class StageMutator(
    val id: String,
    val label: String,
    val shortTag: String,
    val counterTip: String,
) {
    FRENZY("frenzy", "狂暴推进", "▲移速+18%", "需极寒冻结 + 传送/秒杀控场流"),
    REGEN_SHIELD("regen_shield", "重装再生盾", "🛡再生护盾", "每 12 秒回复 6% 护盾，146 关起上限 420 万，感电或重伤可阻止回盾。"),
    SWARM_SURGE("swarm_surge", "裂变狂潮", "☣怪潮+15%", "需齐射+穿透/引力飓风眼AOE + 雷杀减CD"),
    FLAME_BASTION("flame_bastion", "烈焰壁垒", "⊘火抗+40%", "建议切换冰/电核心，或星火熔爆弹升至 Lv.31 破火免"),
    FROST_RESIST("frost_resist", "极寒抗性", "⊘冻时-40%", "需控时延长宝石 + 传送/击退救场炮"),
    ELITE_PRESSURE("elite_pressure", "精英压境", "⚔精英生命+15%", "首领增伤对精英也生效，可以搭配暴击和百分比伤害"),
    VAMPIRIC("vampiric", "吸血共生", "🩸攻墙回血", "需重伤(-50%回血) + 多技能百分比爆发 + 防线免疫"),
    AIR_SUPERIORITY("air_superiority", "制空压制", "✈空军+35%血", "必带对空副官 + 天穹雷矛/蜂巢巡航机/裂星光刃束"),
    RAPID_REGEN("rapid_regen", "高速再生", "✚持续回血", "每秒回复最大生命的 0.5%，上限 100 万。重伤使实际回复减半，灼伤不减疗。"),
    DUAL_BOSS("dual_boss", "双王降临", "♛终局双Boss", "必配暴百+齐射穿透+防线免疫+城墙脉冲救场炮"),
}

/** Variable roster and ordered events. Empty boss or elite lists are intentional. */
data class StageSpec(
    val id: Int,
    val name: String,
    val biome: Biome,
    val waves: Int,
    val recommendedPower: Int,
    val minions: List<String>,
    val eliteId: String,
    val bossId: String,
    val weakSummary: String,
    val immuneSummary: String,
    val drops: List<String>,
    val mutators: List<StageMutator> = emptyList(),
    val counterHint: String = "",
    val eliteIds: List<String> = listOf(eliteId).filter { it.isNotBlank() },
    val bossIds: List<String> = listOf(bossId).filter { it.isNotBlank() },
    val minionWeights: List<Int> = emptyList(),
    val chapterName: String = "",
    val stageTag: String = "",
) {
    init {
        require(minions.size in 2..4) { "Stage $id has ${minions.size} ordinary enemy types" }
        require(minionWeights.isEmpty() || (minionWeights.size == minions.size &&
            minionWeights.all { it > 0 } && minionWeights.sum() == 100))
    }

    private val soloMutators = mutators.filterNot { it == StageMutator.SWARM_SURGE }
    fun visibleMutators(mode: SortieMode, coop: Boolean = false) =
        if (!coop && mode == SortieMode.CAMPAIGN) soloMutators else mutators

    val fullLineup: List<String> = minions + eliteIds + bossIds
    val previewId: String get() = bossIds.lastOrNull() ?: eliteIds.lastOrNull() ?: minions.first()
    val factions: List<Faction>
        get() = fullLineup.mapNotNull { id ->
            com.starport.defense.mr.domain.catalog.StarportCatalog.enemyMap[id]?.faction
        }.distinct()
}

data class SkillSpec(
    val id: String,
    val name: String,
    val element: ElementType,
    val baseCooldown: Float,
    val coeffLabel: String,
    val milestones: List<Pair<Int, String>>,
    val description: String,
    val unlockLevel: Int = 1,
    val hitsFlying: Boolean = true,
    val isProjectile: Boolean = false,
    val basePierce: Int = 0,
) {
    val assetPath: String get() = "art/skills/$id.png"
    val targetLayerLabel: String get() = if (hitsFlying) "全空/对空" else "仅限地面"
    val deliveryLabel: String get() = if (isProjectile) "弹道·穿$basePierce" else "非弹道"
}

enum class EquipSlot(val id: String, val displayName: String, val focus: String, val rowIndex: Int) {
    HELMET("helmet", "头盔", "伤百 / 暴百 / 天火百 / 开局选技", 0),
    ARMOR("armor", "衣服", "齐射+1 / 雷矛百 / 新技增伤 / 免疫7次", 1),
    ARMGUARD("armguard", "护臂", "无视减免70% / 暴百 / 深冻30%", 2),
    GLOVES("gloves", "手套", "全穿透+3 / 熔爆百 / 暴百 / 连释概率", 3),
    PANTS("pants", "裤子", "无限火力 / 秒杀 / 飓风百 / 暴百", 4),
    BOOTS("boots", "足具", "传送 / 追踪百 / 满血必暴 / 霜域减CD", 5);

    val assetPath: String get() = "art/equip/$id.png"
}

/** 4-tier weighted probability bands for Gem Drops & Refining (Ultra-Rare chase affixes roll far less often!). */
enum class GemRollTier(val label: String, val weight: Float) {
    NORMAL("常规", 100f),
    ADVANCED("进阶", 28f),
    RARE("稀有", 6.5f),
    ULTRA_RARE("极稀有", 2.5f),
}

data class GemAffixTemplate(
    val key: String,
    val shortLabel: String,
    val fullName: String,
    val slot: EquipSlot,
    val isCore: Boolean,
    val baseValue: Float,
    val unit: String,
    val minRarity: Int = 1,
    val maxRarity: Int = 7,
    val rollTier: GemRollTier = GemRollTier.NORMAL,
    val valuesByRarity: Map<Int, Float> = emptyMap(),
    val secondaryByRarity: Map<Int, Float> = emptyMap(),
    val effectTextByRarity: Map<Int, String> = emptyMap(),
    val shortLabelByRarity: Map<Int, String> = emptyMap(),
) {
    val rollWeight: Float get() = rollTier.weight
}

data class GemItem(
    val uid: String,
    val slot: EquipSlot,
    val colIndex: Int,
    val rarity: Int, // 1..7
    val affixKey: String,
    val shortLabel: String,
    val fullName: String,
    val value: Float,
    val secondaryValue: Float = 0f,
    val rollTier: GemRollTier = GemRollTier.NORMAL,
    val isCore: Boolean = false,
    val locked: Boolean = false,
) {
    // Old saves keep the original label. Only the displayed text changes.
    val displayLabel: String get() = when {
        affixKey.startsWith("status_dmg") -> shortLabel.replace("负面+", "异常增伤+")
        affixKey.startsWith("cc_ext") -> shortLabel.replace("控时+", "负面延长+")
        else -> shortLabel
    }
    val assetPath: String get() = "art/gems/r${rarity.coerceIn(1, 7)}.png"
}

data class EquipSlotState(
    val slot: EquipSlot,
    val level: Int,
    val rarity: Int,
    val tier: Int = 1,
) {
    companion object { const val MAX_RARITY = 7 }

    // Both starter (0) and legacy paid white (1) advance to green (2). Keep the
    // original rarity for stats so neither new nor existing saves change on load.
    val grade: Int get() = rarity.coerceIn(1, MAX_RARITY)
    private val tierSteps: Int get() = (tier - 1).coerceAtLeast(0)
    val atkBonus: Int
        get() {
            val perLevel = 6 + grade * 2
            // Only levels 141–150 grant extra attack. Higher levels retain the accumulated bonus.
            val boostedLevels = (level - 140).coerceIn(0, 10)
            return level * perLevel + boostedLevels * perLevel * 3 / 2 + rarity * 28 + tierSteps * 12
        }
    val hpBonus: Int get() = when (slot) {
        EquipSlot.ARMOR, EquipSlot.PANTS -> level * (32 + grade * 12) + rarity * 60 + tierSteps * 60
        else -> 0
    }
    val upgradeCostGold: Int get() = 240 + level * 160
    val upgradeCostBlueprint: Int get() = if (level == 0) 1 else 1 + level / 10
}

/**
 * Committed (irreversible) gem refine record used to drive the slot-machine rolling reel animation
 * and continuous re-refining inside the Refine modal. The new affix is already saved before animation starts.
 */
data class PendingRefine(
    val presetIndex: Int,
    val slot: EquipSlot,
    val colIndex: Int,
    val oldGem: GemItem,
    val committedGem: GemItem,
    val newAffixKey: String,
    val newShortLabel: String,
    val newFullName: String,
    val newValue: Float,
    val newSecondaryValue: Float = 0f,
    val newRollTier: GemRollTier = GemRollTier.NORMAL,
    val newIsCore: Boolean,
    val stoneCost: Int = 6,
    val rollNonce: Int = 1,
    val rollCount: Int = 1,
    val reelSamples: List<String> = emptyList(),
)

enum class CosmeticCategory(val label: String) {
    COMMANDER("人物皮肤"),
    GUN("枪械皮肤"),
    CORE("核心幻形"),
    MERC("双佣兵副官"),
    MECH("重型机甲"),
    WALL("防线涂装"),
}

enum class CoreTier(val label: String) {
    YELLOW_GEN1("一代黄核"),
    RED_GEN2_PLUS("二代红核"),
    PRISMATIC("炫彩核心"),
}

enum class DraftMode(val offerCount: Int, val pickCount: Int, val label: String) {
    MAINLINE_3_1(3, 1, "三选一"),
    SPECIAL_4_2(4, 2, "四选二"),
}

data class DefenseSkillSpec(
    val unlockLevel: Int,
    val name: String,
    val effect: String,
)

data class MechChipSetSpec(
    val id: String,
    val name: String,
    val set2Desc: String,
    val set4Desc: String,
)

/** Per-skill regular cosmetic slot group: max 4 Regular items per skill (up to 3 skills globally)! */
data class SkillCosmeticSlotGroup(
    val skillId: String,
    val regularIds: List<String> = emptyList(), // Strictly max 4 distinct non-prismatic items for [skillId]
)

data class CosmeticItem(
    val id: String,
    val category: CosmeticCategory,
    val name: String,
    val assetPath: String,
    val bonusLabel: String,
    val accentColor: Color,
    val bulletColorHex: Long = 0xFFF2A93B,
    val coreSkillId: String? = null,
    val coreTier: CoreTier = CoreTier.YELLOW_GEN1,
    val isPrismatic: Boolean = false,
    val generation: Int = 1, // 1=初始, 2..7=进阶, 0=炫彩/默认/纪念
    val grantsInitialSkill: Boolean = false, // 1代初始核心: 开局直接习得绑定技能!
    val grantedEntryPool: List<String> = emptyList(), // 2~7代核心: 开局/习得技能立即免费获得词条池之一!
    val critDmgBonusPerStar: Float = 0f, // 核心暴击伤害加成 (+10%..+50%)
    val elemDmgBonusPerStar: Float = 0f, // 核心元素/系别增伤 (+20%..+125%)
    val skinAtkPerStar: Int = 60,        // 皮肤攻击力加成 (+60/星，4星=+240!)
    val skinSkillName: String = "",      // 皮肤/核心专属技名称（如 波板糖炮 / 冰之纹 / 烈焰枪魂）
    val modelId: String = "",
    val mercBaseAtk: Int = 0,
    val roleLabel: String = "",
    val unlocked: Boolean = false,
    val description: String,
    val star1Desc: String = "",
    val star3Desc: String = "",
    val star5Desc: String = "",
    /** Full per-star display strings where data includes even ranks. */
    val starDescriptions: List<String> = emptyList(),
)

data class WallMechanismSpec(
    val id: String,
    val name: String,
    val unlockWallLevel: Int,
    val maxLevel: Int = 10,
    val summary: String,
)

data class ChapterStarChestSpec(
    val threshold: Int, // 5, 10, 15
    val title: String,
    val gold: Int,
    val diamonds: Int,
    val manuals: Int,
    val blueprints: Int,
    val wallMaterials: Int,
    val potions: Int,
    val brilliantKeys: Int,
    val guaranteedGemRarity: Int, // 0 = none, 4 = epic, 5 = legendary
)

data class BattleModeConfig(
    val mode: SortieMode = SortieMode.CAMPAIGN,
    val trialElement: ElementType? = null,
    val mazeRelicAtkBonus: Float = 0f,
    val startingHpRatio: Float = 1f,
    val draftMode: DraftMode = DraftMode.MAINLINE_3_1,
)

data class GachaBanner(
    val id: String,
    val name: String,
    val subtitle: String,
    val chestAsset: String,
    val singleCost: Int,
    val tenCost: Int,
    val accent: Color,
    val desc: String,
)

data class GachaPullResult(
    val name: String,
    val rarity: Int,
    val assetPath: String,
    val detail: String,
)

data class TaskItem(
    val id: String,
    val title: String,
    val category: String, // 日常 / 成就
    val progress: Int,
    val target: Int,
    val rewardLabel: String,
    val rewardGold: Int,
    val rewardDiamond: Int,
    val claimed: Boolean = false,
)

data class FogMazeNode(
    val id: String,
    val layer: Int,
    val label: String,
    val kind: String, // start / elite / relic / heal / shop / boss
    val desc: String,
    val nextIds: List<String>,
)

enum class ConsoleTab(val index: Int, val label: String, val badgeHint: String) {
    SORTIE(0, "出征", "主线与挑战"),
    ARMORY(1, "宝石装备", "6×5矩阵"),
    ARSENAL(2, "技能防线", "14基础技能+城墙"),
    VANGUARD(3, "外观佣兵", "科幻步枪+机甲"),
    SUPPLY(4, "补给图鉴", "宝箱+24异星"),
    NETWORK(5, "荣誉演练", "150关成就+AI协防"),
}

enum class SortieMode(val index: Int, val label: String) {
    CAMPAIGN(0, "主线防线"),
    ELITE(1, "主线精英"),
    FOG_MAZE(2, "雾境迷宫"),
    TRIAL(3, "元素试炼"),
    ENDLESS(4, "无尽与终末"),
    RESCUE(5, "环球救援");

    val supportsPractice: Boolean get() = this == TRIAL || this == FOG_MAZE || this == ENDLESS
}

enum class AppMode {
    LOBBY,
    BATTLE,
    COOP_BATTLE,
}

enum class BattleOverlay {
    NONE,
    DRAFT,
    AIRDROP,
    PAUSED,
    RETREAT_CONFIRM,
    RESULT,
}

enum class PreviewKind {
    SPLIT_CONE,
    ICE_DOME,
    FIRE_ARC,
    SKY_LOCK,
    CRAWLER_LANE,
    VORTEX_PULL,
    WIDE_BLADE,
}

data class DraftOption(
    val id: String,
    val skillId: String,
    val title: String,
    val tag: String,
    val color: Color,
    val colorHex: Long,
    val description: String,
    val previewKind: PreviewKind,
    val previewLabel: String,
    val isEvolution: Boolean = false,
    val isNewLearn: Boolean = false,
)

data class CoopRoomState(
    val roomCode: String,
    val difficulty: Int,
    val isHost: Boolean,
    val hostName: String,
    val hostPower: Int,
    val hostReady: Boolean,
    val guestName: String,
    val guestPower: Int,
    val guestReady: Boolean,
    val statusText: String,
)

data class LeaderboardEntry(
    val rank: Int,
    val nickname: String,
    val scoreLabel: String,
    val power: Int,
    val isMe: Boolean = false,
)

data class CombatBonuses(
    val atkFlat: Int = 66,
    val gunAtkFlat: Int = 0,               // 枪械攻击力: ONLY buffs Gun (even after elemental bullet conversion!)
    val physicalSkillAtkFlat: Int = 0,     // 物理系固定攻击，用于物理技能和未转属性的子弹
    val atkPct: Float = 0f,
    val gunResearchBonus: Float = 0f,      // Zone A: 研发增伤 (up to 2.05f = 205%!)
    val gunDmgBonus: Float = 0f,           // Zone B: 宝石/局外枪械增伤
    val finalDmgBonus: Float = 0f,         // 独立「最终伤害」乘区
    val ignoreSoftDr: Float = 0f,          // 护臂 · 概率无视普通减伤，不穿透绝对免疫
    val critRate: Float = 0.10f,
    val critDmg: Float = 1.25f,            // STRICT Rule 2: base crit damage multiplier = 125% (1.25×)!
    val pctHpGeneric: Float = 0.0f,        // L1 头盔伤百，攻击上限取词条附加值
    val pctHpCrit: Float = 0.0f,           // L1 暴百 (stacks across 头/臂/手/裤 up to 32%, exact 4.5×/5.0× ATK cap!)
    val pctHpCritAtkCapMul: Float = 5.0f,  // L1 暴百攻顶: 绝世 450% (4.5f) / 至尊 500% (5.0f) from final_unified.json!
    val pctHpBurn: Float = 0.0f,           // 百燃
    val instantKillChance: Float = 0.0f,      // 秒杀概率 (黄1%/红2%/至尊3%, 对精英/首领无效)
    val instantKillAtkCapMul: Float = 2_500f, // 秒杀伤害上限倍数 (黄2500× / 红5000× / 至尊10000× 攻击力)
    val teleportChance: Float = 0.0f,         // 足具传送 (黄2%/红3%/至尊4%, 对精英/首领无效)
    val extraVolley: Int = 0,              // 衣服齐射+1 (strictly 0..1 -> max 3×4!)
    val extraPierce: Int = 0,              // 枪械穿透+N
    val allSkillPierce: Int = 0,           // 裤子/手套全穿透技能穿透 +N
    val infiniteFirepower: Boolean = false,// 裤子「无限火力」: every 120 shots -> 7s 2× fire rate & bypass 30-rd clip!
    val cdReduction: Float = 0.0f,
    val wallGemCdReduction: Float = 0f,
    val killCdReduce: Float = 0.0f,        // 杀怪减CD
    val ccDurationBonus: Float = 0.0f,     // 负面状态延长 (+50% max per slot)
    val extraFreeRefresh: Int = 0,         // 局内额外刷新次数
    val fireDmgBonus: Float = 0.0f,
    val iceDmgBonus: Float = 0.0f,
    val electricDmgBonus: Float = 0.0f,
    val windDmgBonus: Float = 0.0f,
    val energyDmgBonus: Float = 0.0f,
    val fullHpDmgBonus: Float = 0.0f,      // 80%+血量增伤
    val statusDmgBonus: Float = 0.0f,      // 异常状态增伤
    val shieldBreakBonus: Float = 0.0f,    // 破盾额外伤害
    val critHealWall: Float = 0.0f,        // 暴击回血
    val wallMaxHp: Int = 1200,
    val wallDamageReduce: Float = 0.0f,    // Step 5 百分比减伤
    val flatWallDr: Int = 0,               // Step 5 固定点数减伤 (基地防线Lv.18 -7 + 宝石 -14×N)
    val defenseSkillLevel: Int = 0,        // 基地防线被动等级 (Lv.9..108, unlocks all 12 defense passives!)
    val wallBlocks: Int = 0,               // 总防线免疫次数 (6部位最多 6×7 = 42 次 + 城墙机制)
    val wallBlocks70: Int = 0,             // 头/衣/裤/臂/手免疫次数 (反击 70% ATK)
    val wallBlocks60: Int = 0,             // 足具免疫次数 (反击 60% ATK)
    val wallShieldLv: Int = 0,
    val wallRepairLv: Int = 0,
    val wallThornsLv: Int = 0,
    val wallRepulsorLv: Int = 0,
    val hasShieldGrid: Boolean = false,
    val hasAutoRepair: Boolean = false,
    val hasThorns: Boolean = false,
    val xpBonus: Float = 0.0f,
    val bossDmgBonus: Float = 0.0f,
    // These IDs are effect sources for the simulation, never the models shown by the scene.
    val startCoreSkill: String = "thermo",
    val commanderSkinId: String = "cmd_dawn",
    val commanderSkinStar: Int = 1,
    val gunSkinId: String = "gun_amber",
    val gunSkinStar: Int = 1,
    val coreSkinId: String = "core_thermo",
    val coreTier: CoreTier = CoreTier.YELLOW_GEN1,
    val coreStar: Int = 1,
    val coreStarDmgBonus: Float = -0.20f,  // Rule 4 exact yellow/red/prismatic star multiplier!
    val prismaticDraftWeightBonus: Float = 0f, // Rule 4 prismatic core +10%..+50% draft weight!
    val prismaticCoreSkillId: String? = null,
    val equippedCoreGroups: List<SkillCosmeticSlotGroup> = emptyList(), // Strictly <= 3 skills × <= 4 regular cores
    val equippedPrismaticCoreIds: List<String> = emptyList(),           // Independent 1 Prismatic Core slot holding up to 3 prismatic cores!
    val equippedSkinGroups: List<SkillCosmeticSlotGroup> = emptyList(), // Strictly <= 3 skills × <= 4 regular skins
    val perSkillCoreDmgBonus: Map<String, Float> = emptyMap(),          // Aggregated core damage bonus per bound skillId
    val perSkillSkinDmgBonus: Map<String, Float> = emptyMap(),          // Aggregated skin damage bonus per bound skillId
    val initialLearnedSkillsFromCores: List<String> = emptyList(),      // Gen 1 initial cores: battle starts with these skills ALREADY learned!
    val coreGrantedEntriesBySkill: Map<String, List<List<String>>> = emptyMap(), // Gen 2-7 cores: immediate free upgrade card from each pool!
    val prismaticCoreWeights: Map<String, Float> = emptyMap(),          // Up to 3 independent prismatic cores' +10%..+50% draft weight!
    val prismaticFinalDamageBySkill: Map<String, Float> = emptyMap(),
    val prismaticCoreGuarantees: Set<String> = emptySet(),              // 5★ equipped prismatic cores guaranteed on opening draft!
    val equippedRegularSkinIds: Set<String> = emptySet(),               // All active regular and commemorative skins across the 3 regular skin slots!
    val equippedPrismaticSkinIds: Set<String> = emptySet(),             // Independent 1 Prismatic Skin slot holding up to 3 prismatic skins!
    val equippedSkinStars: Map<String, Int> = emptyMap(),               // Exact 1..5★ level of every equipped skin for live combat scaling!
    val equippedCoreStars: Map<String, Int> = emptyMap(),
    val coreBonusCritDmg: Float = 0f,                                   // Aggregated crit dmg from equipped cores (+10%..+50% per core)
    val wallSkinId: String = "wall_titan",
    // Older scripted battles supplied a single wall ID and assumed three stars.
    val wallSkinStar: Int = 3,
    /** null = legacy single wall. An empty map explicitly means no active walls. */
    val activeWallStars: Map<String, Int>? = null,
    val mercLeftId: String = "merc_iron",
    val mercRightId: String = "merc_layla",
    val mercCodexAtk: Int = 0,             // Mercenary attacks only.
    val mechId: String = "mech_titan",
    val equippedMechs: List<String> = listOf("mech_titan"), // Rule 9: up to 3 mechs, max 1 prismatic!
    val equippedChipSet: String = "chip_status",            // Rule 9: real 2pc/4pc chip effects!
    val bulletColorHex: Long = 0xFFF2A93B,
    val gearLevelResonanceTier: Int = 0,
    val gearRarityResonanceTier: Int = 0,
    val skinCollectionAtk: Int = 0,
    val gunCollectionDmgBonus: Float = 0f, // Zone A: global cumulative gun-skin collection bonus!
    val openingDraft: Boolean = false,     // Helmet core gem: 开局立刻选技!
    val deepFreezeChance: Float = 0f,      // Armguard core gem: 30% 无视冻结抗性深度冻结!
    val iceFirstHitCdRefund: Float = 0f,   // Boots core gem: 冰暴首次命中立减CD (50%-80%)!
    val pctHpWind: Float = 0f,             // 风百 · 对燃烧目标附加最大生命值伤害，持续 3 秒
    val pctHpElecBurn: Float = 0f,         // 电百 · 按最大生命值快照分 5 秒结算
    val pctHpAirstrike: Float = 0f,        // 空百 · 对感电目标造成最大生命值伤害
    val pctHpThermo: Float = 0f,           // 温百 · 燃烧时按最大生命值追加伤害
    val pctHpLaser: Float = 0f,            // 激光百 · 照射冻伤目标时降低生命上限
    val pctHpBlade: Float = 0f,            // L2 月牙斩百
    val pctHpOrb: Float = 0f,              // L2 弹跳球百
    val pctHpCrawler: Float = 0f,          // L2 碾压车百
    // Authentic base-game non-seasonal gems from final_unified.json -> gems
    val first5WaveDmgBonus: Float = 0f,
    val lowWallHpDmgBonus: Float = 0f,
    val nearWall400DmgBonus: Float = 0f,
    val allExplosionDmgBonus: Float = 0f,
    val outputDmgBonus: Float = 0f,
    val outputFluctMax: Float = 0f,
    val physDmgBonus: Float = 0f,
    val skillSpeedBonus: Float = 0f,
    val levelUpHealWallPct: Float = 0f,
    val killHealWallFlat: Float = 0f,
    val eliteBossKillHealPct: Float = 0f,
    val lowWall25InvulnSec: Float = 0f,
    val ammoSaveChance: Float = 0f,
    val perSkillLearnedDmg: Float = 0f,
    val extraCastChance: Float = 0f,
    val fullHpGuaranteedCrit: Boolean = false,
    val gunStunChance: Float = 0f,
    val gunFreezeChance: Float = 0f,
    val gunGrievousChance: Float = 0f,
    val gunCoeffBonus: Float = 0f,
    val cryoStartExtra: Int = 0,
    val perSkillGemDmgBonus: Map<String, Float> = emptyMap(),
    val perSkillGemPierceBonus: Map<String, Int> = emptyMap(),
    val perSkillGemCdBonus: Map<String, Float> = emptyMap(),
    val perSkillGemDurBonus: Map<String, Float> = emptyMap(),
    val perSkillGemRadiusBonus: Map<String, Float> = emptyMap(),
    val perSkillGemKbBonus: Map<String, Float> = emptyMap(),
    val defLossCrawlerPct: Float = 0f,
    val defLoss20CrawlerCount: Int = 0,     // 衣服: 防线每损失20%血量释放4..7辆铁壁碾压车
    val defLossAirstrikePct: Float = 0f,
    val barrageDropCritBonus: Float = 0f,   // 头盔: 星舰天火雨单轮每弹暴击+4..10%
    val orbKillFieldSec: Float = 0f,        // 头盔: 雷霆弹跳球杀怪生成1..3s电磁场
    val thermoWallBounces: Int = 0,         // 头盔: 星火熔爆弹碰壁弹射+1..3
    val beamStunChance: Float = 0f,         // 衣服: 裂星光刃束10..30%附1s眩晕
    val crawlerExtraSlowSec: Float = 0f,    // 衣服: 铁壁碾压车减速+1..3s
    val iceGemFrostbiteStacks: Int = 0,     // 衣服: 冰系技能附带2..6层冻伤
    val iceGemFrostbiteDmgMul: Float = 0f,  // 衣服: 冻伤基础伤害倍率 2/3/5
    val orbIgniteSec: Float = 0f,           // 衣服: 雷霆弹跳球引燃1..3s
    val droneWallBounceDmgPct: Float = 0f,  // 护臂: 蜂巢巡航机碰壁增伤2..8%
    val beamIceRefractChance: Float = 0f,   // 护臂: 裂星光刃束命中冰冻怪5..25%折射
    val laserIceRefractChance: Float = 0f,  // 护臂: 天眼追踪束命中冰冻怪20..100%折射
    val cryoExtraFreezeSec: Float = 0f,     // 护臂: 霜陨液氮锥冻结+0.4..1s
    val thermoReboundEnabled: Boolean = false, // 护臂: 星火熔爆弹命中弹射1枚强化弹
    val arcSpawnOrbJumps: Int = 0,          // 手套: 天穹雷矛命中释放4..8跳弹跳球
    val arcExtraParaSec: Float = 0f,        // 手套: 天穹雷矛麻痹+0.4..1s
    val windStatusDamage: Float = 0f,
    val windMiniDamage: Float = 0f,
    val windSpawnBladeChance: Float = 0f,   // 手套: 引力飓风眼命中10..25%放2次月牙斩
    val bladeIceShardPct: Float = 0f,       // 裤子: 月牙斩命中冰冻怪飞溅4枚10..25%碎霜锥+冻0.5s
    val cryoEndBoomChance: Float = 0f,      // 裤子: 液氮锥结束25..100%冰爆冻1s
    val thermoKillSparkChance: Float = 0f,  // 裤子: 熔爆弹击杀25..100%生成火花
    val bladeGrievousPct: Float = 0f,       // 裤子: 月牙斩可叠加重伤3..8%×5层 10s
    val gunPierceDmgDelta: Float = 0f,
    val gunVolleyDmgDelta: Float = 0f,
    val infiniteFirepowerSec: Float = 7.0f,
    val arcKillAllCdReduce: Float = 0f,
    val gunResearchLevel: Int = 1,
    val playerPower: Int = 0,
    // One entry per slot-specific affix. Keep exact rolls for effects triggered during battle.
    val equippedGems: Map<String, GemItem> = emptyMap(),
) {
    fun gemValue(key: String): Float = equippedGems[key]?.value ?: 0f
    fun gemSecondary(key: String): Float = equippedGems[key]?.secondaryValue ?: 0f

    // Older combat snapshots may contain only the aggregate proc chance. An explicit zero
    // on an equipped gem must still disable its effect instead of restoring the default.
    fun gemSecondary(key: String, fallback: Float): Float =
        equippedGems[key]?.secondaryValue?.takeIf { it.isFinite() } ?: fallback

    val pctHpGenericAtkCapMul: Float get() = gemSecondary("hp_pct_dmg", 3f).coerceAtLeast(0f)
}

data class PlayerSaveState(
    val nickname: String = "新兵先锋-01",
    val commanderLevel: Int = 1,
    val userId: String = "guest-rookie-001",
    val authToken: String = "",
    val serverUrl: String = "http://127.0.0.1:8787",
    val saveVersion: Int = 1,
    val stamina: Int = 60,
    val maxStamina: Int = 60,
    val lastStaminaEpochSec: Long = 0L,
    val staminaBuyLeft: Int = 2,
    val gold: Int = 500,
    val diamonds: Int = 540,
    val potions: Int = 0,
    val blueprints: Int = 0,
    val manuals: Int = 0,
    val wallMaterials: Int = 0,
    val supplyKeys: Int = 1,
    val brilliantKeys: Int = 0,
    val mergeableBagGems: Int = 0,
    val gemBag: List<GemItem> = emptyList(),
    val wallLevel: Int = 0,
    val wallTechs: Set<String> = emptySet(),
    val wallMechLevels: Map<String, Int> = emptyMap(),
    // Appearance drives rendering only. The first active ID keeps old single-wall saves readable.
    val wallSkinId: String = "wall_titan",
    val activeWallId: String = "wall_titan",
    val additionalWallIds: List<String> = emptyList(),
    val stageStars: Map<Int, Int> = emptyMap(),
    val claimedFirstClearStages: Set<Int> = emptySet(),
    val claimedChapterChests: Set<String> = emptySet(),
    val claimedMilestoneChests: Set<Int> = emptySet(),
    val selectedStageId: Int = 1,
    val activePreset: Int = 0,
    val skillLevels: Map<String, Int> = emptyMap(),
    val skillFragments: Map<String, Int> = emptyMap(),
    val equipSlots: Map<EquipSlot, EquipSlotState> = emptyMap(),
    val gemPresets: List<Map<EquipSlot, List<GemItem>>> = emptyList(),
    val commanderSkinId: String = "cmd_dawn",
    val gunSkinId: String = "gun_amber",
    val coreSkinId: String = "core_thermo", // Empty when the player has no visible core.
    val equippedCoreGroups: List<SkillCosmeticSlotGroup> = listOf(SkillCosmeticSlotGroup("thermo", listOf("core_thermo"))),
    val equippedPrismaticCoreIds: List<String> = emptyList(), // Standalone Prismatic Core slot: holds up to 3 prismatic cores!
    val equippedSkinGroups: List<SkillCosmeticSlotGroup> = listOf(SkillCosmeticSlotGroup("gun", listOf("cmd_dawn"))),
    val equippedPrismaticSkinIds: List<String> = emptyList(), // Standalone Prismatic Skin slot: holds up to 3 prismatic skins!
    val mercLeftId: String = "merc_iron",
    val mercRightId: String = "merc_layla",
    val mechId: String = "mech_titan",
    val equippedMechs: List<String> = listOf("mech_titan"),
    val equippedChipSet: String = "chip_status",
    val mercAdvanceLevels: Map<String, Int> = emptyMap(),
    val gunResearchLevel: Int = 1,
    val cosmeticStars: Map<String, Int> = emptyMap(),
    val cosmeticShards: Map<String, Int> = emptyMap(),
    val pityLegendary: Int = 0,
    val pityMythic: Int = 0,
    val chestPity: Map<String, Pair<Int, Int>> = emptyMap(),
    val patrolStartEpochSec: Long = 0L,
    val patrolClaimedCycleSec: Int = 0, // Credited seconds in the current 12-hour patrol cycle.
    val quickPatrolLeft: Int = 3,
    val claimedCodexIds: Set<String> = emptySet(),
    val encounteredEnemyIds: Set<String> = emptySet(),
    val claimedTaskIds: Set<String> = emptySet(),
    val battlesPlayed: Int = 0,
    val chestsOpened: Int = 0,
    val skinDrawProgress: Int = 0,
    val mercChoiceShards: Int = 0,
    val totalKills: Int = 0,
    val endlessBestWave: Int = 0,
    val eliteRunsLeft: Int = 3,
    val trialRunsLeft: Int = 3,
    val mazeCoins: Int = 120,
    val mazeHpRatio: Float = 1.0f,
    val mazeRelicAtkBonus: Float = 0f,
    val mazeClearedNodes: Set<String> = setOf("start"),
    val safeMergeSkipLocked: Boolean = true,
    val refineCoreGuard: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val bgmEnabled: Boolean = true,
    val sfxEnabled: Boolean = true,
    val bgmVolume: Float = 0.55f,
    val sfxVolume: Float = 0.85f,
    val passthroughEnabled: Boolean = true,
    val tableTransformLocked: Boolean = false,
    val tableScale: Float = 0.85f, // 0.70 / 0.85 / 1.00 / 1.18
    val tableHeightOffsetM: Float = 0.0f, // fine vertical nudge relative to eye-0.34m (-0.45..+0.55m)
    val dailyForge: DailyForgeState = DailyForgeState(),
    val forgeStones: Int = 0,
    val spareGear: Map<EquipSlot, Map<Int, Int>> = emptyMap(), // slot → tier → unequipped count
    val rescueCleared: Set<Int> = emptySet(),
    val eliteClearedStages: Set<Int> = emptySet(),
    val freePackDays: Map<FreePack, Long> = emptyMap(), // Actual local business day of each successful claim.
    // Old saves received the starter collection even if a particular ID wasn't serialized.
    val starterCollectionGranted: Boolean = true,
    // A free outfit must not revoke the collection bonus if Dawn was already earned.
    val rookieDawnGift: Boolean = false,
    val cosmeticCopies: Map<String, Int> = emptyMap(),
    val universalStarCores: Int = 0,
    val redCrystals: Int = 0,
    val treasureTickets: Int = 0,
    val treasurePity: Int = 0,
    val mazeEliteTier: Int = 0, // 0 also covers existing saves without an elite tier receipt.
)

// Live read-only battle HUD snapshot emitted at ~15Hz (3D ECS reads live entities at 72–90Hz directly!)
data class ActiveSkillSlotHud(
    val skillId: String,
    val name: String,
    val color: Color,
    val cooldownLeft: Float,
    val level: Int,
    val maxCooldown: Float = 4f,
)

data class BattleResultSummary(
    val victory: Boolean,
    val stageName: String,
    val isCoop: Boolean,
    val stars: Int,
    val hpPercent: Int,
    val kills: Int,
    val durationSec: Int,
    val reachedWave: Int,
    val maxWaves: Int,
    val dpsBreakdown: List<Pair<String, Float>>,
    val rewardGold: Int,
    val rewardDiamonds: Int,
    val rewardPotions: Int,
    val rewardGems: Int,
    val serverValidated: Boolean,
    val diagnosis: String = "",
)

data class WallImpactHud(
    val hpLoss: Float,
    val shieldLoss: Float,
    val immunitiesUsed: Int,
    val protection: String,
)

data class BattleHudSnapshot(
    val running: Boolean = false,
    val isCoop: Boolean = false,
    val paused: Boolean = false,
    val stageId: Int = 7,
    val stageName: String = "第 7 关 · 晶簇裂谷",
    val biome: Biome = Biome.SILICA,
    val wave: Int = 1,
    val maxWaves: Int = 20,
    val activeEnemyCount: Int = 0,
    val totalRunMonsters: Int = 1_000,
    val totalSpawnedMonsters: Int = 0,
    val waveTotalSpawn: Int = 3,
    val waveSpawned: Int = 0,
    val queuedMinions: Int = 0,
    val nextWaveCountdown: Int = 0,
    val hp: Float = 5200f,
    val maxHp: Float = 5200f,
    val shieldHp: Float = 0f,
    val guaranteedShieldHp: Float = 0f,
    val wallInvincibleSec: Float = 0f,
    val engineerRepairSec: Int = 0,
    val wallCooldowns: List<WallCooldownHud> = emptyList(),
    val infiniteFirepowerSec: Float = 0f,
    val draftMode: DraftMode = DraftMode.MAINLINE_3_1,
    val draftPicksLeft: Int = 1,
    val allyHp: Float = 5200f,
    val allyMaxHp: Float = 5200f,
    val allyAiTakeover: Boolean = false,
    val allyReconnectSec: Int = 54,
    val level: Int = 1,
    val xp: Float = 0f,
    val xpNeed: Float = 48f,
    val kills: Int = 0,
    val speedMultiplier: Int = 1,
    val mechCharge: Float = 45f,
    val mechActiveSec: Float = 0f,
    val mechName: String = "赤焰泰坦",
    val activeBossName: String? = null,
    val activeBossHpRatio: Float = 0f,
    val bossEnraged: Boolean = false,
    val bossEnrageSecLeft: Int = 0,
    val elapsedSec: Int = 0,
    val nextMilestoneLabel: String = "",
    val skillSlots: List<ActiveSkillSlotHud> = emptyList(),
    val selectedAffixes: List<String> = emptyList(),
    val overlay: BattleOverlay = BattleOverlay.NONE,
    val draftOptions: List<DraftOption> = emptyList(),
    val hoverDraftIndex: Int = 1,
    val freeRefreshLeft: Int = 2,
    val coopDraftCountdownSec: Int = 10,
    val airdropRewards: List<DraftOption> = emptyList(),
    val activeSupplyPodReady: Boolean = false,
    val activeSupplyPodLabel: String = "",
    val wallBlocksLeft: Int = 0,
    val wallImpact: WallImpactHud? = null,
    val gunBurst: Int = 1,
    val gunVolley: Int = 1,
    val gunPierce: Int = 1,
    val gunAmmo: Int = 30,
    val gunMagCapacity: Int = 30,
    val gunReloadLeft: Float = 0f,
    val gunReloadDuration: Float = 1.8f,
    val gunElement: ElementType = ElementType.PHYSICAL,
    val gunBulletPathLabel: String = "",
    val result: BattleResultSummary? = null,
    val rttMs: Int = 24,
    val threats: List<ThreatHud> = emptyList(),
)
