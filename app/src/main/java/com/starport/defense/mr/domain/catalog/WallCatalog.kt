package com.starport.defense.mr.domain.catalog

import androidx.compose.ui.graphics.Color
import com.starport.defense.mr.domain.model.CosmeticCategory
import com.starport.defense.mr.domain.model.CosmeticItem
import com.starport.defense.mr.domain.model.PlayerSaveState

/**
 * Numbering follows WallTable_api, using final_unified.walls for per-rank effects.
 * 20 and 21 keep their historical save keys. No entry 25. The last two source records lack full ranks.
 * Each stable id also names its own model and portrait, independent of combat slots.
 */
internal object WallCatalog {
    private const val STEEL = "wall_titan"
    private const val ICE = "wall_frost"
    private const val FIRE = "wall_magma"
    private const val GOLD = "wall_sunmountain"
    private const val PALACE = "wall_festival"

    val prismaticRequirements = listOf("wall_07", "wall_09", "wall_10")

    const val MAX_STAR_REDUCTION = 50
    private val yellowIds = setOf(STEEL, ICE, FIRE, "wall_01", "wall_02", "wall_03", "wall_04", "wall_05", "wall_06")
    fun isYellow(id: String) = id in yellowIds
    fun durabilityPerStar(id: String) = if (isYellow(id)) 500 else 600

    data class CollectionBonus(val durability: Int, val flatReduction: Int, val unlocked: Int, val maxed: Int)

    private val wallIds by lazy {
        StarportCatalog.activeCosmetics.filter { it.category == CosmeticCategory.WALL }.map { it.id }.toSet()
    }

    /** Count ownership once, regardless of model, slot assignment or any legacy duplicate slots. */
    fun collectionBonus(save: PlayerSaveState): CollectionBonus {
        var durability = 0
        var maxed = 0
        var unlocked = 0
        for (id in wallIds) {
            val star = StarportCatalog.cosmeticStar(save, id).coerceIn(0, 5)
            if (star == 0) continue
            durability += durabilityPerStar(id) * star
            unlocked++
            if (star == 5) maxed++
        }
        return CollectionBonus(durability, MAX_STAR_REDUCTION * maxed, unlocked, maxed)
    }

    private fun wall(
        key: Int, name: String, tint: Long, label: String, description: String,
        rank: (Int) -> String,
    ): CosmeticItem {
        val id = when (key) {
            20 -> PALACE
            21 -> GOLD
            else -> "wall_" + key.toString().padStart(2, '0')
        }
        val prism = key == 20 || key == 21
        val ranks = (1..5).map { "$it★ " + rank(it) }
        return CosmeticItem(
            id = id, category = CosmeticCategory.WALL, name = if (prism) "炫彩·$name" else name,
            assetPath = "art/skins/$id.png", modelId = id, accentColor = Color(tint), bulletColorHex = tint,
            bonusLabel = label, description = description, isPrismatic = prism, generation = if (prism) 0 else 1,
            roleLabel = when { prism -> "炫彩城墙"; isYellow(id) -> "普通城墙 · 黄"; else -> "普通城墙 · 红" },
            starDescriptions = ranks,
            star1Desc = ranks.first(), star3Desc = ranks[2], star5Desc = ranks.last(),
        )
    }

    // The pad trim and shield take the Flux colour of each authored wall.
    val items = listOf(
        wall(1, "磁轨前哨", 0xFF54F8FF, "推铲击退 · 电磁麻痹", "每 40 秒推出锯齿铲，击退前方敌人 100 距离。") { s ->
            "推铲 ${250 + 50 * minOf(s, 3)}%" + if (s >= 4) "，尖刺 ${5 * (s - 2)}% 并麻痹 2 秒" else ""
        },
        wall(2, "引力船坞", 0xFF4AFFD9, "抓夹转移攻墙怪", "每 60 秒抓起正在攻墙的普通怪，随机抛至 Z ${WallTuning.THROW_MIN_Z} 至刷怪端，至少越过其攻墙位置 0.2。") { s ->
            "最多抓起 ${s * 2 + 2} 只普通怪物"
        },
        wall(3, "棱镜阵列", 0xFF55EDFF, "激光扫射 · 路径爆炸", "每 40 秒扫射墙前区域，沿途发生二次爆炸。") { s ->
            "扫射 500% + 爆炸 200%" + when (s) {
                1 -> ""
                2 -> "，麻痹 2 秒"
                3 -> "，麻痹 2 秒，纵向光墙 100%"
                else -> "，麻痹 2 秒，纵横光墙各 100%" + if (s == 5) "，扫射两次" else ""
            }
        },
        wall(4, "反射装甲", 0xFFFF537D, "攻墙反伤 · 穿刺", "每次受击都按玩家攻击力反伤。") { s ->
            "反伤 ${minOf(s, 3) * 30}%" + if (s >= 4) "，${10 * (s - 3)}% 概率追加 100% 伤害，穿透 5" else ""
        },
        wall(5, "脉冲弹台", 0xFF2DFFD3, "弹跳排球 · 击退", "每 50 秒投出排球，每次落地造成 300% 范围伤害并击退。") { s ->
            "每球落地 ${minOf(s, 3)} 次" + (if (s >= 4) "，范围逐跳扩大" else "") + if (s == 5) "，间隔 1 秒再投一次" else ""
        },
        wall(6, "彗星舰队", 0xFFB6FF43, "骑士冲锋 · 毒爆", "每 20 秒派 3 名骑士冲锋。毒爆解锁后每 2 秒最多触发一次。") { s ->
            "沿途伤害 ${30 + 10 * minOf(s, 3)}%" + when (s) {
                4 -> "，毒爆 3 × 100%"
                5 -> "，毒爆 3 × 160%，易伤 10% 持续 5 秒"
                else -> ""
            }
        },
        wall(7, "相位壁垒", 0xFF35FFD0, "护盾 · 魔法屏障", "开局生成防线护盾，冷却 60 秒。高星屏障将沿途敌人推后 300 距离。") { s ->
            "护盾 ${1 + 2 * minOf(s, 3)}%" + when (s) {
                4 -> "，屏障长 300，阻挡 5 秒"
                5 -> "，屏障长 500，阻挡 10 秒"
                else -> ""
            }
        },
        wall(8, "赤焰双翼", 0xFFFF5420, "夹击 · 聚怪 · 爆破", "每 40 秒从两侧向中心夹击。") { s ->
            "夹击 ${30 + 10 * minOf(s, 3)}%" + when (s) {
                4 -> "，砸地 200%，吸附 30%，炸飞 200%"
                5 -> "，砸地 250% 并眩晕，吸附 40%，炸飞 250%"
                else -> ""
            }
        },
        wall(9, "霜龙哨站", 0xFF37DFFF, "龙吼眩晕 · 雪崩", "敌人靠近时龙吼覆盖近半场，首次命中眩晕，冷却 180 秒。") { s ->
            val lv = minOf(s, 3)
            "龙吼 4 × ${60 + 20 * lv}%，眩晕 ${1.5f + .5f * lv} 秒" + when (s) {
                4 -> "，雪崩 300% 并击退"
                5 -> "，雪崩 500% 并击退、冻结 2 秒"
                else -> ""
            }
        },
        wall(10, "地核引擎", 0xFFFF3831, "耐久阈值免伤 · 引燃", "防线耐久每降低 30%，免疫伤害并喷火 5 秒，命中点燃敌人。") { s ->
            "每秒 ${100 + 100 * s}% 火伤"
        },
        wall(11, "双星光栅", 0xFF34F4FF, "交叉光束 · 定身", "敌人进入交叉带后发射 2 秒光束，结束后留下定身沟壑 3 秒。交叉带半宽 ${WallTuning.BEAM_HALF_WIDTH}，冷却 45 秒。") { s ->
            "每 0.4 秒 ${200 + 50 * s}% 能量伤害"
        },
        wall(12, "日冕熔炉", 0xFFFF752B, "聚拢喷射 · 灼烧地面", "从敌人各自的攻墙位置提前触发，优先捕获首领。深控 3 秒后向后甩出，远处目标不回拉。冷却 240 秒，留下 6 处火区持续 3 秒，每秒 100% 伤害。") { s ->
            "提前 ${WallTuning.triggerLead(s)} 触发，落点 Z ${WallTuning.landingZ(s)}，额外点燃 2 秒，每秒 ${40 + s * 10}%"
        },
        wall(13, "冰涡枢纽", 0xFF27FAEA, "吞吐小怪 · 范围冰伤", "每 60 秒吸入前方普通怪再吐向远处，落点半径 250 范围造成冰伤。") { s ->
            "吸入半径 ${when (s) { 1 -> 200; 5 -> 400; else -> 300 }}，冰伤 ${1750 + 250 * s}%"
        },
        wall(14, "幽灵机库", 0xFF53FFD0, "阴兵穿透 · 叠盾", "每 180 秒召唤阴兵，每名穿透 3 次后爆炸，消失时获得最大耐久 1% 的护盾。") { s ->
            val n = 2 + (s + 1) / 2
            "$n 名，接触 ${350 + 50 * s}%，爆炸 ${525 + 75 * s}%，上限 ${2 * n} 层"
        },
        wall(15, "流沙力场", 0xFF21F6DF, "沙丘吸附 · 阻挡", "每 40 秒在敌后生成沙丘，吸附普通怪 5 秒，再形成壁垒阻挡 2 秒后爆炸。") { s ->
            "${if (s >= 4) 2 else 1} 处沙丘，爆炸 ${if (s <= 3) 200 + 200 * s else 500 + 100 * s}%"
        },
        wall(16, "引力缆索", 0xFFFF2454, "红线牵引 · 碰撞", "每 50 秒发射红线，每条连接两名敌人，分离过远时将近敌牵向远敌撞击。") { s ->
            "${3 + (s + 1) / 2} 条红线，每 0.2 秒 ${40 + 20 * s}%，碰撞 ${450 + 50 * s}%"
        },
        wall(17, "谐振塔台", 0xFF00F1F3, "琴音压制 · 减速", "每 60 秒发出一组音波，降低移速 20%。重复命中刷新压制时长，效果不叠加。") { s ->
            val interval = WallTuning.soundInterval(s)
            "${WallTuning.soundCount(s)} 波 × ${300 + 100 * s}%，半径 ${WallTuning.soundRadius(s)}，每 $interval 秒一道，单次压制 $interval 秒，" +
                "攻击 −${15 + 5 * s}%，攻击间隔 +${25 + 5 * s}%" + if (s == 5) "，含精英和首领" else "，仅压制普通怪"
        },
        wall(18, "幻影剧场", 0xFF39FFD6, "鬼影恐惧 · 落幕斩杀",
            "冷却 60 秒，就绪后敌人进入防线前 ${WallTuning.PUPPET_DEPTH} 范围时触发。三道鬼影沿途各造成 ${WallTuning.GHOST_DAMAGE_PERCENT}% 伤害，恐惧使敌人无法移动或攻击，对免控和狂暴目标也有效。落幕造成全场 ${WallTuning.CURTAIN_DAMAGE_PERCENT}% 伤害。") { s ->
            fun value(v: Float) = v.toString().removeSuffix(".0")
            "恐惧 ${value(WallTuning.fearSeconds(s))} 秒，落幕时对血量低于 ${value(WallTuning.puppetExecutePercent(s))}% 的普通怪有 ${WallTuning.EXECUTE_CHANCE_PERCENT}% 概率斩杀"
        },
        wall(19, "孢子禁区", 0xFF72FF7C, "树人诅咒 · 烟雾", "近战攻墙者变成树人 3 秒，无法移动、攻击、被传送或位移。") { s ->
            "冷却 ${195 - 15 * s} 秒" + if (s >= 4) "，解除后爆炸 ${300 * (s - 3)}%" else ""
        },
        wall(20, "星海剧院", 0xFF52F6FF, "舞台聚怪 · 致命救援", "舞台吸引敌人观看 10 秒后结算伤害，冷却 240 秒。每局首次致命受击额外开演一次并回血。") { s ->
            "谢幕 ${1500 + 500 * s}%，救援回复 ${5 * s}%" + if (s >= 3) "，观看时易伤 ${20 * (s - 1)}%" else ""
        },
        wall(21, "恒星之冠", 0xFF64EBFF, "保底护盾 · 全场致盲", "开局献祭当前耐久换 2 倍保底护盾，普通护盾先抵扣。敌人首次进入防线前 ${WallTuning.SUN_DEPTH} 范围时施放一次金顶凝光，造成全场伤害并获得 15% 最大耐久的普通护盾。") { s ->
            "献祭 ${20 * s - 10}%，凝光 ${5500 + 500 * s}%，致盲 ${if (s >= 3) 8 else 6} 秒" +
                if (s >= 3) "，禁锢 ${s - 1} 秒" else ""
        },
        wall(22, "方舟旗舰", 0xFF28D5FF, "蓄能激光 · 易伤", "主炮蓄能后向前方发射激光，命中施加易伤 10 秒，冷却 60 秒。") { s ->
            "每 0.5 秒 ${2500 + 500 * s}% 能量伤害，易伤 ${5 + (s + 1) / 2 * 5}%" + if (s >= 3) "，双侧交叉光束" else ""
        },
        wall(23, "月轨光盾", 0xFF9084FF, "月光扫击 · 格挡", "每 90 秒月光扫过战场，防线获得 1 次格挡。") { s ->
            "月光 ${4500 + 500 * s}%，格挡上限 ${3 + s} 层"
        },
        wall(24, "星穗农场", 0xFF94F183, "麦田减速 · 收穗叠盾", "每 110 秒展开麦田 5 秒，减速 50%，每排可收一穗。麦田消失前挥动镰刀。") { s ->
            "${2 + (s + 1) / 2} 排，每秒 ${400 + 100 * s}%，镰刀 ${2500 + 500 * s}%，每穗护盾 ${1.5f + .5f * s}%，上限 ${listOf(6, 9, 12, 16, 20)[s - 1]}%" +
                if (s >= 3) "，追加气浪扣目标最大生命 1%" else ""
        },
        wall(26, "跃迁星门", 0xFF63FFAC, "月光宝盒 · 免伤传送", "受击首次跌破各耐久阈值时免伤 4 秒，宝盒合拢时将范围内敌人向远处传送。") { s ->
            "阈值 ${if (s == 5) "66% / 33% / 10%" else "66% / 10%"}，传送${when (s) { 1 -> "近"; 2, 3 -> "中"; else -> "远" }}距" +
                if (s >= 3) "，回血 35%" else ""
        },
    )
}
