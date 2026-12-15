package com.starport.defense.mr.domain.catalog

import androidx.compose.ui.graphics.Color
import com.starport.defense.mr.domain.model.CoreTier
import com.starport.defense.mr.domain.model.CosmeticCategory
import com.starport.defense.mr.domain.model.CosmeticItem

/** The fifth barrage skin is charged by real bomb hits, independent of cast timers. */
internal object CoralMark {
    const val ID = "skin_star_barrage_g5"
    const val LIMIT = 10
    const val RADIUS = .49f
    const val TINT = 0xFFFF995F
    fun layers(star: Int) = if (star == 5) 2 else 1
    fun vulnerability(star: Int) = (7 + star) / 200f
    fun multiplier(star: Int) = 25 + star * 5

    fun starText(star: Int): String {
        val pct = if (star % 2 == 1) "${(7 + star) / 2}" else "${(7 + star) / 2}.5"
        val extra = if (star == 5) "，波及目标易伤30%持续10秒" else ""
        return "${star}★ 攻击+${60 * star} · 每次命中+${layers(star)}层，每层易伤$pct%，爆炸${multiplier(star) * 100}%$extra"
    }
}

/** Permanent expedition themes. Keep IDs in sync with scripts/expedition_themes.json. */
internal object StarportExpeditionCatalog {
    enum class Pulse(val label: String) {
        EMBER("点燃2秒"), STUN("眩晕1秒"), FREEZE("冻结1.2秒"), SHOCK("麻痹1秒"),
        PUSH("击退"), SLOW("减速2秒"), LINK("连锁闪光"), CROSS("十字光束"),
        NOVA("焰浪"), MARK("易伤12%持续3秒"), PULL("牵引"), SLASH("三重斩光"),
    }

    data class Theme(
        val key: String, val skill: String, val gen: Int, val title: String, val tint: Long,
        val action: String, val interval: Int, val pulse: Pulse, val power: Float, val limit: Int,
        val entries: List<String>, val hasCore: Boolean = true,
    ) {
        val skinId = "skin_$key"
        val generationLabel = if (gen == 0) "纪念" else "${gen}代"
        val trigger = when {
            interval < 0 -> "每${-interval}秒后首次施放"
            skill == "gun" -> "主武器每${interval}次齐射"
            interval == 1 -> "每次施放"
            else -> "每施放${interval}次"
        }

        fun skinText(star: Int) = if (skinId == CoralMark.ID) CoralMark.starText(star)
            else "${star}★ 攻击+${60 * star} · $action 威力${100 + 20 * (star - 1)}%"
        fun coreText(star: Int) = "${star}★ 技能伤害+${(star - 1) * 20}% · 暴伤+${star * 10}%" +
            if (skill != "gun") " · 系别+${star * 20}%" else ""
    }

    val themes = listOf(
        Theme("thermo_g5", "thermo", 5, "星焰秘典", 0xFFFF854B, "残焰印记", 1, Pulse.EMBER, 0.75f, 3, listOf("震波强推", "双发熔爆")),
        Theme("thermo_g6", "thermo", 6, "日冕行者", 0xFFFFDA69, "三曜震荡", 5, Pulse.STUN, 3.1f, 5, listOf("炽核爆裂", "高能助燃剂")),
        Theme("cryo_g5", "cryo", 5, "云霞织霜", 0xFF80F7FF, "紫霞凝结", 11, Pulse.FREEZE, 5.0f, 8, listOf("深寒聚压", "凝霜急冻", "双发液氮")),
        Theme("arc_g5", "arc", 5, "千瞳夜巡", 0xFFDE83FF, "夜巡电网", 9, Pulse.SHOCK, 4.3f, 6, listOf("天雷蓄压", "雷芒六裂")),
        Theme("crawler_g5", "crawler", 5, "极光驰手", 0xFFBDFF68, "极光冲锋", 5, Pulse.PUSH, 3.5f, 5, listOf("破甲撞击", "重装撞角")),
        Theme("crawler_g6", "crawler", 6, "苍穹重卫", 0xFF5FCDFF, "引力锚", 4, Pulse.SLOW, 3.0f, 6, listOf("涡轮冲锋", "重装撞角", "双车出阵")),
        Theme("antimatter_g5", "antimatter", 5, "幽海星术", 0xFF57FFD2, "深海连锁", 1, Pulse.LINK, 0.85f, 3, listOf("横扫光刃")),
        Theme("orbital_laser_g5", "orbital_laser", 5, "金翎蜂航", 0xFFFFF984, "蜂群十字光", 5, Pulse.CROSS, 3.8f, 6, listOf("天眼增压", "定点聚能")),
        Theme("zero_field_g5", "zero_field", 5, "春日花信", 0xFFCDF6A2, "落花霜影", 3, Pulse.FREEZE, 2.0f, 4, listOf("寒潮延续", "霜域深寒")),
        Theme("quantum_orb_g5", "quantum_orb", 5, "星环共鸣", 0xFF61FFFF, "星环回响", 10, Pulse.SHOCK, 4.8f, 7, listOf("雷球蓄能")),
        Theme("singularity_g5", "singularity", 5, "流火灵狐", 0xFF80FFDB, "狐焰漩涡", 5, Pulse.NOVA, 3.4f, 6, listOf("风域扩展")),
        Theme("singularity_g6", "singularity", 6, "赤网逐风", 0xFFF5AE56, "红网缚风", 4, Pulse.SLOW, 2.7f, 6, listOf("狂风增压", "风域扩展")),
        Theme("star_barrage_g5", "star_barrage", 5, "珊瑚假期", CoralMark.TINT, "珊瑚标记", 1, Pulse.MARK, CoralMark.multiplier(1).toFloat(), CoralMark.LIMIT, listOf("重弹增压", "二次齐投")),
        Theme("star_barrage_g6", "star_barrage", 6, "暮雷督军", 0xFFE799FF, "暮雷震击", 7, Pulse.STUN, 4.1f, 7, listOf("重弹增压", "二次齐投", "震荡弹幕")),
        Theme("vibro_blade_g5", "vibro_blade", 5, "绯墨画师", 0xFFFFCC72, "绯色风卷", 5, Pulse.PULL, 3.7f, 6, listOf("重压风斩")),
        Theme("vibro_blade_g6", "vibro_blade", 6, "月白琉璃", 0xFFD9FFF5, "碎月三斩", -40, Pulse.SLASH, 5.5f, 7, listOf("锐风刃锋", "透甲风刃", "扇形齐斩")),
        Theme("napalm_g5", "napalm", 5, "焰芯机巧", 0xFFFFD761, "过载点火", -50, Pulse.STUN, 6.5f, 8, listOf("烈焰侵蚀", "高燃配方")),
        Theme("napalm_g6", "napalm", 6, "晨曦探险", 0xFF8CFFF4, "破晓焰浪", -40, Pulse.NOVA, 6.0f, 8, listOf("烈焰侵蚀", "双瓶连掷")),
        Theme("napalm_g7", "napalm", 7, "熔星双角", 0xFFFFC428, "双角熔流", -20, Pulse.NOVA, 4.0f, 6, listOf("漫延火域", "双瓶连掷", "烈焰侵蚀")),
        Theme("swarm_drone_g5", "swarm_drone", 5, "云朵漫游", 0xFFFCE288, "云轮回旋", 3, Pulse.PUSH, 2.3f, 4, listOf("锋刃机翼", "长航电池")),
        Theme("swarm_drone_g6", "swarm_drone", 6, "银河游侠", 0xFF63E7FF, "星轨穿梭", -6, Pulse.SLASH, 1.7f, 3, listOf("锋刃机翼", "超音巡航")),
        Theme("gun_g2", "gun", 2, "脉冲音浪", 0xFF3BFFED, "音浪激荡", 15, Pulse.PUSH, 1.25f, 3, listOf("枪膛过载")),
        Theme("gift_1", "gun", 0, "破晓誓约", 0xFFFBC762, "晨星连线", 18, Pulse.LINK, 1.4f, 3, listOf()),
        Theme("gift_2", "gun", 0, "万家灯海", 0xFFFFEE8F, "千灯共明", 20, Pulse.NOVA, 1.6f, 3, listOf()),
        Theme("gift_3", "gun", 0, "星港领航", 0xFFFFA75C, "航标锁定", 20, Pulse.MARK, 1.15f, 2, listOf()),
        Theme("gift_4", "gun", 0, "瑞雪迎星", 0xFFFFE6B7, "霜华绽放", 24, Pulse.FREEZE, 1.5f, 3, listOf()),
        Theme("gift_5", "gun", 0, "桃心派对", 0xFFFFF495, "桃心回旋", 16, Pulse.SLASH, 1.2f, 3, listOf()),
        Theme("gift_6", "gun", 0, "银星指环", 0xFFD7F0FF, "银环感应", 22, Pulse.SHOCK, 1.45f, 3, listOf()),
        Theme("crown", "gun", 0, "金曜王庭", 0xFFFFFEAF, "加冕星光", 24, Pulse.CROSS, 1.85f, 4, listOf()),
        Theme("union", "gun", 0, "同航纪念", 0xFFF8A99E, "同航信标", 18, Pulse.MARK, 1.15f, 2, listOf(), hasCore = false),
        Theme("frost", "gun", 0, "凛冬远征", 0xFFA9FDFF, "凛风迎击", 18, Pulse.SLOW, 1.3f, 3, listOf(), hasCore = false),
    )

    val scheduledThemes = themes.filterNot { it.skinId == CoralMark.ID }

    // Begin updated expedition models
    private val upgradedModels = setOf<String>(
        "skin_cn_thermo_g5",
        "core_cn_thermo_g5",
        "skin_cn_thermo_g6",
        "core_cn_thermo_g6",
        "skin_cn_cryo_g5",
        "core_cn_cryo_g5",
        "skin_cn_arc_g5",
        "core_cn_arc_g5",
        "skin_cn_crawler_g5",
        "core_cn_crawler_g5",
        "skin_cn_crawler_g6",
        "core_cn_crawler_g6",
        "skin_cn_antimatter_g5",
        "core_cn_antimatter_g5",
        "skin_cn_orbital_laser_g5",
        "core_cn_orbital_laser_g5",
        "skin_cn_zero_field_g5",
        "core_cn_zero_field_g5",
        "skin_cn_quantum_orb_g5",
        "core_cn_quantum_orb_g5",
        "skin_cn_singularity_g5",
        "core_cn_singularity_g5",
        "skin_cn_singularity_g6",
        "core_cn_singularity_g6",
        "skin_cn_star_barrage_g5",
        "core_cn_star_barrage_g5",
        "skin_cn_star_barrage_g6",
        "core_cn_star_barrage_g6",
        "skin_cn_vibro_blade_g5",
        "core_cn_vibro_blade_g5",
        "skin_cn_vibro_blade_g6",
        "core_cn_vibro_blade_g6",
        "skin_cn_napalm_g5",
        "core_cn_napalm_g5",
        "skin_cn_napalm_g6",
        "core_cn_napalm_g6",
        "skin_cn_napalm_g7",
        "core_cn_napalm_g7",
        "skin_cn_swarm_drone_g5",
        "core_cn_swarm_drone_g5",
        "skin_cn_swarm_drone_g6",
        "core_cn_swarm_drone_g6",
        "skin_cn_gun_g2",
        "core_cn_gun_g2",
        "skin_cn_gift_1",
        "core_cn_gift_1",
        "skin_cn_gift_2",
        "core_cn_gift_2",
        "skin_cn_gift_3",
        "core_cn_gift_3",
        "skin_cn_gift_4",
        "core_cn_gift_4",
        "skin_cn_gift_5",
        "core_cn_gift_5",
        "skin_cn_gift_6",
        "core_cn_gift_6",
        "skin_cn_crown",
        "core_cn_crown",
        "skin_cn_union",
        "skin_cn_frost",
    )
    // End updated expedition models

    val skins = themes.map { t ->
        val model = "skin_cn_${t.key}".takeIf { it in upgradedModels } ?: "look_${t.key}"
        CosmeticItem(
            id = t.skinId, category = CosmeticCategory.COMMANDER, name = "${t.title}·${t.generationLabel}时装",
            modelId = model, assetPath = "art/skins/$model.png", accentColor = Color(t.tint),
            generation = t.gen, coreSkillId = t.skill, coreTier = CoreTier.RED_GEN2_PLUS,
            skinSkillName = t.action,
            bonusLabel = if (t.skinId == CoralMark.ID) "珊瑚标记 · 10层引爆" else "${t.action} · ${t.pulse.label}",
            description = if (t.skinId == CoralMark.ID)
                "天火雨主弹命中逐个目标叠标记，热核物理和火伤各计一次。满10层清空并独立引爆，物理范围伤害可暴击、可重叠。死亡时剩余标记优先转给精英或首领。破片与小炸弹不叠层。"
            else "${t.trigger}触发【${t.action}】，对目标附近最多${t.limit}个敌人造成伤害并附带${t.pulse.label}。每升一星追加20%基础威力。",
            star1Desc = t.skinText(1), star3Desc = t.skinText(3), star5Desc = t.skinText(5),
        )
    }

    val cores = themes.filter { it.hasCore }.map { t ->
        val model = "core_cn_${t.key}".takeIf { it in upgradedModels } ?: "relic_${t.key}"
        val gift = if (t.entries.isEmpty()) "常驻增幅 · 主武器与暴击伤害"
                   else "技能激活时获得一项强化【${t.entries.joinToString(" / ")}】"
        CosmeticItem(
            id = "core_${t.key}", category = CosmeticCategory.CORE, name = "${t.title}·${t.generationLabel}核心",
            modelId = model, assetPath = "art/cores/$model.png", accentColor = Color(t.tint),
            generation = t.gen, coreSkillId = t.skill, coreTier = CoreTier.RED_GEN2_PLUS,
            critDmgBonusPerStar = 0.10f, elemDmgBonusPerStar = if (t.skill == "gun") 0f else 0.20f,
            grantedEntryPool = t.entries, skinSkillName = t.title, bonusLabel = gift, description = gift,
            star1Desc = t.coreText(1), star3Desc = t.coreText(3), star5Desc = t.coreText(5),
        )
    }
}
