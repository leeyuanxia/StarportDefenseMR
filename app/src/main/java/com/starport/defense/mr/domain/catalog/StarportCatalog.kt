package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.BuildConfig
import com.starport.defense.mr.domain.engine.RewardRules
import com.starport.defense.mr.domain.model.*
import com.starport.defense.mr.ui.theme.AppColors

/** Shared combat and progression catalog for 星港防线. */
object StarportCatalog {

    val enemies: List<EnemySpec> = campaignSpecies().map { it.spec() }

    val enemyMap: Map<String, EnemySpec> = enemies.associateBy { it.id }

    /** Exact 14 Base Skills from final_unified.json — 100% original 《星港防线》 nicknames (NO super weapons, NO skill fusion, NO seasonal skills)! */
    val skills: List<SkillSpec> = listOf(
        SkillSpec("gun", "脉冲磁轨枪", ElementType.PHYSICAL, 0.67f, "裂弹为主弹40%", StarportSkillData.skillLevelUnlocks.getValue("gun"), "物理系主武器（30发弹匣 · 初始换弹 3s · 初始射速 1.5发/s · 主弹系数0.24，次级弹为主弹40%）：初始穿透仅 1，普通弹和分裂弹享受物理加成，转属性后改用对应系增伤，局内最多 3×3，配齐射宝石满配 3×4！", unlockLevel = 1, hitsFlying = true, isProjectile = true, basePierce = 1),
        SkillSpec("thermo", "星火熔爆弹", ElementType.FIRE, 4.4f, "78%+爆破", StarportSkillData.skillLevelUnlocks.getValue("thermo"), "火系弹道技能（初始穿 1）：发射一枚星火熔爆弹，命中产生冲击并击退目标，另按主体基础伤害的10%爆炸。26级解除超爆互斥，31级破火免。", unlockLevel = 1, hitsFlying = true, isProjectile = true, basePierce = 1),
        SkillSpec("cryo", "霜陨液氮锥", ElementType.ICE, 4.2f, "58%贯穿", StarportSkillData.skillLevelUnlocks.getValue("cryo"), "冰锥初始穿透2个目标，击退并叠加2层冻伤，31级增至3层。冻伤最多99层，每层每秒造成1次冰伤，基础伤害为攻击力的4%，独立判定暴击、秒杀和传送。22级抵边折返，26级首击释放极寒霜域。", unlockLevel = 1, hitsFlying = true, isProjectile = true, basePierce = 2),
        SkillSpec("arc", "天穹雷矛", ElementType.ELECTRIC, 4.6f, "95%+链雷", StarportSkillData.skillLevelUnlocks.getValue("arc"), "电系非弹道技能：释放一道天穹雷矛，对命中的怪物造成伤害并小范围溅射，附带麻痹效果；26级概率追雷，31级解锁雷震碎冰！", unlockLevel = 1, hitsFlying = true, isProjectile = false, basePierce = 0),
        SkillSpec("crawler", "铁壁碾压车", ElementType.PHYSICAL, 6.8f, "${StarportSkillData.CRAWLER_BASE_DPS_PERCENT}%/s碾压", StarportSkillData.skillLevelUnlocks.getValue("crawler"), "铁壁碾压车沿路持续碾压并击退地面目标。14 级焦油追加目标最大生命值 3% 的伤害，26 级对冰冻目标的碾压伤害提高 200%。", unlockLevel = 1, hitsFlying = false, isProjectile = false, basePierce = 0),
        SkillSpec("antimatter", "裂星光刃束", ElementType.ENERGY, 6.2f, "92%贯通", StarportSkillData.skillLevelUnlocks.getValue("antimatter"), "能量系激光技能：释放一道裂星光刃束，对路径上的怪物造成持续伤害；6级杀怪禁分裂，22级横扫折返，31级尾爆高伤！", unlockLevel = 2, hitsFlying = true, isProjectile = false, basePierce = 0),
        SkillSpec("napalm", "赤焰火油瓶", ElementType.FIRE, 5.6f, "42%/s火海", StarportSkillData.skillLevelUnlocks.getValue("napalm"), "火系地面技能（仅打地面）：向目标区域投掷赤焰火油瓶，持续灼烧并引燃区域敌人；26级灼烧附带 1% 最大生命，31级引燃至死！", unlockLevel = 3, hitsFlying = false, isProjectile = false, basePierce = 0),
        SkillSpec("orbital_laser", "天眼追踪束", ElementType.ENERGY, 4.9f, "128%锁敌", StarportSkillData.skillLevelUnlocks.getValue("orbital_laser"), "能量系激光技能：锁定一名怪物造成持续伤害，击杀后自动转移至附近目标，配合足具追踪百每秒扣冻伤目标 0.5% 最大生命！", unlockLevel = 4, hitsFlying = true, isProjectile = false, basePierce = 0),
        SkillSpec("singularity", "引力飓风眼", ElementType.WIND, 7.0f, "30%/s全图拉", StarportSkillData.skillLevelUnlocks.getValue("singularity"), "风眼在全图缓慢巡航，对地面和空中目标持续造成伤害、减速和牵引。6 级增强牵引，22 级双风不减时，31 级对异常目标的牵引力翻倍。", unlockLevel = 5, hitsFlying = true, isProjectile = false, basePierce = 0),
        SkillSpec("zero_field", "极寒霜域", ElementType.ICE, 7.2f, "34%/s霜阵", StarportSkillData.skillLevelUnlocks.getValue("zero_field"), "冰系地面技能（仅打地面）：向目标区域制造极寒霜域，持续伤害并减速，中心区域伤害更高；6级解锁冻结，26级取消霜风涡旋与终霜爆裂前置！", unlockLevel = 6, hitsFlying = false, isProjectile = false, basePierce = 0),
        SkillSpec("swarm_drone", "蜂巢巡航机", ElementType.PHYSICAL, 5.8f, "34%×3架", StarportSkillData.skillLevelUnlocks.getValue("swarm_drone"), "物理系技能：释放持续横扫敌人的蜂巢巡航机，对飞行路径上地面与空军造成持续伤害；18级附加 5s +30% 易伤，31级初始 +1 架！", unlockLevel = 8, hitsFlying = true, isProjectile = false, basePierce = 0),
        SkillSpec("quantum_orb", "雷霆弹跳球", ElementType.ELECTRIC, 4.8f, "62%×5跳", StarportSkillData.skillLevelUnlocks.getValue("quantum_orb"), "电系弹道技能（初始 5 跳）：释放雷霆弹跳球在敌群间随机弹射造成伤害与麻痹；31级随弹射次数叠伤，吃穿透宝石加跳数！", unlockLevel = 10, hitsFlying = true, isProjectile = true, basePierce = 5),
        SkillSpec("vibro_blade", "疾风月牙斩", ElementType.WIND, 4.4f, "66%宽幅刃", StarportSkillData.skillLevelUnlocks.getValue("vibro_blade"), "风系弹道技能（初始穿 5）：发射宽幅疾风月牙斩，穿透多个目标造成伤害并附带重伤减疗；22级概率冰冻，31级取消疾风旋斩前置！", unlockLevel = 12, hitsFlying = true, isProjectile = true, basePierce = 5),
        SkillSpec("star_barrage", "星舰天火雨", ElementType.PHYSICAL, 7.8f, "95%×3枚", StarportSkillData.skillLevelUnlocks.getValue("star_barrage"), "物理系爆炸技能：星舰轨道投下重型高爆弹，落地对范围怪物造成高爆伤害与眩晕；22级对冻结目标 +200%，配合感电触发天火百！", unlockLevel = 15, hitsFlying = true, isProjectile = false, basePierce = 0),
    )

    val skillMap: Map<String, SkillSpec> = skills.associateBy { it.id }

    /** Returns true if the commander's meta level has unlocked this skill for upgrade & in-run learning! */
    fun isSkillUnlocked(commanderLevel: Int, skillId: String): Boolean {
        val spec = skillMap[skillId] ?: return false
        return commanderLevel >= spec.unlockLevel
    }

    /** All active skills (excluding primary rifle 'gun') unlocked at the given commander level. */
    fun unlockedActiveSkills(commanderLevel: Int): List<SkillSpec> =
        skills.filter { it.id != "gun" && commanderLevel >= it.unlockLevel }

    /** Display estimate only. The curve continues through the extension without resetting at stage 101. */
    fun recommendedPowerForStage(stageId: Int): Int {
        val early = intArrayOf(0, 1200, 2600, 4400, 6800, 9600, 13000, 16800, 21000, 25500)
        if (stageId in 1..10) return early[stageId - 1]
        val d = (stageId - 10).toDouble()
        val raw = 25500.0 + d * 2150.0 + Math.pow(d, 1.35) * 175.0
        return ((raw / 500.0).toInt() * 500)
    }

    val stages: List<StageSpec> = campaignStages().map { row ->
        row.spec(enemyMap, recommendedPowerForStage(row.id))
    }

    val stageMap: Map<Int, StageSpec> = stages.associateBy { it.id }

    /** 100% Authentic Non-Seasonal Base Gem Pool directly from final_unified.json -> gems (ZERO fabricated gems!). */
    // Keep retired templates addressable by the save codec without offering them as loot,
    // forge choices, reforge targets, starter items or reroll results.
    internal val retiredAffixes = setOf("barrage_frag_ag")
    val affixPool: List<GemAffixTemplate> by lazy {
        StarportGemData.authenticAffixPool.filterNot { it.key in retiredAffixes }
    }
    val affixByKey: Map<String, GemAffixTemplate> by lazy {
        StarportGemData.authenticAffixPool.associateBy { it.key }
    }

    val cosmetics: List<CosmeticItem> = StarportCosmeticsCatalog.originalSkins +
        StarportGunSkins.items + StarportCosmeticsCatalog.originalCores + listOf(
        // 佣兵的头像、模型与收藏进度按独立 ID 区分。
        CosmeticItem("merc_iron", CosmeticCategory.MERC, "工程指挥使·阿铁", "art/heroes/merc_iron.png", "初始佣兵 · 持续维修", AppColors.success, modelId = "merc_iron", mercBaseAtk = 45, roleLabel = "防线维修", unlocked = true, description = "佣兵专属攻击每次升星 +14，每次进阶 +12。每 45 秒启动一次维修，持续 15 秒，每秒恢复防线最大耐久的 2%，整轮最多恢复 30%。"),
        CosmeticItem("merc_layla", CosmeticCategory.MERC, "霜冻狙击·蕾拉", "art/heroes/merc_layla.png", "初始佣兵 · 冻结精英", AppColors.elemIce, modelId = "merc_layla", mercBaseAtk = 52, roleLabel = "精英冻结", unlocked = true, description = "佣兵专属攻击每次升星 +14，每次进阶 +12。优先狙击精英与首领，附带极寒冻结。"),
        CosmeticItem("merc_rex", CosmeticCategory.MERC, "火焰尖兵·雷克斯", "art/heroes/merc_rex.png", "解锁佣兵攻击+58 · 热熔灼烧", AppColors.elemFire, modelId = "merc_rex", mercBaseAtk = 58, roleLabel = "范围灼烧", unlocked = false, description = "佣兵专属攻击每次升星 +14，每次进阶 +12。双肩燃烧迫击炮与火焰喷射器，周期清理密集小怪群。"),
        CosmeticItem("merc_nova", CosmeticCategory.MERC, "战地天使·诺娃", "art/heroes/merc_nova.png", "解锁佣兵攻击+64 · 破盾/无敌", AppColors.elemElectric, modelId = "merc_nova", mercBaseAtk = 64, roleLabel = "EMP 破盾", unlocked = false, description = "佣兵专属攻击每次升星 +14，每次进阶 +12。光翼电磁法杖释放高频 EMP 破盾与麻痹控场。"),
        CosmeticItem("merc_mk4", CosmeticCategory.MERC, "超时空军团兵·MK4", "art/heroes/merc_mk4.png", "解锁佣兵攻击+70 · 对空点杀", AppColors.factionAegis, modelId = "merc_mk4", mercBaseAtk = 70, roleLabel = "对空扫射", unlocked = false, description = "佣兵专属攻击每次升星 +14，每次进阶 +12。双肩旋转防空机炮高频扫射，优先清除飞行敌军。"),
        CosmeticItem("merc_vivi", CosmeticCategory.MERC, "科学怪人·薇薇", "art/heroes/merc_vivi.png", "解锁佣兵攻击+60 · 经验+15%", AppColors.rarityColor(7), modelId = "merc_vivi", mercBaseAtk = 60, roleLabel = "经验光环", unlocked = false, description = "佣兵专属攻击每次升星 +14，每次进阶 +12。星能电磁加速器大幅加速局内升级与词条成型。"),
        CosmeticItem(
            "merc_chrono", CosmeticCategory.MERC, "超时空佣兵", "art/heroes/merc_chrono.png",
            "解锁佣兵攻击+70 · 三束激光", AppColors.elemEnergy, modelId = "merc_chrono",
            mercBaseAtk = 70, roleLabel = "时空激光", unlocked = false,
            description = "每 20 秒发射三束能量激光，持续 4 秒。每束独立索敌，目标死亡后重新锁定，每 0.5 秒造成佣兵攻击力 60% 的能量伤害。" +
                "激光命中的普通怪 3 秒后直接死亡，精英和首领只受伤害。每 4 次普攻的最后一击会轻微击退目标。" +
                "佣兵专属攻击每次升星 +14，每次进阶 +12。",
        ),
        // ── 5 台重型机甲 (ALL 5 均有独立原创 2D 头像 + 独立 Tripo 3D 骨骼模型!) ──
        CosmeticItem("mech_titan", CosmeticCategory.MECH, "赤焰泰坦（红机甲）", "art/heroes/mech_titan.png", "空降喷火 20s · 机甲百分比伤害", AppColors.elemFire, modelId = "mech_titan", roleLabel = "火系重装", unlocked = true, description = "红品重装机甲：空降震地击退，双臂喷火附带最高为面板攻击力10000倍的机甲百分比伤害！"),
        CosmeticItem("mech_frost", CosmeticCategory.MECH, "大圣·极霜守卫（红机甲）", "art/heroes/mech_frost.png", "进场绝对眩晕5s · 冰暴", AppColors.elemIce, modelId = "mech_frost", roleLabel = "全屏硬控", unlocked = false, description = "红品控场机甲：进场释放全屏 5s 强力眩晕与冰暴控场，关键时刻救命！"),
        CosmeticItem("mech_valk", CosmeticCategory.MECH, "雷霆瓦尔基里（红机甲）", "art/heroes/mech_valk.png", "对空落雷 20s · 破盾", AppColors.elemElectric, modelId = "mech_valk", roleLabel = "电系浮空", unlocked = false, description = "红品浮空机甲：悬浮发射制导导弹与连锁落雷，强力破盾防空。"),
        CosmeticItem("mech_helios", CosmeticCategory.MECH, "炫彩·太阳神机甲", "art/heroes/mech_helios.png", "炫彩机甲（限1）· 全场聚怪净地形", AppColors.rarityColor(7), modelId = "mech_helios", isPrismatic = true, roleLabel = "炫彩·限上阵1台", unlocked = false, description = "炫彩机甲（局内限上阵 1 台 · 独立3D模型）：空降净化负面天气地形并连线聚怪，百分比伤害上限为面板攻击力10000倍！"),
        CosmeticItem("mech_fortune", CosmeticCategory.MECH, "炫彩·星财招福机甲", "art/heroes/mech_fortune.png", "炫彩机甲（限1）· 施加「破损」破元素免疫", AppColors.rarityColor(7), modelId = "mech_fortune", isPrismatic = true, roleLabel = "炫彩·限上阵1台", unlocked = false, description = "炫彩机甲（局内限上阵 1 台 · 独立3D模型）：醒狮重装机甲施加「破损」状态，让元素免疫首领强制吃元素伤害！"),
        // Keep the three original regular fortifications, including existing saves and their model IDs.
        CosmeticItem(
            "wall_titan", CosmeticCategory.WALL, "钛星要塞", "art/skins/wall_titan.png",
            "城墙耐久 +10% · 3D钛钢要塞", AppColors.shieldCyan, 0xFF63E6FF, modelId = "wall_titan", unlocked = true,
            roleLabel = "普通城墙 · 黄",
            description = "标准钛钢陶瓷星港防线（独立 3D 模型），均衡稳固并提升基础防线耐久上限。",
            star1Desc = "1★ 防线耐久 +10%", star3Desc = "3★ 防线耐久 +20%", star5Desc = "5★ 防线耐久 +35% · 免伤 +5%",
            starDescriptions = listOf("1★ 防线耐久 +10%", "2★ 防线耐久 +15%", "3★ 防线耐久 +20%",
                "4★ 防线耐久 +27.5%", "5★ 防线耐久 +35% · 免伤 +5%"),
        ),
        CosmeticItem(
            "wall_frost", CosmeticCategory.WALL, "极光晶壁", "art/skins/wall_frost.png",
            "攻墙冻结 1.4s · 3D冰晶墙", AppColors.elemIce, 0xFF45DDFE, modelId = "wall_frost", unlocked = false,
            roleLabel = "普通城墙 · 黄",
            description = "3D 沙盘防线换装幽蓝寒晶双塔城墙（独立 3D 模型），任何攻墙敌军都会立即被寒冰冻结！",
            star1Desc = "1★ 攻墙敌军被冻结 1.4s", star3Desc = "3★ 冻结延长至 2.0s + 护盾 +10%", star5Desc = "5★ 触发全场寒霜减速浪",
        ),
        CosmeticItem(
            "wall_magma", CosmeticCategory.WALL, "熔核壁垒", "art/skins/wall_magma.png",
            "攻墙点燃灼烧 · 3D熔岩墙", AppColors.elemFire, 0xFFFF5026, modelId = "wall_magma", unlocked = false,
            roleLabel = "普通城墙 · 黄",
            description = "3D 沙盘防线换装黑曜熔炉双塔壁垒（独立 3D 模型），贴墙敌军瞬间陷入高额火焰灼烧！",
            star1Desc = "1★ 攻墙敌军持续灼烧 4s", star3Desc = "3★ 灼烧附带 1% 百燃", star5Desc = "5★ 城墙受击爆射火环击退",
        ),
    ) + WallCatalog.items + StarportExpeditionCatalog.skins + StarportExpeditionCatalog.cores

    private val cosmeticsById = cosmetics.associateBy { it.id }
    internal fun cosmeticOrNull(id: String): CosmeticItem? = cosmeticsById[id]

    // Each appearance slot resolves independently, including old saves with a missing or misplaced ID.
    fun commanderSkin(id: String): CosmeticItem =
        cosmeticsById[id]?.takeIf { it.category == CosmeticCategory.COMMANDER } ?: cosmeticsById.getValue("cmd_dawn")

    fun gunSkin(id: String): CosmeticItem =
        cosmeticsById[id]?.takeIf { it.category == CosmeticCategory.GUN } ?: cosmeticsById.getValue("gun_amber")

    fun wallSkin(id: String): CosmeticItem =
        cosmeticsById[id]?.takeIf { it.category == CosmeticCategory.WALL } ?: cosmeticsById.getValue("wall_titan")

    /** Switch an unlocked model without changing any effect slots. */
    fun equipAppearance(save: PlayerSaveState, id: String): PlayerSaveState {
        val item = cosmeticsById[id] ?: return save
        if (!isCosmeticUnlocked(save, id)) return save
        return when (item.category) {
            CosmeticCategory.COMMANDER -> save.copy(commanderSkinId = id)
            CosmeticCategory.GUN -> save.copy(gunSkinId = id)
            CosmeticCategory.CORE -> save.copy(coreSkinId = id)
            CosmeticCategory.WALL -> save.copy(wallSkinId = id)
            else -> save
        }
    }

    /** Rule 4 exact Core Star damage formula (NEVER flat +20%/star to +100%!). */
    fun coreStarDmgBonus(tier: CoreTier, star: Int): Float {
        val st = star.coerceIn(1, 5)
        return when (tier) {
            CoreTier.YELLOW_GEN1 -> -0.20f + (st - 1) * 0.20f  // 1★ -20% / 2★ 0% / 3★ +20% / 4★ +40% / 5★ +60%
            CoreTier.RED_GEN2_PLUS -> (st - 1) * 0.20f          // 1★ 0%   / 2★ +20% / 3★ +40% / 4★ +60% / 5★ +80%
            CoreTier.PRISMATIC -> 0.0f                          // Prismatic drives draft weight (+10%..+50%) & 5★ opening 3 cards!
        }
    }

    /** Rule 4 exact Prismatic Core draft weight bonus: +10% / +20% / +30% / +40% / +50%. */
    fun coreDraftWeightBonus(tier: CoreTier, star: Int): Float =
        if (tier == CoreTier.PRISMATIC) star.coerceIn(1, 5) * 0.10f else 0f

    /**
     * Exact Core & Skin Slot Rules:
     * - Regular skill slots: at most 3 distinct skills (`MAX_COSMETIC_SKILL_KINDS = 3`), each holding at most 4 regular items (`MAX_REGULAR_PER_SKILL = 4`).
     * - Independent Prismatic Slot: 1 standalone slot holding up to 3 Prismatic items (`MAX_INDEPENDENT_PRISMATIC_SLOT = 3`), completely independent of the 3 regular skills!
     */
    const val MAX_COSMETIC_SKILL_KINDS = 3
    const val MAX_REGULAR_PER_SKILL = 4
    const val MAX_INDEPENDENT_PRISMATIC_SLOT = 3

    /** Strict sanitizer enforcing `<= 3 skills × <= 4 regular items` for BOTH Regular Cores & Regular Skins! */
    fun sanitizeCosmeticSlotGroups(
        groups: List<SkillCosmeticSlotGroup>,
        category: CosmeticCategory,
    ): List<SkillCosmeticSlotGroup> {
        val out = mutableListOf<SkillCosmeticSlotGroup>()
        val seenSkills = mutableSetOf<String>()
        for (g in groups) {
            if (out.size >= MAX_COSMETIC_SKILL_KINDS) break
            if (g.skillId.isBlank() || g.skillId in seenSkills) continue
            val validRegs = g.regularIds.distinct().filter { id ->
                val item = cosmetics.firstOrNull { it.id == id }
                item != null && item.category == category && !item.isPrismatic && item.coreSkillId == g.skillId
            }.take(MAX_REGULAR_PER_SKILL)
            if (validRegs.isNotEmpty()) {
                seenSkills.add(g.skillId)
                out.add(SkillCosmeticSlotGroup(g.skillId, validRegs))
            }
        }
        return out
    }

    /** Strict sanitizer for the standalone Prismatic Slot (1 independent slot holding up to 3 Prismatic Cores or 3 Prismatic Skins)! */
    fun sanitizeIndependentPrismaticSlot(
        ids: List<String>,
        category: CosmeticCategory,
    ): List<String> = ids.distinct().filter { id ->
        val item = cosmetics.firstOrNull { it.id == id }
        item != null && item.category == category && item.isPrismatic
    }.take(MAX_INDEPENDENT_PRISMATIC_SLOT)

    /** Returns (updatedGroups, statusMessage) after toggling a NON-PRISMATIC item in the 3-skill × 4-regular matrix! */
    fun toggleCosmeticInSlotGroups(
        current: List<SkillCosmeticSlotGroup>,
        item: CosmeticItem,
    ): Pair<List<SkillCosmeticSlotGroup>, String> {
        val cat = item.category
        if (item.isPrismatic) return current to "炫彩外观请装入独立炫彩槽（上限 3 个）"
        val skillId = item.coreSkillId ?: return current to "该外观未绑定技能槽"
        val clean = sanitizeCosmeticSlotGroups(current, cat).toMutableList()
        val kindName = if (cat == CosmeticCategory.CORE) "核心" else "皮肤"
        val skillName = skillMap[skillId]?.name ?: skillId
        val idx = clean.indexOfFirst { it.skillId == skillId }

        if (idx >= 0) {
            val grp = clean[idx]
            if (item.id in grp.regularIds) {
                val nextRegs = grp.regularIds.filter { it != item.id }
                if (nextRegs.isEmpty()) clean.removeAt(idx) else clean[idx] = grp.copy(regularIds = nextRegs)
                return clean to "已卸下【$skillName】常规${kindName}：${item.name}（${nextRegs.size}/4）"
            }
            if (grp.regularIds.size >= MAX_REGULAR_PER_SKILL) {
                return clean to "⚠ 【$skillName】常规${kindName}槽已满（单技能最多 4 个，请先卸下 1 个）"
            }
            val nextRegs = grp.regularIds + item.id
            clean[idx] = grp.copy(regularIds = nextRegs)
            return clean to "★ 已装配【$skillName】常规${kindName}：${item.name}（${nextRegs.size}/4 · ${clean.size}/3 技能）"
        } else {
            if (clean.size >= MAX_COSMETIC_SKILL_KINDS) {
                return clean to "⚠ 常规${kindName}最多携带 3 种技能，请先清空 1 种技能后再装配【$skillName】！"
            }
            clean.add(SkillCosmeticSlotGroup(skillId, listOf(item.id)))
            return clean to "★ 已开启【$skillName】常规${kindName}位：${item.name}（1/4 · ${clean.size}/3 技能）"
        }
    }

    /** Returns (updatedPrismaticIds, statusMessage) after toggling a PRISMATIC item in the standalone 1-slot (max 3) container! */
    fun toggleIndependentPrismaticSlot(
        current: List<String>,
        item: CosmeticItem,
    ): Pair<List<String>, String> {
        val cat = item.category
        val kindName = if (cat == CosmeticCategory.CORE) "炫彩核心" else "炫彩皮肤"
        val clean = sanitizeIndependentPrismaticSlot(current, cat).toMutableList()
        if (!item.isPrismatic) return clean to "常规外观请装入常规 3 技能槽"
        if (item.id in clean) {
            clean.remove(item.id)
            return clean to "已从独立炫彩槽卸下【${item.name}】（${clean.size}/3）"
        }
        if (clean.size >= MAX_INDEPENDENT_PRISMATIC_SLOT) {
            return clean to "⚠ 独立${kindName}槽已满（最多 3 个），请先卸下 1 个后再装入【${item.name}】！"
        }
        clean.add(item.id)
        return clean to "★ 已装入独立${kindName}槽：${item.name}（${clean.size}/3，独立于常规3技能槽）"
    }

    fun toggleCommanderSkinSlot(save: PlayerSaveState, item: CosmeticItem): Pair<PlayerSaveState, String> {
        require(item.category == CosmeticCategory.COMMANDER)
        return toggleEffectSlot(save, item)
    }

    fun toggleCoreSlot(save: PlayerSaveState, item: CosmeticItem): Pair<PlayerSaveState, String> {
        require(item.category == CosmeticCategory.CORE)
        return toggleEffectSlot(save, item)
    }

    private fun toggleEffectSlot(save: PlayerSaveState, item: CosmeticItem): Pair<PlayerSaveState, String> {
        if (!isCosmeticUnlocked(save, item.id)) return save to "请先解锁【${item.name}】"
        val core = item.category == CosmeticCategory.CORE
        return if (item.isPrismatic) {
            val current = if (core) save.equippedPrismaticCoreIds else save.equippedPrismaticSkinIds
            val (ids, msg) = toggleIndependentPrismaticSlot(current, item)
            val next = if (core) save.copy(equippedPrismaticCoreIds = ids) else save.copy(equippedPrismaticSkinIds = ids)
            next to msg
        } else {
            val current = if (core) save.equippedCoreGroups else save.equippedSkinGroups
            val (groups, msg) = toggleCosmeticInSlotGroups(current, item)
            val next = if (core) save.copy(equippedCoreGroups = groups) else save.copy(equippedSkinGroups = groups)
            next to msg
        }
    }

    const val MAX_REGULAR_WALLS = 3
    const val MAX_PRISMATIC_WALLS = 1

    /** The first ID is kept separately for saves written before the four-slot loadout. */
    fun activeWallStars(save: PlayerSaveState): Map<String, Int> {
        val ordinary = linkedMapOf<String, Int>()
        val prismatic = linkedMapOf<String, Int>()
        for (id in listOf(save.activeWallId) + save.additionalWallIds) {
            val item = cosmeticsById[id] ?: continue
            if (item.category != CosmeticCategory.WALL) continue
            val stars = cosmeticStar(save, id).coerceIn(0, 5)
            if (stars < 1) continue
            if (item.isPrismatic) {
                if (prismatic.size < MAX_PRISMATIC_WALLS) prismatic[id] = stars
            } else if (ordinary.size < MAX_REGULAR_WALLS) ordinary[id] = stars
        }
        return ordinary + prismatic
    }

    fun equipWallEffect(save: PlayerSaveState, item: CosmeticItem): Pair<PlayerSaveState, String> {
        require(item.category == CosmeticCategory.WALL)
        val wall = cosmeticsById[item.id]?.takeIf { it.category == CosmeticCategory.WALL }
            ?: return save to "城墙不存在"
        if (!isCosmeticUnlocked(save, wall.id)) return save to "请先解锁【${wall.name}】"
        val current = activeWallStars(save).keys.toList()
        val removing = wall.id in current
        val limit = if (wall.isPrismatic) MAX_PRISMATIC_WALLS else MAX_REGULAR_WALLS
        val label = if (wall.isPrismatic) "炫彩" else "普通"
        val count = current.count { cosmeticsById.getValue(it).isPrismatic == wall.isPrismatic }
        if (!removing && count >= limit) return save to "${label}城墙槽已满，请先卸下一款"
        val ids = when {
            removing -> current - wall.id
            wall.isPrismatic -> current + wall.id
            else -> current.take(count) + wall.id + current.drop(count)
        }
        val next = save.copy(activeWallId = ids.firstOrNull().orEmpty(), additionalWallIds = ids.drop(1))
        val action = if (removing) "卸下" else "装配"
        val used = if (removing) count - 1 else count + 1
        return next to "已${action}【${wall.name}】· ${label}城墙 $used/$limit"
    }

    /** Moving an active mercenary across the wall swaps positions instead of cloning it. */
    fun equipMercenary(save: PlayerSaveState, id: String, rightSlot: Boolean): PlayerSaveState {
        if (cosmeticsById[id]?.category != CosmeticCategory.MERC || !isCosmeticUnlocked(save, id)) return save
        val previous = if (rightSlot) save.mercRightId else save.mercLeftId
        val opposite = if (rightSlot) save.mercLeftId else save.mercRightId
        val other = if (opposite == id) previous.takeUnless { it == id }.orEmpty() else opposite
        return if (rightSlot) save.copy(mercLeftId = other, mercRightId = id)
        else save.copy(mercLeftId = id, mercRightId = other)
    }

    /** Older saves used one wall ID for both purposes and hid the core if its slots were empty. */
    fun restoreCosmeticLoadout(save: PlayerSaveState, legacy: Boolean): PlayerSaveState {
        fun owned(id: String, category: CosmeticCategory) =
            cosmeticsById[id]?.category == category && isCosmeticUnlocked(save, id)
        fun groups(raw: List<SkillCosmeticSlotGroup>, category: CosmeticCategory) =
            sanitizeCosmeticSlotGroups(raw.map { group ->
                group.copy(regularIds = group.regularIds.filter { owned(it, category) })
            }, category)
        fun prisms(raw: List<String>, category: CosmeticCategory) =
            sanitizeIndependentPrismaticSlot(raw.filter { owned(it, category) }, category)

        val cores = groups(save.equippedCoreGroups, CosmeticCategory.CORE)
        val prismCores = prisms(save.equippedPrismaticCoreIds, CosmeticCategory.CORE)
        val coreIds = cores.flatMap { it.regularIds } + prismCores
        val visibleCore = when {
            legacy -> save.coreSkinId.takeIf { it in coreIds } ?: coreIds.firstOrNull().orEmpty()
            owned(save.coreSkinId, CosmeticCategory.CORE) -> save.coreSkinId
            else -> ""
        }
        fun appearance(id: String, category: CosmeticCategory, starter: String) =
            id.takeIf { owned(it, category) } ?: starter.takeIf { isStarterGift(save, it) }.orEmpty()
        val wall = appearance(save.wallSkinId, CosmeticCategory.WALL, "wall_titan")
        val left = save.mercLeftId.takeIf { owned(it, CosmeticCategory.MERC) }.orEmpty()
        val right = save.mercRightId.takeIf { it != left && owned(it, CosmeticCategory.MERC) }.orEmpty()
        val wallIds = if (legacy) listOfNotNull(wall.takeIf { it.isNotEmpty() }) else activeWallStars(save).keys.toList().ifEmpty {
            // A deliberately cleared loadout stays empty. Recover an invalid old single-wall save.
            if (isStarterGift(save, "wall_titan") && save.activeWallId.isNotBlank() && save.additionalWallIds.isEmpty()) listOf("wall_titan") else emptyList()
        }
        return save.copy(
            commanderSkinId = appearance(save.commanderSkinId, CosmeticCategory.COMMANDER, "cmd_dawn"),
            gunSkinId = appearance(save.gunSkinId, CosmeticCategory.GUN, "gun_amber"),
            mercLeftId = left,
            mercRightId = right,
            coreSkinId = visibleCore,
            wallSkinId = wall,
            activeWallId = wallIds.firstOrNull().orEmpty(),
            additionalWallIds = wallIds.drop(1),
            equippedCoreGroups = cores,
            equippedPrismaticCoreIds = prismCores,
            equippedSkinGroups = groups(save.equippedSkinGroups, CosmeticCategory.COMMANDER),
            equippedPrismaticSkinIds = prisms(save.equippedPrismaticSkinIds, CosmeticCategory.COMMANDER),
        )
    }

    /** Rule 9 exact Mech loadout sanitizer: max 3 mechs AND strictly max 1 Prismatic mech! (Disabled in Free Trial edition!) */
    fun sanitizeEquippedMechs(ids: List<String>): List<String> {
        if (BuildConfig.OFFLINE_ONLY) return emptyList()
        val result = mutableListOf<String>()
        var prismaticCount = 0
        for (id in ids.distinct()) {
            if (result.size >= 3) break
            val item = cosmetics.firstOrNull { it.id == id && it.category == CosmeticCategory.MECH } ?: continue
            if (item.isPrismatic) {
                if (prismaticCount >= 1) continue
                prismaticCount++
            }
            result.add(id)
        }
        return result.ifEmpty { listOf("mech_titan") }
    }

    /** Exact 12 Base Defense Skills (Lv.9–108) straight from final_unified.json -> defense_skills! */
    val defenseSkills: List<DefenseSkillSpec> = listOf(
        DefenseSkillSpec(9, "爆破地雷", "开局在防线前布置爆破地雷，触发造成 900% 攻击力伤害"),
        DefenseSkillSpec(18, "防线减伤", "防线受到伤害固定降低 7 点"),
        DefenseSkillSpec(27, "地雷燃烧", "爆破地雷爆炸后产生燃烧区，每秒 350% 伤害持续 5s"),
        DefenseSkillSpec(36, "近战反伤", "近战攻墙有 12% 概率反伤自身攻击力 60%"),
        DefenseSkillSpec(45, "子弹反弹", "防线受远程攻击有 12% 概率直接反弹子弹"),
        DefenseSkillSpec(54, "概率免伤", "防线受击有 6% 概率将本次伤害归零"),
        DefenseSkillSpec(63, "绞肉机", "怪物贴墙触发绞肉机（40s 冷却，200% 伤害）"),
        DefenseSkillSpec(72, "受击易伤", "攻击防线的怪物受伤害 +12%，持续 2s"),
        DefenseSkillSpec(81, "绞肉流血", "绞肉机命中施加流血，每秒 60% 攻持续 12s"),
        DefenseSkillSpec(90, "防线传送", "攻墙怪物 8% 概率向后传送 300 距（对精英/首领同样生效！）"),
        DefenseSkillSpec(99, "永久白磷弹", "开局在防线前释放永久白磷火区，每 2s 造成 35% 伤害"),
        DefenseSkillSpec(108, "白磷间歇爆炸", "永久白磷区每隔 4s 间歇引爆，每次造成 55% 伤害"),
    )

    /** All 16 Authentic Standard Mech Chip Sets from data/final_unified.json -> chips (100% original skill nicknames)! */
    val mechChipSets: List<MechChipSetSpec> = listOf(
        MechChipSetSpec("chip_status", "异常芯片", "2件：敌人身上每种负面状态增伤 +3%（上限 +12%）", "4件：目标生命每降低 5%，机甲伤害 +1%"),
        MechChipSetSpec("chip_momentum", "破势芯片", "2件：目标生命 >70% 时机甲伤害 +20%", "4件：目标生命每降低 5%，机甲伤害 +1%"),
        MechChipSetSpec("chip_nirvana", "涅槃芯片", "2件：机甲退场时若城墙血量 <50% 则回复 15% 最大耐久", "4件：局内等级 ≥12 级时，机甲伤害 +40%"),
        MechChipSetSpec("chip_pyro", "火匠芯片", "2件：机甲命中附加重伤，削减 20% 回血效率", "4件：每升级 2 次星火熔爆弹，机甲伤害 +8%"),
        MechChipSetSpec("chip_frost", "冰霜芯片", "2件：防线每减少 10% 生命，机甲伤害 +2%", "4件：每升级 2 次霜陨液氮锥，机甲伤害 +8%"),
        MechChipSetSpec("chip_lightning", "闪电芯片", "2件：机甲造成破甲，受击目标承伤 +15%", "4件：每升级 2 次天穹雷矛，机甲伤害 +8%"),
        MechChipSetSpec("chip_armor", "装甲芯片", "2件：每释放 1 次主动技能，机甲伤害 +5%", "4件：每升级 2 次铁壁碾压车，机甲伤害 +8%"),
        MechChipSetSpec("chip_focus", "聚能芯片", "2件：机甲在场每过 3 秒增伤 +3%（上限 +20%）", "4件：每升级 2 次裂星光刃束，机甲伤害 +8%"),
        MechChipSetSpec("chip_converge", "聚合芯片", "2件：每击杀 15 只怪物机甲伤害 +1%", "4件：每升级 1 次天眼追踪束，机甲伤 +5% 且附带 1% 能量生命伤害"),
        MechChipSetSpec("chip_bombard", "轰炸芯片", "2件：目标每损失 5% 生命，机甲伤害 +1%", "4件：每升级 1 次星舰天火雨，机甲伤 +5% 且附带 1% 物理生命伤害"),
        MechChipSetSpec("chip_blizzard", "冰暴芯片", "2件：对同一目标连击叠伤 +1%/次（上限 +20%）", "4件：每升级 1 次极寒霜域，机甲伤 +5% 且附带 1% 冰系生命伤害"),
        MechChipSetSpec("chip_windpress", "风压芯片", "2件：机甲击杀敌人缩减技能冷却 5%（1s 冷却）", "4件：每升级 1 次引力飓风眼，机甲伤 +5% 且附带 1% 风系生命伤害"),
        MechChipSetSpec("chip_windblade", "风刃芯片", "2件：斩杀生命 <10% 的普通怪物（限面板攻击力10000倍，不含精英/首领）", "4件：每升级 2 次疾风月牙斩，机甲伤害 +8%"),
        MechChipSetSpec("chip_blade", "刀刃芯片", "2件：机甲在场每过 1 秒增伤 +1%", "4件：每升级 1 次蜂巢巡航机，机甲伤 +5% 且附带 1% 物理生命伤害"),
        MechChipSetSpec("chip_inferno", "烈火芯片", "2件：击杀给予城墙 1% 护盾（上限 30% 最大血量）", "4件：每升级 1 次赤焰火油瓶，机甲伤 +5% 且附带 1% 火系生命伤害"),
        MechChipSetSpec("chip_current", "电流芯片", "2件：机甲命中附加 1 秒沉默", "4件：每升级 1 次雷霆弹跳球，机甲伤 +5% 且附带 1% 电系生命伤害"),
    )

    val starterUnlockedCosmetics: Set<String> = if (BuildConfig.OFFLINE_ONLY) {
        setOf("cmd_dawn", "gun_amber", "core_thermo", "merc_iron", "merc_layla", "wall_titan")
    } else {
        setOf("cmd_dawn", "gun_amber", "core_thermo", "merc_iron", "merc_layla", "mech_titan", "wall_titan")
    }

    /** Active cosmetic catalog for the current edition (excludes Mech items in Free Trial edition). */
    val activeCosmetics: List<CosmeticItem> by lazy {
        if (BuildConfig.OFFLINE_ONLY) cosmetics.filter { it.category != CosmeticCategory.MECH } else cosmetics
    }

    val wallMechanisms: List<WallMechanismSpec> = listOf(
        WallMechanismSpec("shield", "等离子免疫护盾", unlockWallLevel = 2, summary = "开局获得能量护盾，并免疫前 1+Lv/2 次攻墙伤害且电弧反击"),
        WallMechanismSpec("repair", "纳米自动维修车", unlockWallLevel = 5, summary = "战斗中每 5 秒自动回复城墙 1.0%+Lv×0.35% 最大耐久"),
        WallMechanismSpec("thorns", "高压反伤电网", unlockWallLevel = 8, summary = "敌军攻墙立即反弹 120%+Lv×35% 攻击力电伤并附加 2s 麻痹易伤"),
        WallMechanismSpec("repulsor", "脉冲推斥救场炮", unlockWallLevel = 12, summary = "城墙血量首次跌破 60%/30% 自动释放全宽冲击波击退并冻结贴墙怪潮"),
    )

    val chapterStarChests: List<ChapterStarChestSpec> = listOf(
        ChapterStarChestSpec(5, "5★ 铜星补给箱", gold = 4200, diamonds = 40, manuals = 6, blueprints = 6, wallMaterials = 10, potions = 0, brilliantKeys = 0, guaranteedGemRarity = 3),
        ChapterStarChestSpec(10, "10★ 银星战备箱", gold = 7800, diamonds = 90, manuals = 10, blueprints = 12, wallMaterials = 16, potions = 2, brilliantKeys = 1, guaranteedGemRarity = 4),
        ChapterStarChestSpec(15, "15★ 传说金星箱", gold = 14500, diamonds = 180, manuals = 15, blueprints = 20, wallMaterials = 24, potions = 4, brilliantKeys = 1, guaranteedGemRarity = 5),
    )

    fun shardsRequiredForNextStar(currentStar: Int): Int = when (currentStar) {
        0 -> 10
        1 -> 15
        2 -> 25
        3 -> 40
        4 -> 60
        else -> 999
    }

    fun isStarterGift(save: PlayerSaveState, id: String): Boolean =
        (id == "cmd_dawn" && save.rookieDawnGift) || (save.starterCollectionGranted && id in starterUnlockedCosmetics)

    fun cosmeticStar(save: PlayerSaveState, id: String): Int =
        save.cosmeticStars[id] ?: if (isStarterGift(save, id)) 1 else 0

    fun isCosmeticUnlocked(save: PlayerSaveState, id: String): Boolean =
        cosmeticStar(save, id) >= 1

    fun skillUpgradeGoldCost(lv: Int): Int = 380 + lv * 340
    fun skillUpgradeManualCost(lv: Int): Int = if (lv < 6) 1 else 2 + (lv - 6) / 4

    // Indexed by the current level. The last entry pays for Lv.30 -> Lv.31.
    private val skillFragmentCosts = intArrayOf(
        5, 10, 15, 20, 25, 30, 35, 40, 45, 50,
        60, 70, 80, 90, 100, 120, 140, 160, 180, 200,
        230, 260, 300, 350, 400, 450, 500, 600, 700, 850, 1_000,
    )

    fun skillUpgradeFragmentCost(lv: Int): Int = skillFragmentCosts.getOrNull(lv) ?: 0

    internal fun initialSkillFragments(commanderLevel: Int, levels: Map<String, Int>): Map<String, Int> =
        buildMap {
            for (skill in skills) {
                val cost = skillUpgradeFragmentCost(levels[skill.id] ?: 0)
                if (cost > 0 && isSkillUnlocked(commanderLevel, skill.id)) put(skill.id, cost)
            }
        }

    fun canUpgradeSkill(save: PlayerSaveState, skillId: String): Boolean {
        val lv = save.skillLevels[skillId] ?: 0
        return isSkillUnlocked(save.commanderLevel, skillId) && lv in skillFragmentCosts.indices &&
            save.gold >= skillUpgradeGoldCost(lv) && save.manuals >= skillUpgradeManualCost(lv) &&
            (save.skillFragments[skillId] ?: 0) >= skillUpgradeFragmentCost(lv)
    }

    fun upgradeSkill(save: PlayerSaveState, skillId: String): PlayerSaveState {
        if (!canUpgradeSkill(save, skillId)) return save
        val lv = save.skillLevels[skillId] ?: 0
        val remaining = save.skillFragments.getValue(skillId) - skillUpgradeFragmentCost(lv)
        return save.copy(
            gold = save.gold - skillUpgradeGoldCost(lv),
            manuals = save.manuals - skillUpgradeManualCost(lv),
            skillLevels = save.skillLevels + (skillId to lv + 1),
            skillFragments = save.skillFragments + (skillId to remaining),
        )
    }

    fun wallUpgradeGoldCost(wallLv: Int): Int = 900 + wallLv * 480
    fun wallUpgradeMatCost(wallLv: Int): Int = 2 + wallLv / 3
    fun wallMechUpgradeGoldCost(mechLv: Int): Int = 1200 + mechLv * 650
    fun wallMechUpgradeMatCost(mechLv: Int): Int = 3 + mechLv * 2

    fun chapterStars(save: PlayerSaveState, chapterIndex: Int): Int {
        val startStage = (chapterIndex - 1) * 5 + 1
        val endStage = (startStage + 4).coerceAtMost(stages.size)
        var sum = 0
        for (id in startStage..endStage) sum += (save.stageStars[id] ?: 0).coerceIn(0, 3)
        return sum
    }

    /** Total stars earned across all 150 campaign stages (0..450★). */
    fun totalCampaignStars(save: PlayerSaveState): Int =
        save.stageStars.values.sumOf { it.coerceIn(0, 3) }

    val sideModeTierCap: Int get() = (stages.size + 9) / 10

    /** Dynamic Side-Mode Tier (T1..T15) scaling Elite / Fog Maze / Trial difficulty & gem drop rarity with campaign progress! */
    fun sideModeTier(save: PlayerSaveState): Int {
        val highestCleared = save.stageStars.filterValues { it > 0 }.keys.maxOrNull() ?: 0
        return (1 + highestCleared / 10).coerceIn(1, sideModeTierCap)
    }

    /** 10-Stage Milestone Ticket or Shard Rewards (Stages 10, 20, ..., 150). */
    val milestoneStages: List<Int> = (10..150 step 10).toList()

    /** Pity thresholds are shared as constants, each supply banner tracks its own draws. */
    const val PITY_LEGENDARY_THRESHOLD = 100
    const val PITY_MYTHIC_THRESHOLD = 300

    /** Index is rarity. Star diamonds stop at yellow. Only brilliant keys can draw red or supreme. */
    private val normalGemPercents = listOf(0, 0, 52, 32, 15, 1, 0, 0)
    private val brilliantGemPercents = listOf(0, 0, 0, 76, 15, 5, 3, 1)
    private fun gemPercents(brilliant: Boolean) = if (brilliant) brilliantGemPercents else normalGemPercents

    fun gemRateLabel(brilliant: Boolean): String {
        val names = listOf("", "", "绿", "蓝", "紫", "黄", "红", "至尊")
        val odds = gemPercents(brilliant)
        return odds.indices.filter { odds[it] > 0 }.joinToString(" ") { "${names[it]}${odds[it]}%" }
    }

    fun rollGemChest(brilliant: Boolean, roll01: Float): Int {
        val odds = gemPercents(brilliant)
        var cumulative = 0
        val roll = roll01.coerceIn(0f, 0.99999994f)
        for (rarity in 7 downTo 2) {
            cumulative += odds[rarity]
            if (roll < cumulative / 100f) return rarity
        }
        error("宝石箱概率配置必须为 100%")
    }

    // Non-gem supply banners have a separate distribution.
    const val CHEST_RATE_SUPREME = 0.0008f    // 至尊 r7: 0.08%
    const val CHEST_RATE_MYTHIC = 0.0022f     // 绝世红 r6: 0.22%
    const val CHEST_RATE_LEGENDARY = 0.0070f  // 传说黄 r5: 0.70%
    const val CHEST_RATE_EPIC = 0.0900f       // 史诗紫 r4: 9.00%
    const val CHEST_RATE_RARE = 0.3200f       // 精良蓝 r3: 32.00%

    // Brilliant Key chest probabilities — still strictly < 1% per high tier, slightly better odds!
    const val BRILLIANT_RATE_SUPREME = 0.0018f    // 至尊 r7: 0.18%
    const val BRILLIANT_RATE_MYTHIC = 0.0042f     // 绝世红 r6: 0.42%
    const val BRILLIANT_RATE_LEGENDARY = 0.0090f  // 传说黄 r5: 0.90%

    /** Pure deterministic rarity resolver for Supply Chests (used by ViewModel and audited by JUnit tests). */
    fun rollChestRarity(useBrilliant: Boolean, roll01: Float): Int {
        val r = roll01.coerceIn(0f, 0.999999f)
        return if (useBrilliant) {
            when {
                r < BRILLIANT_RATE_SUPREME -> 7
                r < BRILLIANT_RATE_SUPREME + BRILLIANT_RATE_MYTHIC -> 6
                r < BRILLIANT_RATE_SUPREME + BRILLIANT_RATE_MYTHIC + BRILLIANT_RATE_LEGENDARY -> 5
                else -> 4
            }
        } else {
            when {
                r < CHEST_RATE_SUPREME -> 7
                r < CHEST_RATE_SUPREME + CHEST_RATE_MYTHIC -> 6
                r < CHEST_RATE_SUPREME + CHEST_RATE_MYTHIC + CHEST_RATE_LEGENDARY -> 5
                r < CHEST_RATE_SUPREME + CHEST_RATE_MYTHIC + CHEST_RATE_LEGENDARY + CHEST_RATE_EPIC -> 4
                r < CHEST_RATE_SUPREME + CHEST_RATE_MYTHIC + CHEST_RATE_LEGENDARY + CHEST_RATE_EPIC + CHEST_RATE_RARE -> 3
                else -> 2
            }
        }
    }

    /** Enforces unique affixKind per EquipSlot: keeps first occurrence of each affixKey and returns overflow for gemBag. */
    fun deduplicateSlotGems(list: List<GemItem>): Pair<List<GemItem>, List<GemItem>> {
        val seen = mutableSetOf<String>()
        val kept = mutableListOf<GemItem>()
        val overflow = mutableListOf<GemItem>()
        list.forEach { g ->
            if (seen.add(g.affixKey) && kept.size < 5) {
                kept.add(g.copy(colIndex = kept.size))
            } else {
                overflow.add(g.copy(colIndex = -1))
            }
        }
        return kept to overflow
    }

    /** Minimum gem rarity eligible for refining: strictly Yellow (r5 传说) and above! */
    const val MIN_REFINE_RARITY = 5

    /** Shared by the action button, rare-effect confirmation and every committed roll. */
    fun refineStoneCost(rarity: Int): Int = when (rarity) {
        5 -> 6
        6 -> 12
        7 -> 20
        else -> -1
    }

    fun canRefineRarity(rarity: Int): Boolean = refineStoneCost(rarity) > 0

    data class GemRefineOutcome(
        val success: Boolean,
        val errorMessage: String? = null,
        val updatedSave: PlayerSaveState,
        val pendingRefine: PendingRefine? = null,
        val guardGem: GemItem? = null,
    )

    /** Do not let older socket actions bypass the all-presets restriction. */
    fun applyPermanentGemRefine(
        save: PlayerSaveState,
        presetIndex: Int,
        slot: EquipSlot,
        colIndex: Int,
        rng: kotlin.random.Random = kotlin.random.Random.Default,
        prevRollNonce: Int = 0,
        prevRollCount: Int = 0,
        confirmed: Boolean = false,
    ): GemRefineOutcome {
        val curList = save.gemPresets.getOrNull(presetIndex)?.get(slot)
            ?: return GemRefineOutcome(false, "未找到选中宝石", save)
        val g = curList.getOrNull(colIndex)
            ?: return GemRefineOutcome(false, "未找到选中宝石", save)
        return refineByUid(save, g, GemPosition(presetIndex, slot, colIndex), confirmed, rng, prevRollNonce, prevRollCount)
    }

    /** Full result pool shared by synthesis and rerolls, before excluding the old affix. */
    internal fun gemAffixesFor(slot: EquipSlot, rarity: Int): List<GemAffixTemplate> =
        affixPool.filter { it.slot == slot && rarity in it.minRarity..it.maxRarity &&
            (it.valuesByRarity.isEmpty() || rarity in it.valuesByRarity) }

    /** Validate the displayed gem on every tap, including a confirmation or a repeat. No temporary socket. */
    internal fun refineOwnedGem(
        save: PlayerSaveState,
        shown: GemItem,
        previous: PendingRefine? = null,
        confirmed: Boolean = false,
        rng: kotlin.random.Random = kotlin.random.Random.Default,
    ): GemRefineOutcome {
        if (previous != null && previous.committedGem != shown) {
            return GemRefineOutcome(false, "宝石状态已改变，请重新选择", save)
        }
        return refineByUid(save, shown, null, confirmed, rng, previous?.rollNonce ?: 0, previous?.rollCount ?: 0)
    }

    internal fun refineByUid(
        save: PlayerSaveState,
        shown: GemItem,
        socket: GemPosition?,
        confirmed: Boolean,
        rng: kotlin.random.Random,
        prevRollNonce: Int,
        prevRollCount: Int,
        weights: Map<String, Double>? = GemPlanData.weights[shown.rarity]?.get(shown.slot),
    ): GemRefineOutcome {
        val uid = shown.uid
        if (uid.isBlank()) return GemRefineOutcome(false, "宝石缺少编号，无法洗练", save)
        if (socket != null || GemInventory.isEquipped(save, uid)) {
            return GemRefineOutcome(false, "请先从全部方案卸下这颗宝石，再进行洗练", save)
        }
        // Distinct copies of the same effect are independent. A duplicate UID is ambiguous.
        val g = save.gemBag.singleOrNull { it.uid == uid }
            ?: return GemRefineOutcome(false, "未找到唯一的背包宝石，请重新选择", save)
        if (g.locked) return GemRefineOutcome(false, "该宝石已锁定，请先解锁再洗练", save)
        if (g != shown) return GemRefineOutcome(false, "宝石状态已改变，请重新选择", save)
        val cost = refineStoneCost(g.rarity)
        if (cost <= 0) {
            return GemRefineOutcome(false, "仅限黄色（传说）及以上宝石可洗练！", save)
        }
        if (save.potions < cost) {
            return GemRefineOutcome(
                false,
                "洗练水不足（${rarityLabelShort(g.rarity)}需 $cost 个，当前 ${save.potions} 个）",
                save,
            )
        }
        if (!confirmed && GemInventory.needsRefineConfirmation(save, g)) {
            // The fresh object identifies this particular confirmation even after cancelling and reopening it.
            return GemRefineOutcome(false, updatedSave = save, guardGem = g.copy())
        }
        val pool = gemAffixesFor(g.slot, g.rarity).filterNot { it.key == g.affixKey }
        if (pool.isEmpty()) {
            return GemRefineOutcome(false, "没有其他可洗练的词条，未消耗洗练水", save)
        }
        val chances = if (weights != null) GemTuning.weightedDistribution(pool, weights)
            else GemPlanData.odds[g.rarity]?.get(g.slot)?.let { GemTuning.distribution(pool, it) }
        val rolled = if (chances == null) RefineOdds.choose(pool, rng)
            else GemTuning.draw(pool, chances, rng)
                ?: return GemRefineOutcome(false, "当前洗练配置中没有可用词条，未消耗洗练水", save)
        val committed = createGemFromTemplate(rolled, g.rarity, g.uid, g.colIndex, g.locked)

        // Build 14 authentic slot-matched reel samples ending cleanly on the permanently committed affix!
        val reel = if (chances == null) pool else pool.filter { it.key in chances }
        val decoPool = reel.filter { it.key != rolled.key }.ifEmpty { reel }
        val samples = buildList {
            add(g.fullName)
            repeat(13) {
                val pick = decoPool[rng.nextInt(decoPool.size)]
                add(createGemFromTemplate(pick, g.rarity, "reel_$it", -1, false).fullName)
            }
            add(committed.fullName)
        }

        val nextSave = save.copy(
            potions = save.potions - cost,
            gemBag = save.gemBag.map { if (it.uid == uid) committed else it },
        )
        val record = PendingRefine(
            presetIndex = -1,
            slot = g.slot,
            colIndex = -1,
            oldGem = g,
            committedGem = committed,
            newAffixKey = committed.affixKey,
            newShortLabel = committed.displayLabel,
            newFullName = committed.fullName,
            newValue = committed.value,
            newSecondaryValue = committed.secondaryValue,
            newRollTier = committed.rollTier,
            newIsCore = committed.isCore,
            stoneCost = cost,
            rollNonce = prevRollNonce + 1,
            rollCount = prevRollCount + 1,
            reelSamples = samples,
        )
        return GemRefineOutcome(true, null, nextSave, record)
    }

    private fun rarityLabelShort(rarity: Int): String = when (rarity) {
        5 -> "黄色·传说"
        6 -> "红色·绝世"
        7 -> "至尊"
        else -> "低阶"
    }

    /** Minimum rarity required for an affix to roll naturally or via refine (strictly driven by final_unified.json). */
    fun minRarityForAffix(affixKey: String): Int = affixByKey[affixKey]?.minRarity ?: 1

    /** Maximum rarity at which an affix exists in final_unified.json (e.g. lvup_heal_wall only rolls r1..r4). */
    fun maxRarityForAffix(affixKey: String): Int = affixByKey[affixKey]?.maxRarity ?: 7

    /** 7-tier rarity scaling multiplier fallback for legacy custom templates. */
    fun gemRarityScale(rarity: Int): Float = when (rarity.coerceIn(1, 7)) {
        1 -> 0.35f
        2 -> 0.50f
        3 -> 0.70f
        4 -> 1.00f
        5 -> 1.45f
        6 -> 2.10f
        else -> 3.00f
    }

    /**
     * Weighted random affix picker using authentic 4-tier probabilities:
     * NORMAL (100) >> ADVANCED (28) >> RARE (6.5) >> ULTRA_RARE (2.5, e.g. %HP / Teleport / Instakill).
     */
    fun pickWeightedAffix(
        candidates: List<GemAffixTemplate>,
        rng: kotlin.random.Random = kotlin.random.Random.Default,
    ): GemAffixTemplate {
        require(candidates.isNotEmpty()) { "pickWeightedAffix requires non-empty candidates" }
        var totalWeight = 0.0
        for (c in candidates) totalWeight += c.rollWeight.toDouble().coerceAtLeast(0.05)
        var needle = rng.nextDouble() * totalWeight
        for (c in candidates) {
            needle -= c.rollWeight.toDouble().coerceAtLeast(0.05)
            if (needle <= 0.0) return c
        }
        return candidates.last()
    }

    /** Builds a real GemItem using the EXACT current-rarity value & description from final_unified.json (ZERO other-tier leaks!). */
    fun createGemFromTemplate(
        tmpl: GemAffixTemplate,
        rarity: Int,
        uid: String,
        colIndex: Int = -1,
        locked: Boolean = false,
    ): GemItem {
        val r = rarity.coerceIn(1, 7)
        val availableKeys = tmpl.valuesByRarity.keys
        val resolvedR = when {
            r in availableKeys -> r
            availableKeys.isNotEmpty() -> availableKeys.filter { it <= r }.maxOrNull() ?: availableKeys.min()
            else -> r
        }
        val exactVal = tmpl.valuesByRarity[resolvedR] ?: (tmpl.baseValue * gemRarityScale(r))
        val exactSec = tmpl.secondaryByRarity[resolvedR] ?: 0f
        val shortTitle = tmpl.shortLabelByRarity[resolvedR] ?: tmpl.shortLabel
        val exactDesc = tmpl.effectTextByRarity[resolvedR] ?: tmpl.fullName
        val isHighTierCore = tmpl.rollTier == GemRollTier.ULTRA_RARE ||
            (tmpl.rollTier == GemRollTier.RARE && r >= 5) ||
            (tmpl.isCore && r >= 5)
        return GemItem(
            uid = uid,
            slot = tmpl.slot,
            colIndex = colIndex,
            rarity = r,
            affixKey = tmpl.key,
            shortLabel = shortTitle,
            fullName = exactDesc,
            value = exactVal,
            secondaryValue = exactSec,
            isCore = isHighTierCore,
            rollTier = tmpl.rollTier,
            locked = locked,
        )
    }

    /** Rolls an authentic GemItem respecting exact minRarity..maxRarity gates & 4-tier weighted drop rates! */
    fun rollGem(
        rarity: Int,
        slotFilter: EquipSlot? = null,
        uid: String = "gem_${System.currentTimeMillis()}_${kotlin.random.Random.nextInt(99999)}",
        rng: kotlin.random.Random = kotlin.random.Random.Default,
    ): GemItem {
        val r = rarity.coerceIn(1, 7)
        val candidates = affixPool.filter { af ->
            (slotFilter == null || af.slot == slotFilter) &&
                r in af.minRarity..af.maxRarity
        }.ifEmpty {
            affixPool.filter { af ->
                (slotFilter == null || af.slot == slotFilter) && r >= af.minRarity
            }.ifEmpty {
                affixPool.filter { slotFilter == null || it.slot == slotFilter }
            }
        }
        val chosen = pickWeightedAffix(candidates, rng)
        return createGemFromTemplate(chosen, r, uid)
    }

    val gachaBanners: List<GachaBanner> = listOf(
        GachaBanner("gem", "星核宝石箱", "核心毕业宝石主卡池", "art/chests/gem.png", 180, 1620, AppColors.rarityColor(4), "产出全 6 部位宝石（含黄阶起步秒杀/传送核心）。普通最高黄 · ${gemRateLabel(false)}。璀璨 · ${gemRateLabel(true)}。"),
        GachaBanner("gear", "泰坦军工补给箱", "高阶护甲与基建耗材", "art/chests/gear.png", 150, 1350, AppColors.keplerAmber, "产出大量装备图纸、城墙基建耗材、技能手册、专属技能碎片与洗练水。高阶爆率：黄 0.70% · 红 0.22% · 至尊 0.08%。"),
        GachaBanner("skin", "先锋幻形秘藏", "枪械 / 佣兵 / 养成材料", "art/chests/skin.png", 260, 2340, AppColors.factionVoid, "每抽有 5% 概率获得佣兵碎片，包含阿铁、蕾拉。每 20 抽另送 5 片佣兵自选碎片，同名 10 片解锁。"),
    )

    val fogMazeNodes: List<FogMazeNode> = listOf(
        FogMazeNode("start", 0, "✓ 入口", "start", "已登舰进入迷雾星区", listOf("n2a", "n2b")),
        FogMazeNode("n2a", 1, "⚔ 精英", "elite", "精英遭遇战 · 掉落紫宝石与迷宫币 +320", listOf("n3a", "n3b")),
        FogMazeNode("n2b", 1, "✦ 遗物", "relic", "星舰遗物舱 · 免费三选一永久增益", listOf("n3b")),
        FogMazeNode("n3a", 2, "✚ 补给", "heal", "纳米维修站 · 回复城墙 35% 耐久", listOf("boss")),
        FogMazeNode("n3b", 2, "◆ 商店", "shop", "黑市商人 · 迷宫币兑换核心词条", listOf("boss")),
        FogMazeNode("boss", 3, "♛ 首领", "boss", "迷雾霸主 · 深渊领主·泽洛斯（必掉洗练水×3）", emptyList()),
    )

    fun defaultTasks(save: PlayerSaveState): List<TaskItem> {
        val equippedGems = save.gemPresets.getOrNull(save.activePreset).orEmpty().values.sumOf { it.size }
        val maxGearLv = save.equipSlots.values.maxOfOrNull { it.level } ?: 0
        val maxSkillLv = save.skillLevels.values.maxOfOrNull { it } ?: 0
        val maxCleared = save.stageStars.keys.maxOrNull() ?: 0
        return listOf(
            TaskItem("t_daily_clear", "完成 1 场星港防线战斗", "新兵", save.battlesPlayed.coerceAtMost(1), 1, "星币×3,000 · 钻×60 · 钥匙×1", 3000, 60, "t_daily_clear" in save.claimedTaskIds),
            TaskItem("t_daily_chest", "在补给宝箱完成 1 次开箱", "新兵", save.chestsOpened.coerceAtMost(1), 1, "星币×2,500 · 钻×50 · 洗练水×1", 2500, 50, "t_daily_chest" in save.claimedTaskIds),
            TaskItem("t_daily_kill", "累计消灭 150 只异星入侵者", "新兵", save.totalKills.coerceIn(0, 150), 150, "星币×5,000 · 钻×80 · 基建×8", 5000, 80, "t_daily_kill" in save.claimedTaskIds),
            TaskItem("t_rookie_gem", "在宝石矩阵镶嵌 3 颗星核宝石", "新兵", equippedGems.coerceAtMost(3), 3, "星币×3,500 · 钻×100", 3500, 100, "t_rookie_gem" in save.claimedTaskIds),
            TaskItem("t_rookie_gear", "将任意 1 件装备强化至 +3", "新兵", maxGearLv.coerceAtMost(3), 3, "星币×4,000 · 钻×100", 4000, 100, "t_rookie_gear" in save.claimedTaskIds),
            TaskItem("t_rookie_skill", "将任意 1 项技能升级至 Lv.2", "新兵", maxSkillLv.coerceAtMost(2), 2, "星币×4,000 · 钻×100", 4000, 100, "t_rookie_skill" in save.claimedTaskIds),
            TaskItem("t_ach_ch1", "通关第 1 关 · 赤砂前哨", "成就", maxCleared.coerceAtMost(1), 1, "星币×5,000 · 钻×120", 5000, 120, "t_ach_ch1" in save.claimedTaskIds),
            TaskItem("t_ach_ch10", "通关第 10 关 · 裂隙中枢", "成就", maxCleared.coerceAtMost(10), 10, "星币×12,000 · 钻×300", 12000, 300, "t_ach_ch10" in save.claimedTaskIds),
            TaskItem("t_ach_ch25", "突破第 25 关（第二幕环境词缀）", "成就", maxCleared.coerceAtMost(25), 25, "星币×25,000 · 钻×500 · 璀璨钥匙×1", 25000, 500, "t_ach_ch25" in save.claimedTaskIds),
            TaskItem("t_ach_ch50", "攻克第 50 关 · 首遇双王降临", "成就", maxCleared.coerceAtMost(50), 50, "星币×50,000 · 钻×900 · 璀璨钥匙×2", 50000, 900, "t_ach_ch50" in save.claimedTaskIds),
            TaskItem("t_ach_ch75", "攻克第 75 关 · 极境双词缀", "成就", maxCleared.coerceAtMost(75), 75, "星币×80,000 · 钻×1,400 · 璀璨钥匙×3", 80000, 1400, "t_ach_ch75" in save.claimedTaskIds),
            TaskItem("t_ach_ch150", "通关第 150 关", "终局", maxCleared.coerceAtMost(150), 150, "星币×300,000 · 钻×4,500", 300000, 4500, "t_ach_ch150" in save.claimedTaskIds),
            TaskItem("t_ach_ch100", "通关第 100 关", "成就", maxCleared.coerceAtMost(100), 100, "星币×200,000 · 钻×3,000 · 璀璨钥匙×3", 200000, 3000, "t_ach_ch100" in save.claimedTaskIds),
            TaskItem("t_ach_endless30", "无尽防线坚守至第 30 波", "终局", save.endlessBestWave.coerceAtMost(30), 30, "星币×45,000 · 钻×800 · 洗练水×5", 45000, 800, "t_ach_endless30" in save.claimedTaskIds),
        )
    }

    /** Aggregated result for one-tap Claim All across Tasks, Codex, Chapter Star Chests & Milestone Chests. */
    data class BatchClaimSummary(
        val updatedSave: PlayerSaveState,
        val claimedCount: Int,
        val taskCount: Int = 0,
        val treasureTicketGain: Int = 0,
        val forgePointsGain: Int = 0,
        val codexCount: Int = 0,
        val chapterChestCount: Int = 0,
        val milestoneCount: Int = 0,
        val goldGain: Int = 0,
        val diamondGain: Int = 0,
        val supplyKeysGain: Int = 0,
        val brilliantKeysGain: Int = 0,
        val potionsGain: Int = 0,
        val manualsGain: Int = 0,
        val blueprintsGain: Int = 0,
        val wallMaterialsGain: Int = 0,
        val gemsGained: List<GemItem> = emptyList(),
        val activityWalls: List<CosmeticItem> = emptyList(),
        val activityGuns: Map<String, Int> = emptyMap(),
        val activityCores: Int = 0,
        val shardsCosmeticId: String? = null,
        val shardsGained: Int = 0,
        val skillFragmentsGained: Map<String, Int> = emptyMap(),
    )

    fun claimableTasks(save: PlayerSaveState): List<TaskItem> =
        defaultTasks(save).filter { !it.claimed && it.progress >= it.target }

    fun claimableCodexIds(save: PlayerSaveState): List<String> =
        enemies.map { it.id }.filter { it in save.encounteredEnemyIds && it !in save.claimedCodexIds }

    fun claimableChapterChests(save: PlayerSaveState): List<Pair<Int, ChapterStarChestSpec>> = buildList {
        val totalChapters = (stages.size + 4) / 5
        for (ch in 1..totalChapters) {
            val stars = chapterStars(save, ch)
            if (stars <= 0) continue
            chapterStarChests.forEach { spec ->
                val key = "ch${ch}_${spec.threshold}"
                if (stars >= spec.threshold && key !in save.claimedChapterChests) {
                    add(ch to spec)
                }
            }
        }
    }

    fun claimableMilestoneStages(save: PlayerSaveState): List<Int> {
        val maxCleared = save.stageStars.keys.maxOrNull() ?: 0
        return milestoneStages.filter { it <= maxCleared && it !in save.claimedMilestoneChests }
    }

    /** Same scope as the global claim button. Named chests have their own badge in the Hall. */
    fun totalClaimableRewardCount(save: PlayerSaveState): Int =
        DailyForge.readyCount(save) + claimableTasks(save).size +
            claimableCodexIds(save).size +
            claimableChapterChests(save).size

    fun claimAllReadyTasks(save: PlayerSaveState): BatchClaimSummary {
        val base = claimPermanentTasks(save)
        if (DailyForge.readyCount(base.updatedSave) == 0) return base
        val (daily, _) = DailyForge.claim(base.updatedSave)
        val week = WeeklyActivity.claim(daily)
        val credited = week.save
        val before = base.updatedSave.dailyForge
        val after = credited.dailyForge
        // Include partial payouts even if fragments remain pending under the same threshold.
        val count = before.pending.count { it !in after.pending } +
            (before.pendingWeeks.size - after.pendingWeeks.size) +
            (if (before.legacyRounds > after.legacyRounds) 1 else 0)
        if (count == 0) return base
        return base.copy(
            updatedSave = credited,
            gemsGained = credited.gemBag.drop(save.gemBag.size),
            activityWalls = week.walls,
            activityGuns = WeeklyActivity.gunGains(save, credited),
            activityCores = credited.universalStarCores - save.universalStarCores,
            claimedCount = base.claimedCount + count,
            taskCount = base.taskCount + count,
            treasureTicketGain = credited.treasureTickets - save.treasureTickets,
            forgePointsGain = credited.dailyForge.lifetimeForgePoints - save.dailyForge.lifetimeForgePoints,
            goldGain = credited.gold - save.gold,
            potionsGain = credited.potions - save.potions,
            manualsGain = credited.manuals - save.manuals,
            blueprintsGain = credited.blueprints - save.blueprints,
            wallMaterialsGain = credited.wallMaterials - save.wallMaterials,
            skillFragmentsGained = credited.skillFragments.mapValues { (id, n) ->
                n - (save.skillFragments[id] ?: 0)
            }.filterValues { it > 0 },
        )
    }

    private fun claimPermanentTasks(save: PlayerSaveState): BatchClaimSummary {
        val ready = claimableTasks(save)
        if (ready.isEmpty()) return BatchClaimSummary(updatedSave = save, claimedCount = 0)
        var goldAdd = 0
        var diaAdd = 0
        var supplyAdd = 0
        var brilliantAdd = 0
        var potionAdd = 0
        var wallMatAdd = 0
        val ids = mutableSetOf<String>()
        ready.forEach { t ->
            ids.add(t.id)
            goldAdd += t.rewardGold
            diaAdd += t.rewardDiamond
            if (t.id == "t_daily_clear") supplyAdd += 1
            brilliantAdd += when (t.id) {
                "t_ach_ch25" -> 1
                "t_ach_ch50" -> 2
                "t_ach_ch75", "t_ach_ch100" -> 3
                else -> 0
            }
            potionAdd += when (t.id) {
                "t_daily_chest" -> 1
                "t_ach_endless30" -> 5
                else -> 0
            }
            if (t.id == "t_daily_kill") wallMatAdd += 8
        }
        val next = save.copy(
            gold = save.gold + goldAdd,
            diamonds = save.diamonds + diaAdd,
            supplyKeys = save.supplyKeys + supplyAdd,
            brilliantKeys = save.brilliantKeys + brilliantAdd,
            potions = save.potions + potionAdd,
            wallMaterials = save.wallMaterials + wallMatAdd,
            claimedTaskIds = save.claimedTaskIds + ids,
        )
        return BatchClaimSummary(
            updatedSave = next,
            claimedCount = ready.size,
            taskCount = ready.size,
            goldGain = goldAdd,
            diamondGain = diaAdd,
            supplyKeysGain = supplyAdd,
            brilliantKeysGain = brilliantAdd,
            potionsGain = potionAdd,
            wallMaterialsGain = wallMatAdd,
        )
    }

    fun claimAllCodexDiamonds(save: PlayerSaveState): BatchClaimSummary {
        val readyIds = claimableCodexIds(save)
        if (readyIds.isEmpty()) return BatchClaimSummary(updatedSave = save, claimedCount = 0)
        val diaAdd = readyIds.size * 30
        val next = save.copy(
            diamonds = save.diamonds + diaAdd,
            claimedCodexIds = save.claimedCodexIds + readyIds,
        )
        return BatchClaimSummary(
            updatedSave = next,
            claimedCount = readyIds.size,
            codexCount = readyIds.size,
            diamondGain = diaAdd,
        )
    }

    fun claimAllChapterChests(
        save: PlayerSaveState,
        rng: kotlin.random.Random = kotlin.random.Random.Default,
    ): BatchClaimSummary {
        val ready = claimableChapterChests(save)
        if (ready.isEmpty()) return BatchClaimSummary(updatedSave = save, claimedCount = 0)
        var goldAdd = 0
        var diaAdd = 0
        var manAdd = 0
        var bpAdd = 0
        var matAdd = 0
        var potAdd = 0
        var brilAdd = 0
        val newKeys = mutableSetOf<String>()
        val newGems = mutableListOf<GemItem>()
        var stock = save.skillFragments
        var fragments = emptyMap<String, Int>()
        ready.forEachIndexed { idx, (ch, spec) ->
            newKeys.add("ch${ch}_${spec.threshold}")
            goldAdd += spec.gold
            diaAdd += spec.diamonds
            manAdd += spec.manuals
            bpAdd += spec.blueprints
            matAdd += spec.wallMaterials
            potAdd += spec.potions
            brilAdd += spec.brilliantKeys
            newGems.add(
                rollGem(
                    rarity = spec.guaranteedGemRarity,
                    uid = "ch_gem_${ch}_${spec.threshold}_${idx}_${rng.nextInt(999_999)}",
                    rng = rng,
                )
            )
            // A batch uses each chapter's own tier and only the stock still missing at that step.
            val drops = SkillFragmentDrops.rollChapter(save.copy(skillFragments = stock), ch, spec, rng)
            stock = SkillFragmentDrops.add(stock, drops)
            fragments = SkillFragmentDrops.add(fragments, drops)
        }
        val next = save.copy(
            gold = save.gold + goldAdd,
            diamonds = save.diamonds + diaAdd,
            manuals = save.manuals + manAdd,
            skillFragments = stock,
            blueprints = save.blueprints + bpAdd,
            wallMaterials = save.wallMaterials + matAdd,
            potions = save.potions + potAdd,
            brilliantKeys = save.brilliantKeys + brilAdd,
            gemBag = save.gemBag + newGems,
            claimedChapterChests = save.claimedChapterChests + newKeys,
        )
        return BatchClaimSummary(
            updatedSave = next,
            claimedCount = ready.size,
            chapterChestCount = ready.size,
            goldGain = goldAdd,
            diamondGain = diaAdd,
            brilliantKeysGain = brilAdd,
            potionsGain = potAdd,
            manualsGain = manAdd,
            skillFragmentsGained = fragments,
            blueprintsGain = bpAdd,
            wallMaterialsGain = matAdd,
            gemsGained = newGems,
        )
    }

    fun claimAllMilestoneChests(
        save: PlayerSaveState,
        targetCosmeticId: String,
    ): BatchClaimSummary = claimMilestoneChests(save, targetCosmeticId, null)

    fun claimMilestoneChests(
        save: PlayerSaveState,
        targetCosmeticId: String,
        onlyStage: Int?,
    ): BatchClaimSummary {
        val limit = RewardRules.milestoneBoxLimit(save, targetCosmeticId)
        val ready = claimableMilestoneStages(save)
            .filter { onlyStage == null || it == onlyStage }
            .take(limit)
        if (ready.isEmpty()) return BatchClaimSummary(updatedSave = save, claimedCount = 0)
        val cnt = ready.size
        val tickets = if (targetCosmeticId == RewardRules.TICKET_ID) cnt * RewardRules.TICKETS_PER_PICK else 0
        val shardsAdd = cnt * RewardRules.milestoneUnit(targetCosmeticId)
        val diaAdd = cnt * 180
        val potAdd = cnt * 2
        if (save.treasureTickets > Int.MAX_VALUE - tickets || save.diamonds > Int.MAX_VALUE - diaAdd ||
            save.brilliantKeys > Int.MAX_VALUE - cnt || save.potions > Int.MAX_VALUE - potAdd) {
            return BatchClaimSummary(updatedSave = save, claimedCount = 0)
        }
        val nextShards = if (shardsAdd == 0) save.cosmeticShards else save.cosmeticShards +
            (targetCosmeticId to (save.cosmeticShards.getOrDefault(targetCosmeticId, 0) + shardsAdd))
        val next = save.copy(
            diamonds = save.diamonds + diaAdd,
            brilliantKeys = save.brilliantKeys + cnt,
            potions = save.potions + potAdd,
            treasureTickets = save.treasureTickets + tickets,
            cosmeticShards = nextShards,
            claimedMilestoneChests = save.claimedMilestoneChests + ready,
        )
        return BatchClaimSummary(
            updatedSave = next,
            claimedCount = cnt,
            milestoneCount = cnt,
            diamondGain = diaAdd,
            brilliantKeysGain = cnt,
            potionsGain = potAdd,
            treasureTicketGain = tickets,
            shardsCosmeticId = targetCosmeticId.takeIf { shardsAdd > 0 },
            shardsGained = shardsAdd,
        )
    }

    /** Milestone selection is explicit and never part of a global claim. */
    fun claimAllAvailableRewards(
        save: PlayerSaveState,
        rng: kotlin.random.Random = kotlin.random.Random.Default,
    ): BatchClaimSummary {
        val rTasks = claimAllReadyTasks(save)
        val rCodex = claimAllCodexDiamonds(rTasks.updatedSave)
        val rChap = claimAllChapterChests(rCodex.updatedSave, rng)
        val total = rTasks.claimedCount + rCodex.claimedCount + rChap.claimedCount
        return BatchClaimSummary(
            updatedSave = rChap.updatedSave,
            claimedCount = total,
            taskCount = rTasks.taskCount,
            treasureTicketGain = rTasks.treasureTicketGain,
            forgePointsGain = rTasks.forgePointsGain,
            codexCount = rCodex.codexCount,
            chapterChestCount = rChap.chapterChestCount,
            goldGain = rTasks.goldGain + rChap.goldGain,
            diamondGain = rTasks.diamondGain + rCodex.diamondGain + rChap.diamondGain,
            supplyKeysGain = rTasks.supplyKeysGain,
            brilliantKeysGain = rTasks.brilliantKeysGain + rChap.brilliantKeysGain,
            potionsGain = rTasks.potionsGain + rChap.potionsGain,
            manualsGain = rTasks.manualsGain + rChap.manualsGain,
            skillFragmentsGained = SkillFragmentDrops.add(rTasks.skillFragmentsGained, rChap.skillFragmentsGained),
            blueprintsGain = rTasks.blueprintsGain + rChap.blueprintsGain,
            wallMaterialsGain = rTasks.wallMaterialsGain + rChap.wallMaterialsGain,
            gemsGained = rTasks.gemsGained + rChap.gemsGained,
            activityWalls = rTasks.activityWalls,
            activityGuns = rTasks.activityGuns,
            activityCores = rTasks.activityCores,
        )
    }

    /** Stage 1 is always unlocked; Stage N (N > 1) unlocks only after clearing Stage N - 1 with ≥ 1★. */
    fun isStageUnlocked(save: PlayerSaveState, stageId: Int): Boolean =
        stageId == 1 || (stageId in 2..stages.size && (save.stageStars[stageId - 1] ?: 0) > 0)

    /** Highest unlocked main-campaign stage ID (1..150) for clamping persisted selections cleanly. */
    fun highestUnlockedStageId(save: PlayerSaveState): Int {
        var maxUnlocked = 1
        for (id in 1..stages.size) {
            if ((save.stageStars[id] ?: 0) > 0) {
                maxUnlocked = maxOf(maxUnlocked, (id + 1).coerceAtMost(stages.size))
            }
        }
        return maxUnlocked
    }

    /** Rookie gets only the default commander outfit. Effect slots start empty. */
    fun emptyRookieSaveState(nowEpochSec: Long = System.currentTimeMillis() / 1000L): PlayerSaveState =
        freshStarterSaveState(nowEpochSec).copy(
            starterCollectionGranted = false, rookieDawnGift = true,
            cosmeticStars = mapOf("cmd_dawn" to 1),
            commanderSkinId = "cmd_dawn", gunSkinId = "", coreSkinId = "",
            wallSkinId = "", activeWallId = "",
            mercLeftId = "", mercRightId = "",
            mechId = "", equippedMechs = emptyList(), equippedChipSet = "",
        )

    /** Normal accounts retain their starter grants and previous save defaults. */
    fun defaultSaveState(nowEpochSec: Long = System.currentTimeMillis() / 1000L): PlayerSaveState =
        freshStarterSaveState(nowEpochSec)

    fun freshStarterSaveState(nowEpochSec: Long = System.currentTimeMillis() / 1000L): PlayerSaveState {
        val zeroSkills = skills.associate { it.id to 0 }
        val zeroEquip = EquipSlot.entries.associateWith { EquipSlotState(it, level = 0, rarity = 0) }
        val emptyPresets = List(3) { EquipSlot.entries.associateWith { emptyList<GemItem>() } }
        val starterStars = starterUnlockedCosmetics.associateWith { 1 }
        return PlayerSaveState(
            nickname = "新兵先锋-01",
            commanderLevel = 1,
            userId = "guest-rookie-001",
            saveVersion = 1,
            stamina = 60,
            maxStamina = 60,
            lastStaminaEpochSec = nowEpochSec,
            staminaBuyLeft = 2,
            gold = 500,
            diamonds = 540,
            potions = 0,
            blueprints = 0,
            manuals = 0,
            wallMaterials = 0,
            supplyKeys = 1,
            brilliantKeys = 0,
            mergeableBagGems = 0,
            gemBag = emptyList(),
            wallLevel = 0,
            wallTechs = emptySet(),
            wallMechLevels = emptyMap(),
            wallSkinId = "wall_titan",
            stageStars = emptyMap(),
            claimedFirstClearStages = emptySet(),
            claimedChapterChests = emptySet(),
            selectedStageId = 1,
            activePreset = 0,
            skillLevels = zeroSkills,
            skillFragments = initialSkillFragments(1, zeroSkills),
            equipSlots = zeroEquip,
            gemPresets = emptyPresets,
            coreSkinId = "",
            equippedCoreGroups = emptyList(),
            equippedPrismaticCoreIds = emptyList(),
            equippedSkinGroups = emptyList(),
            equippedPrismaticSkinIds = emptyList(),
            cosmeticStars = starterStars,
            cosmeticShards = emptyMap(),
            cosmeticCopies = emptyMap(),
            pityLegendary = 0,
            pityMythic = 0,
            patrolStartEpochSec = nowEpochSec,
            quickPatrolLeft = 3,
            claimedCodexIds = emptySet(),
            claimedTaskIds = emptySet(),
            battlesPlayed = 0,
            chestsOpened = 0,
            totalKills = 0,
            endlessBestWave = 0,
            eliteRunsLeft = 3,
            trialRunsLeft = 3,
            mazeCoins = 120,
            mazeHpRatio = 1f,
            mazeRelicAtkBonus = 0f,
            mazeClearedNodes = setOf("start"),
        )
    }

    /** An independent endgame account. The historical stage 7 fixture below stays reproducible. */
    fun fullExperienceSaveState(nowEpochSec: Long = System.currentTimeMillis() / 1000L): PlayerSaveState =
        FullExperienceAccount.create(nowEpochSec)

    /** Historical stage 7 fixture for simulations and legacy migration tests. */
    fun demoVeteranSaveState(nowEpochSec: Long = System.currentTimeMillis() / 1000L): PlayerSaveState {
        val defaultSkillLevels = skills.associate { sk ->
            sk.id to when (sk.id) {
                "gun" -> 16
                "thermo", "cryo" -> 14
                "orbital_laser", "napalm" -> 11
                "arc", "zero_field", "crawler" -> 8
                else -> 6
            }
        }
        val defaultEquip = mapOf(
            EquipSlot.HELMET to EquipSlotState(EquipSlot.HELMET, 32, 6),
            EquipSlot.ARMOR to EquipSlotState(EquipSlot.ARMOR, 30, 5),
            EquipSlot.ARMGUARD to EquipSlotState(EquipSlot.ARMGUARD, 28, 5),
            EquipSlot.GLOVES to EquipSlotState(EquipSlot.GLOVES, 34, 6),
            EquipSlot.PANTS to EquipSlotState(EquipSlot.PANTS, 29, 5),
            EquipSlot.BOOTS to EquipSlotState(EquipSlot.BOOTS, 27, 4),
        )
        fun mkPreset(seedShift: Int): Map<EquipSlot, List<GemItem>> = EquipSlot.entries.associateWith { slot ->
            val rarities = when (slot) {
                EquipSlot.HELMET -> listOf(7, 6, 5, 4, 4)
                EquipSlot.ARMOR -> listOf(6, 6, 5, 4, 3)
                EquipSlot.ARMGUARD -> listOf(6, 5, 4, 4, 3)
                EquipSlot.GLOVES -> listOf(6, 5, 5, 4, 3)
                EquipSlot.PANTS -> listOf(7, 5, 5, 4, 4)
                EquipSlot.BOOTS -> listOf(6, 5, 4, 4, 3)
            }
            val curatedKeys = when (slot) {
                EquipSlot.HELMET -> listOf("pierce", "cd", "crit_rate", "wall_imm_h", "gun_coeff_h", "fire_dmg_h", "wall_hp_dr_h")
                EquipSlot.ARMOR -> listOf("volley", "wall_imm_a", "cd_a", "crit_rate_a", "gun_coeff_a", "ice_dmg_a", "wall_hp_dr_a")
                EquipSlot.ARMGUARD -> listOf("ignore_dr", "gun_dmg", "wall_imm", "status_dmg_ag", "crit_rate_ag", "boss_dmg_ag", "wall_hp_dr_ag")
                EquipSlot.GLOVES -> listOf("pierce_g", "crit_dmg_g", "out_dmg_g", "wall_imm_g", "gun_coeff_g", "boss_dmg_g", "wall_hp_dr_g")
                EquipSlot.PANTS -> listOf("instakill", "inf_fire", "crit_dmg_p", "wall_imm_p", "gun_coeff_p", "out_dmg_p", "wall_hp_dr_p")
                EquipSlot.BOOTS -> listOf("teleport", "wall_imm_b", "cd_b", "crit_rate_b", "gun_coeff_b", "cc_ext", "wall_hp_dr_b")
            }
            val ordered = curatedKeys.filterNot { it in retiredAffixes }.mapNotNull { affixByKey[it] } +
                affixPool.filter { it.slot == slot && it.key !in curatedKeys }
            val picked = mutableListOf<GemAffixTemplate>()
            val usedKeys = mutableSetOf<String>()
            for (c in 0 until 5) {
                val r = rarities[c]
                val eligible = ordered.filter { it.key !in usedKeys && r in it.minRarity..it.maxRarity }
                val tmpl = if (eligible.isNotEmpty()) {
                    eligible[(if (c == 0) seedShift % minOf(3, eligible.size) else seedShift) % eligible.size]
                } else {
                    ordered.first { it.key !in usedKeys }
                }
                usedKeys.add(tmpl.key)
                picked.add(tmpl)
            }
            picked.mapIndexed { c, tmpl ->
                val r = rarities[c].coerceIn(tmpl.minRarity, tmpl.maxRarity)
                createGemFromTemplate(tmpl, r, "p${seedShift}_${slot.id}_$c", colIndex = c, locked = r >= 6 && c == 0)
            }
        }
        val vetBag = buildList {
            // 10 mergeable r3 blue helmet gems + 5 r4 purple armor gems + 2 extra r5 orange gems for instant demo!
            repeat(6) { add(rollGem(3, EquipSlot.HELMET, "vbag_h_$it", kotlin.random.Random(100 + it))) }
            repeat(5) { add(rollGem(4, EquipSlot.ARMOR, "vbag_a_$it", kotlin.random.Random(200 + it))) }
            repeat(3) { add(rollGem(5, EquipSlot.GLOVES, "vbag_g_$it", kotlin.random.Random(300 + it))) }
        }
        val vetStars = activeCosmetics.associate { c ->
            c.id to when {
                c.id in setOf("core_cryo_g4", "skin_cryo_g4", "core_thermo", "core_thermo_g3", "core_laser_g1", "core_laser_g4") -> 4
                c.id in starterUnlockedCosmetics || c.isPrismatic -> 3
                else -> 2
            }
        }
        val (wholeItems, fragmentItems) = activeCosmetics.partition(CollectionCopies::applies)
        val vetShards = fragmentItems.associate { it.id to 20 }
        return PlayerSaveState(
            nickname = "开普勒先锋-07",
            commanderLevel = 32,
            userId = "guest-k7b-001",
            saveVersion = 42,
            stamina = 48,
            maxStamina = 60,
            lastStaminaEpochSec = nowEpochSec,
            staminaBuyLeft = 2,
            gold = 128400,
            diamonds = 2460,
            potions = 64,
            blueprints = 34,
            manuals = 42,
            wallMaterials = 48,
            supplyKeys = 3,
            brilliantKeys = 2,
            mergeableBagGems = vetBag.size,
            gemBag = vetBag,
            wallLevel = 14,
            wallTechs = setOf("shield", "repair", "thorns", "repulsor"),
            wallMechLevels = mapOf("shield" to 4, "repair" to 3, "thorns" to 2, "repulsor" to 1),
            wallSkinId = "wall_frost",
            activeWallId = "wall_frost",
            stageStars = mapOf(1 to 3, 2 to 3, 3 to 3, 4 to 3, 5 to 3, 6 to 2),
            claimedFirstClearStages = setOf(1, 2, 3, 4, 5, 6),
            claimedChapterChests = setOf("ch1_5", "ch1_10"),
            selectedStageId = 7,
            skillLevels = defaultSkillLevels,
            skillFragments = initialSkillFragments(32, defaultSkillLevels),
            equipSlots = defaultEquip,
            gemPresets = listOf(mkPreset(0), mkPreset(1), mkPreset(2)),
            commanderSkinId = "skin_cryo_g4",
            coreSkinId = "core_cryo_g4",
            equippedCoreGroups = listOf(
                SkillCosmeticSlotGroup("cryo", listOf("core_cryo", "core_cryo_g4")),
                SkillCosmeticSlotGroup("thermo", listOf("core_thermo", "core_thermo_g3")),
                SkillCosmeticSlotGroup("orbital_laser", listOf("core_laser_g1", "core_laser_g4")),
            ),
            equippedPrismaticCoreIds = listOf("core_prism_solar", "core_prism_frost", "core_laser_p"),
            equippedSkinGroups = listOf(
                SkillCosmeticSlotGroup("cryo", listOf("skin_cryo_g4", "cmd_glacier")),
                SkillCosmeticSlotGroup("thermo", listOf("skin_thermo_g3", "cmd_crimson")),
                SkillCosmeticSlotGroup("star_barrage", listOf("skin_barrage_g1")),
            ),
            equippedPrismaticSkinIds = listOf("skin_prism_phoenix", "skin_prism_valkyrie", "skin_laser_p"),
            equippedMechs = if (BuildConfig.OFFLINE_ONLY) emptyList() else listOf("mech_helios", "mech_titan", "mech_frost"),
            mechId = if (BuildConfig.OFFLINE_ONLY) "" else "mech_helios",
            equippedChipSet = if (BuildConfig.OFFLINE_ONLY) "" else "chip_status",
            cosmeticStars = vetStars,
            cosmeticShards = vetShards,
            // At the fixture's 2–4★ ranks, its former 20 fragments round up to one piece.
            cosmeticCopies = wholeItems.associate { it.id to 1 },
            pityLegendary = 36,
            pityMythic = 112,
            patrolStartEpochSec = nowEpochSec - 6 * 3600 - 42 * 60,
            quickPatrolLeft = 2,
            claimedCodexIds = setOf("sw_grub", "sw_hopper", "si_shard"),
            battlesPlayed = 28,
            chestsOpened = 14,
            totalKills = 1842,
            endlessBestWave = 16,
            eliteRunsLeft = 3,
            trialRunsLeft = 3,
            mazeCoins = 340,
        ).let(GemInventory::reconcile)
    }

    /** Computes full-6 equipment level resonance tier (0..4) and rarity resonance tier (0..4). */
    fun computeGearResonance(save: PlayerSaveState): Pair<Int, Int> {
        if (save.equipSlots.size < 6) return 0 to 0
        val minLv = EquipSlot.entries.minOf { save.equipSlots[it]?.level ?: 0 }
        val minRar = EquipSlot.entries.minOf { save.equipSlots[it]?.rarity ?: 0 }
        val lvTier = when {
            minLv >= 30 -> 4
            minLv >= 20 -> 3
            minLv >= 10 -> 2
            minLv >= 5 -> 1
            else -> 0
        }
        val rarTier = when {
            minRar >= 6 -> 4
            minRar >= 5 -> 3
            minRar >= 4 -> 2
            minRar >= 3 -> 1
            else -> 0
        }
        return lvTier to rarTier
    }

    /** Pure detailed effect snapshot for any equipped Core or Skin at its exact current star level. */
    data class EquippedCosmeticDetail(
        val item: CosmeticItem,
        val star: Int,
        val skillName: String,
        val genLabel: String,
        val statPills: List<String>,
        val activeEffectSummary: String,
        val milestones: List<Pair<Boolean, String>>,
    )

    /** Computes exact live current-star stats & combat effects for a single equipped Core or Skin. */
    fun describeEquippedCosmetic(save: PlayerSaveState, item: CosmeticItem): EquippedCosmeticDetail {
        val st = cosmeticStar(save, item.id).coerceAtLeast(1)
        val sk = item.coreSkillId?.let { skillMap[it] }
        val skName = sk?.name ?: if (item.category == CosmeticCategory.COMMANDER) "脉冲磁轨枪" else "全技能"
        val elemName = sk?.element?.displayName ?: "元素"
        val genLabel = when {
            item.isPrismatic -> "★ 炫彩"
            item.generation == 1 && item.category == CosmeticCategory.CORE -> "1代初始核"
            item.generation in 1..7 -> "${item.generation}代"
            else -> "专属"
        }
        val pills = mutableListOf<String>()
        if (item.category == CosmeticCategory.CORE) {
            val starBonusPct = (coreStarDmgBonus(item.coreTier, st) * 100f).toInt()
            val critPct = (item.critDmgBonusPerStar * st * 100f).toInt()
            val elemPct = (item.elemDmgBonusPerStar * st * 100f).toInt()
            if (critPct > 0) pills.add("暴击伤害 +$critPct%")
            if (elemPct > 0) pills.add("${elemName}系伤害 +$elemPct%")
            when {
                item.grantsInitialSkill -> {
                    val sign = if (starBonusPct >= 0) "+" else ""
                    pills.add("开局0:00自动习得【$skName】")
                    pills.add("技能增伤 $sign$starBonusPct%")
                }
                item.grantedEntryPool.isNotEmpty() -> {
                    pills.add("激活立得词条：${item.grantedEntryPool.joinToString("/")}")
                    pills.add("核心增伤 +$starBonusPct%")
                }
                item.isPrismatic -> {
                    val wPct = (coreDraftWeightBonus(CoreTier.PRISMATIC, st) * 100f).toInt()
                    val finalPct = ((0.025f + st * 0.005f) * 100f).toInt()
                    pills.add("选卡权重 +$wPct%")
                    pills.add("独立终伤 +$finalPct%")
                    if (st >= 5) pills.add("★ 5★首抽必出【$skName】")
                }
                else -> pills.add("核心增伤 +$starBonusPct%")
            }
        } else {
            val isDefaultStarter1 = isStarterGift(save, item.id) && st == 1 && !item.isPrismatic
            val atkGain = if (isDefaultStarter1) 0 else item.skinAtkPerStar * st
            val dmgPct = when {
                item.isPrismatic -> ((0.18f + (st - 1) * 0.08f) * 100f).toInt()
                isDefaultStarter1 -> 0
                else -> ((0.10f + (st - 1) * 0.04f) * 100f).toInt()
            }
            if (atkGain > 0) pills.add("基础攻击 +$atkGain")
            if (dmgPct > 0 && item.coreSkillId == "gun") {
                pills.add("攻击增幅 +${dmgPct / 4f}%")
            } else if (dmgPct > 0) {
                pills.add("【$skName】增伤 +$dmgPct%")
            }
            if (item.skinSkillName.isNotEmpty()) pills.add("专属幻技：${item.skinSkillName}")
            if (pills.isEmpty()) pills.add(item.bonusLabel)
        }
        val milestones = listOf(1 to item.star1Desc, 3 to item.star3Desc, 5 to item.star5Desc)
            .filter { it.second.isNotEmpty() }
            .map { (reqStar, desc) -> (st >= reqStar) to desc }
        val activeSummary = when {
            item.category == CosmeticCategory.CORE && item.grantsInitialSkill ->
                "开局初学【$skName】｜${pills.take(2).joinToString(" · ")}"
            item.category == CosmeticCategory.CORE && item.grantedEntryPool.isNotEmpty() ->
                "立得[${item.grantedEntryPool.first()}]｜${pills.take(2).joinToString(" · ")}"
            item.category == CosmeticCategory.CORE && item.isPrismatic ->
                pills.joinToString(" · ")
            item.skinSkillName.isNotEmpty() ->
                "${item.skinSkillName}｜${pills.filterNot { it.startsWith("专属幻技") }.joinToString(" · ")}"
            else -> item.bonusLabel
        }
        return EquippedCosmeticDetail(
            item = item,
            star = st,
            skillName = skName,
            genLabel = genLabel,
            statPills = pills,
            activeEffectSummary = activeSummary,
            milestones = milestones,
        )
    }

    /** Compact 1-line live effect summary displayed directly inside each Core / Skin loadout slot card. */
    fun summarizeCosmeticSlot(save: PlayerSaveState, items: List<CosmeticItem>, isCore: Boolean): String {
        if (items.isEmpty()) return if (isCore) "点击右侧核心列表装配" else "点击右侧皮肤列表装配"
        if (isCore) {
            var critPct = 0
            var elemPct = 0
            var finalPct = 0
            var maxWeightPct = 0
            var hasInit = false
            var grantCnt = 0
            items.forEach { ci ->
                val st = cosmeticStar(save, ci.id).coerceAtLeast(1)
                critPct += (ci.critDmgBonusPerStar * st * 100f).toInt()
                elemPct += (ci.elemDmgBonusPerStar * st * 100f).toInt()
                if (ci.grantsInitialSkill) hasInit = true
                if (ci.grantedEntryPool.isNotEmpty()) grantCnt++
                if (ci.isPrismatic) {
                    maxWeightPct = maxOf(maxWeightPct, (coreDraftWeightBonus(CoreTier.PRISMATIC, st) * 100f).toInt())
                    finalPct += ((0.025f + st * 0.005f) * 100f).toInt()
                }
            }
            val parts = mutableListOf<String>()
            if (hasInit) parts.add("开局初学")
            if (grantCnt > 0) parts.add("赐词条×$grantCnt")
            if (maxWeightPct > 0) parts.add("选卡权重+$maxWeightPct%")
            if (finalPct > 0) parts.add("终伤+$finalPct%")
            if (critPct > 0) parts.add("暴伤+$critPct%")
            if (elemPct > 0) parts.add("系伤+$elemPct%")
            return parts.ifEmpty { items.map { it.bonusLabel } }.joinToString(" · ")
        } else {
            var totalAtk = 0
            var totalDmgPct = 0
            val skills = mutableListOf<String>()
            items.forEach { si ->
                val st = cosmeticStar(save, si.id).coerceAtLeast(1)
                val isStarter1 = isStarterGift(save, si.id) && st == 1 && !si.isPrismatic
                if (!isStarter1) totalAtk += si.skinAtkPerStar * st
                totalDmgPct += when {
                    si.isPrismatic -> ((0.18f + (st - 1) * 0.08f) * 100f).toInt()
                    isStarter1 -> 0
                    else -> ((0.10f + (st - 1) * 0.04f) * 100f).toInt()
                }
                if (si.skinSkillName.isNotEmpty()) skills.add(si.skinSkillName)
            }
            val parts = mutableListOf<String>()
            if (totalAtk > 0) parts.add("攻+$totalAtk")
            if (totalDmgPct > 0) parts.add("技伤+$totalDmgPct%")
            if (skills.isNotEmpty()) parts.add(skills.take(2).joinToString("/"))
            return parts.ifEmpty { items.map { it.bonusLabel } }.joinToString(" · ")
        }
    }

    fun isCollectionSkin(category: CosmeticCategory): Boolean = when (category) {
        CosmeticCategory.COMMANDER, CosmeticCategory.WALL -> true
        else -> false
    }

    /** Permanent attack is earned by unlocking and starring skins, independently of appearance. */
    fun computeSkinCollectionAtk(save: PlayerSaveState): Int {
        var sum = 0
        activeCosmetics.forEach { c ->
            if (!isCollectionSkin(c.category)) return@forEach
            val st = cosmeticStar(save, c.id).coerceIn(0, 5)
            if (st >= 1 && !isStarterGift(save, c.id)) sum += 18
            if (st > 1) sum += (st - 1) * 10
        }
        return sum
    }

    /** Rule 8: ALL unlocked mercenaries permanently accumulate ATK (plus independent 1–11 advance levels)! */
    fun computeMercCodexAtk(save: PlayerSaveState): Int {
        var sum = 0
        cosmetics.filter { it.category == CosmeticCategory.MERC }.forEach { m ->
            val star = cosmeticStar(save, m.id)
            if (star >= 1 && (!isStarterGift(save, m.id) || star > 1 || (save.mercAdvanceLevels[m.id] ?: 0) > 0)) {
                val adv = (save.mercAdvanceLevels[m.id] ?: 0).coerceIn(0, 11)
                sum += (if (!isStarterGift(save, m.id)) m.mercBaseAtk else 0) + (star - 1) * 14 + adv * 12
            }
        }
        return sum
    }

    const val GUN_SKIN_PERCENT_PER_STAR = 20
    const val GUN_SKIN_POWER_PER_STAR = 10

    /** All owned stars count exactly once, including the initial amber appearance. */
    fun gunSkinStars(save: PlayerSaveState): Int =
        StarportGunSkins.items.sumOf { cosmeticStar(save, it.id).coerceIn(0, 5) }

    fun computeGunSkinCollectionBonus(save: PlayerSaveState): Float =
        (gunSkinStars(save) * GUN_SKIN_PERCENT_PER_STAR) / 100f

    /** Unlocking and every later star are gated on ownership, never on worn cosmetics. */
    fun prismaticBlockers(save: PlayerSaveState, id: String): List<String> {
        val target = cosmeticsById[id] ?: return emptyList()
        if (!target.isPrismatic) return emptyList()
        val goal = cosmeticStar(save, id) + 1
        if (goal > 5) return emptyList()
        if (target.category == CosmeticCategory.WALL) {
            // Both prismatic walls use the same three red fortifications. They need not be in slots.
            return WallCatalog.prismaticRequirements.mapNotNull { required ->
                val star = cosmeticStar(save, required)
                if (star >= goal) null else "${cosmeticsById.getValue(required).name} $star/$goal★"
            }
        }
        if (target.category != CosmeticCategory.COMMANDER && target.category != CosmeticCategory.CORE) return emptyList()
        return (1..3).mapNotNull { generation ->
            val previous = cosmetics.firstOrNull {
                it.category == target.category && !it.isPrismatic && it.coreSkillId == target.coreSkillId &&
                    it.generation == generation
            } ?: return@mapNotNull "${generation}代未配置"
            val star = cosmeticStar(save, previous.id)
            if (star >= goal) null else "${previous.name.substringBefore('·')} $star/$goal★"
        }
    }

    /** Upgrades do not change equipped items. Universal cores always require confirmation. */
    fun spendCosmeticShards(save: PlayerSaveState, id: String, confirmCore: Boolean = false): PlayerSaveState {
        val item = cosmeticsById[id] ?: return save
        if (CollectionCopies.applies(item)) return CollectionCopies.spend(save, item, confirmCore)
        if (prismaticBlockers(save, id).isNotEmpty()) return save
        val star = cosmeticStar(save, id)
        if (star !in 0..4) return save
        val need = shardsRequiredForNextStar(star)
        val owned = save.cosmeticShards[id] ?: 0
        if (owned < need) return save
        return save.copy(
            cosmeticStars = save.cosmeticStars + (id to star + 1),
            cosmeticShards = save.cosmeticShards + (id to owned - need),
        )
    }

    /** Progression estimate only. Never feeds back into combat, drops or unlocks. */
    data class PowerBreakdown(
        val equipment: Int, val resonance: Int, val skills: Int, val gems: Int,
        val wall: Int, val collection: Int, val research: Int, val effects: Int, val gunSkins: Int,
    ) {
        val total: Int get() = equipment + resonance + skills + gems + wall + collection + research + effects + gunSkins
    }

    private val gemRating = intArrayOf(0, 25, 50, 90, 160, 350, 760, 1500)
    fun gemRatingFor(rarity: Int): Int = gemRating[rarity.coerceIn(0, 7)]
    fun computePower(save: PlayerSaveState): Int = powerBreakdown(save).total

    fun powerBreakdown(save: PlayerSaveState): PowerBreakdown =
        ratingForLoadout(restoreCosmeticLoadout(save, legacy = false), computeSkinCollectionAtk(save))

    private fun ratingForLoadout(save: PlayerSaveState, collectionAttack: Int): PowerBreakdown {
        val (lvRes, rarRes) = computeGearResonance(save)
        val effectIds = buildSet {
            save.equippedSkinGroups.forEach { addAll(it.regularIds) }
            save.equippedCoreGroups.forEach { addAll(it.regularIds) }
            addAll(save.equippedPrismaticSkinIds)
            addAll(save.equippedPrismaticCoreIds)
        }
        val preset = save.gemPresets.getOrNull(save.activePreset).orEmpty()
        return PowerBreakdown(
            equipment = save.equipSlots.values.sumOf {
                it.level.coerceAtLeast(0) * 190 + it.rarity.coerceIn(0, 7) * 520 + (it.tier - 1).coerceAtLeast(0) * 260
            },
            resonance = lvRes * 850 + rarRes * 1400,
            skills = save.skillLevels.entries.sumOf { (id, lv) ->
                if (isSkillUnlocked(save.commanderLevel, id)) lv.coerceIn(0, 31) * 100 else 0
            },
            gems = preset.values.sumOf { row ->
                row.sumOf { gem -> gemRatingFor(gem.rarity) + if (gem.isCore) 300 else 0 }
            },
            wall = save.wallLevel.coerceAtLeast(0) * 240 + save.wallMechLevels.values.sumOf { it.coerceAtLeast(0) * 320 },
            collection = collectionAttack * 12,
            gunSkins = gunSkinStars(save) * GUN_SKIN_POWER_PER_STAR,
            research = (save.gunResearchLevel - 1).coerceIn(0, 149) * 25,
            effects = effectIds.sumOf { cosmeticStar(save, it).coerceIn(0, 5) * 120 },
        )
    }

    fun gunResearchBonus(level: Int): Float = (level - 1).coerceIn(0, 149) * 0.0136f

    const val STARTING_ATTACK = 64
    fun gearAttack(save: PlayerSaveState): Int = save.equipSlots.values.sumOf { it.atkBonus } / 3

    /** Only validated effect slots contribute. The skill-specific damage stat is separate. */
    internal fun coreElementBonuses(equippedStars: Map<String, Int>): Map<ElementType, Float> {
        val totals = ElementType.entries.associateWith { 0f }.toMutableMap()
        for ((id, stars) in equippedStars) {
            val item = cosmeticsById[id] ?: continue
            val element = skillMap[item.coreSkillId]?.element ?: continue
            totals[element] = totals.getValue(element) + item.elemDmgBonusPerStar * stars
        }
        return totals
    }

    fun computeBonuses(save: PlayerSaveState): CombatBonuses {
        val preset = save.gemPresets.getOrNull(save.activePreset).orEmpty().values.flatten()
        val gearAtk = gearAttack(save)
        val gearHp = save.equipSlots.values.sumOf { it.hpBonus }
        val (lvRes, rarRes) = computeGearResonance(save)
        val resAtkPct = when (lvRes) { 1 -> 0.08f; 2 -> 0.16f; 3 -> 0.28f; 4 -> 0.45f; else -> 0f }
        val resWallHpPct = when (rarRes) { 1 -> 0.15f; 2 -> 0.25f; 3 -> 0.40f; 4 -> 0.60f; else -> 0f }
        val resCritDmg = when (rarRes) { 1 -> 0.20f; 2 -> 0.35f; 3 -> 0.55f; 4 -> 0.80f; else -> 0f }

        // Slot secondary attributes (6 slots each contribute a signature secondary stat!)
        val helmetCrit = (save.equipSlots[EquipSlot.HELMET]?.rarity ?: 0) * 0.015f
        val armorRed = (save.equipSlots[EquipSlot.ARMOR]?.rarity ?: 0) * 0.018f
        val armguardGunDmg = (save.equipSlots[EquipSlot.ARMGUARD]?.rarity ?: 0) * 0.025f
        val glovesCritDmg = (save.equipSlots[EquipSlot.GLOVES]?.rarity ?: 0) * 0.05f
        val pantsCd = (save.equipSlots[EquipSlot.PANTS]?.rarity ?: 0) * 0.015f
        val bootsBossDmg = (save.equipSlots[EquipSlot.BOOTS]?.rarity ?: 0) * 0.03f

        // Combat reads only the effect slots. In particular, an empty list is an explicit empty loadout.
        val active = restoreCosmeticLoadout(save, legacy = false)
        val explicitCoreGroups = active.equippedCoreGroups
        val cleanPrismCores = active.equippedPrismaticCoreIds
        val explicitSkinGroups = active.equippedSkinGroups
        val cleanPrismSkins = active.equippedPrismaticSkinIds
        val activeCoreStars = (explicitCoreGroups.flatMap { it.regularIds } + cleanPrismCores)
            .associateWith { cosmeticStar(save, it).coerceIn(1, 5) }
        fun regularSkinStar(id: String): Int =
            if (explicitSkinGroups.any { id in it.regularIds }) cosmeticStar(save, id).coerceIn(1, 5) else 0
        // Preserve the single-source fields used by older combat consumers with a stable slot order.
        val activeCmdId = explicitSkinGroups.firstOrNull()?.regularIds?.firstOrNull()
            ?: cleanPrismSkins.firstOrNull().orEmpty()
        val activeCoreId = explicitCoreGroups.firstOrNull()?.regularIds?.lastOrNull()
            ?: cleanPrismCores.firstOrNull().orEmpty()
        val core = cosmeticsById[activeCoreId]
        val gun = gunSkin(active.gunSkinId)
        val gunStar = cosmeticStar(save, active.gunSkinId).coerceIn(0, 5)
        val coreStar = activeCoreStars[activeCoreId] ?: 0
        val walls = activeWallStars(active)
        val wallSkinStar = walls[active.activeWallId] ?: 0
        val skinColAtk = computeSkinCollectionAtk(save)
        val hasVivi = active.mercLeftId == "merc_vivi" || active.mercRightId == "merc_vivi"

        val gemSum = { key: String -> preset.filter { it.affixKey == key }.sumOf { it.value.toDouble() }.toFloat() }
        val gemIntSum = { key: String -> preset.filter { it.affixKey == key }.sumOf { it.value.toInt() } }
        val gemKeysSum = { keys: Set<String> -> preset.filter { it.affixKey in keys }.sumOf { it.value.toDouble() }.toFloat() }
        val gemKeysIntSum = { keys: Set<String> -> preset.filter { it.affixKey in keys }.sumOf { it.value.toInt() } }
        val gemKeysSecSum = { keys: Set<String> -> preset.filter { it.affixKey in keys }.sumOf { it.secondaryValue.toDouble() }.toFloat() }
        val gemKeysMax = { keys: Set<String> -> preset.filter { it.affixKey in keys }.maxOfOrNull { it.value } ?: 0f }

        // Only permanent panel attack is used for percentage damage ceilings.
        val mercCodexAtk = computeMercCodexAtk(save)
        val baseAtk = STARTING_ATTACK + gearAtk + skinColAtk
        val gunAtkFlat = 36 // Fixed weapon base. Level and research use their own multipliers.
        val physicalSkillAtkFlat = 0
        val gunResearchBonus = gunResearchBonus(save.gunResearchLevel)

        val dawnStar = regularSkinStar("cmd_dawn")
        val cmdAtkPct = if (dawnStar > 0) 0.08f + (dawnStar - 1) * 0.04f else 0f
        val cmdCritBonus = if (dawnStar >= 3) 0.04f else 0f

        val perSkillCoreDmg = mutableMapOf<String, Float>()
        val prismCoreWeights = mutableMapOf<String, Float>()
        val prismCoreGuarantees = mutableSetOf<String>()
        val initialSkillsFromCores = mutableSetOf<String>()
        val coreGrantedEntriesBySkill = mutableMapOf<String, MutableList<List<String>>>()
        var coreBonusCritDmg = 0f
        val coreFinalDmg = mutableMapOf<String, Float>()
        val coreElements = coreElementBonuses(activeCoreStars)

        // Only explicitly equipped Core Groups trigger Gen-1 auto-learn, Gen 2-7 instant entry grants & crit/elem bonuses
        // (keeps fresh Lv.1 0-power starter save at exact 0/4 active skills & exact 1.25× base crit!).
        explicitCoreGroups.forEach { grp ->
            var sumForSkill = 0f
            grp.regularIds.forEach { cid ->
                val ci = cosmetics.firstOrNull { it.id == cid } ?: return@forEach
                val st = cosmeticStar(save, cid).coerceAtLeast(1)
                val bonus = coreStarDmgBonus(ci.coreTier, st)
                sumForSkill += bonus
                if (ci.grantsInitialSkill) {
                    initialSkillsFromCores.add(grp.skillId)
                }
                if (ci.grantedEntryPool.isNotEmpty()) {
                    coreGrantedEntriesBySkill.getOrPut(grp.skillId) { mutableListOf() }.add(ci.grantedEntryPool)
                }
                coreBonusCritDmg += ci.critDmgBonusPerStar * st
            }
            if (grp.regularIds.isNotEmpty()) {
                perSkillCoreDmg[grp.skillId] = (perSkillCoreDmg[grp.skillId] ?: 0f) + sumForSkill
            }
        }
        cleanPrismCores.forEach { pid ->
            val ci = cosmetics.firstOrNull { it.id == pid } ?: return@forEach
            val skId = ci.coreSkillId ?: return@forEach
            val st = cosmeticStar(save, pid).coerceAtLeast(1)
            prismCoreWeights[skId] = maxOf(prismCoreWeights[skId] ?: 0f, coreDraftWeightBonus(CoreTier.PRISMATIC, st))
            if (st >= 5) prismCoreGuarantees.add(skId)
            coreBonusCritDmg += ci.critDmgBonusPerStar * st
            coreFinalDmg[skId] = 0.025f + st * 0.005f
        }

        val perSkillSkinDmg = mutableMapOf<String, Float>()
        val activeRegularSkins = mutableSetOf<String>()
        val activePrismSkins = mutableSetOf<String>()
        val equippedSkinStars = mutableMapOf<String, Int>()
        var equippedSkinAtkFlat = 0
        var extraSkinAtkPct = 0f; var extraSkinFire = 0f; var extraSkinIce = 0f; var extraSkinElec = 0f; var extraSkinWind = 0f; var extraSkinEnergy = 0f

        explicitSkinGroups.forEach { grp ->
            var sumSk = 0f
            grp.regularIds.forEach { sid ->
                val si = cosmetics.firstOrNull { it.id == sid } ?: return@forEach
                val st = cosmeticStar(save, sid).coerceAtLeast(1)
                activeRegularSkins.add(sid)
                equippedSkinStars[sid] = st
                if (!(isStarterGift(save, sid) && st == 1)) {
                    equippedSkinAtkFlat += si.skinAtkPerStar * st // Exact +60/★ (+240 at 4★, +300 at 5★)!
                }
                val bVal = if (isStarterGift(save, sid) && st == 1) 0f else 0.10f + (st - 1) * 0.04f
                sumSk += bVal
                when (skillMap[grp.skillId]?.element) {
                    ElementType.FIRE -> extraSkinFire += bVal * 0.35f
                    ElementType.ICE -> extraSkinIce += bVal * 0.35f
                    ElementType.ELECTRIC -> extraSkinElec += bVal * 0.35f
                    ElementType.WIND -> extraSkinWind += bVal * 0.35f
                    ElementType.ENERGY -> extraSkinEnergy += bVal * 0.35f
                    else -> if (grp.skillId == "gun") extraSkinAtkPct += bVal * 0.25f
                }
            }
            if (sumSk > 0f) perSkillSkinDmg[grp.skillId] = sumSk
        }
        cleanPrismSkins.forEach { pid ->
            val pi = cosmetics.firstOrNull { it.id == pid } ?: return@forEach
            val st = cosmeticStar(save, pid).coerceAtLeast(1)
            activePrismSkins.add(pid)
            equippedSkinStars[pid] = st
            equippedSkinAtkFlat += pi.skinAtkPerStar * st
            val skId = pi.coreSkillId ?: "gun"
            val pBonus = 0.18f + (st - 1) * 0.08f
            perSkillSkinDmg[skId] = (perSkillSkinDmg[skId] ?: 0f) + pBonus
            when (skillMap[skId]?.element) {
                ElementType.FIRE -> extraSkinFire += pBonus * 0.35f
                ElementType.ICE -> extraSkinIce += pBonus * 0.35f
                ElementType.ELECTRIC -> extraSkinElec += pBonus * 0.35f
                ElementType.WIND -> extraSkinWind += pBonus * 0.35f
                ElementType.ENERGY -> extraSkinEnergy += pBonus * 0.35f
                else -> if (skId == "gun") extraSkinAtkPct += pBonus * 0.25f
            }
        }
        val coreTier = core?.coreTier ?: CoreTier.YELLOW_GEN1
        val coreStarBonus = if (core != null) coreStarDmgBonus(coreTier, coreStar) else 0f
        val prismaticWeightBonus = prismCoreWeights.values.maxOrNull() ?: 0f
        fun skinElementBonus(id: String): Float {
            val star = equippedSkinStars[id] ?: return 0f
            return (0.18f + (star - 1) * 0.06f) * 0.55f
        }

        val shieldLv = if (save.wallLevel >= 2) (save.wallMechLevels["shield"] ?: 0) else 0
        val repairLv = if (save.wallLevel >= 5) (save.wallMechLevels["repair"] ?: 0) else 0
        val thornsLv = if (save.wallLevel >= 8) (save.wallMechLevels["thorns"] ?: 0) else 0
        val repulsorLv = if (save.wallLevel >= 12) (save.wallMechLevels["repulsor"] ?: 0) else 0
        val defenseSkillLv = save.wallLevel.coerceIn(0, 108)
        val titan = walls["wall_titan"] ?: 0
        val wallSkinHpMul = when (titan) {
            0 -> 1f
            1 -> 1.10f
            2 -> 1.15f
            3 -> 1.20f
            4 -> 1.275f
            else -> 1.35f
        }
        val wallSkinRed = if (titan >= 5) 0.05f else 0f
        val wallCollection = WallCatalog.collectionBonus(save)

        val gunSkinCollectionBonus = computeGunSkinCollectionBonus(save)
        val wallHpDrKeys = setOf("wall_hp_dr_h", "wall_hp_dr_a", "wall_hp_dr_ag", "wall_hp_dr_g", "wall_hp_dr_p", "wall_hp_dr_b")
        val gemWallHp = gemKeysIntSum(wallHpDrKeys)
        val gemWallFlatDr = gemKeysSecSum(wallHpDrKeys).toInt()
        val rawWallHp = 1200 + save.wallLevel * 220 + gearHp / 2 + gemWallHp + wallCollection.durability
        val finalWallHp = (rawWallHp * (1f + resWallHpPct) * wallSkinHpMul).toInt()

        // Rule 6 & 11: 6-slot Wall Immunity (non-boots up to 70% counter vs boots up to 60% counter) + flat DR!
        val wallBlocks70 = (gemKeysIntSum(setOf("wall_imm_h", "wall_imm_a", "wall_imm", "wall_imm_g", "wall_imm_p")) +
            (if (shieldLv > 0) 1 + shieldLv / 2 else 0)).coerceAtMost(42)
        val wallBlocks60 = gemIntSum("wall_imm_b").coerceAtMost(7)
        val flatWallDr = (if (defenseSkillLv >= 18) 7 else 0) + gemWallFlatDr + wallCollection.flatReduction

        val gunPierceKeys = setOf("pierce", "pierce_g")
        val gunPierceDelta = gemKeysSecSum(gunPierceKeys)
        val gunVolleyDelta = gemKeysSecSum(setOf("volley"))
        val gunCoeffKeys = setOf("gun_coeff_h", "gun_coeff_a", "gun_dmg", "gun_coeff_g", "gun_coeff_p", "gun_coeff_b")
        val gunCoeffBonus = gemKeysSum(gunCoeffKeys)
        // Authentic 4-slot 暴百 (头/臂/手/裤): stacks % across distinct slots; exact 450% (r6) / 500% (r7) ATK cap from final_unified.json!
        val pctCritKeys = setOf("pct_crit", "pct_crit_ag", "pct_crit_g", "pct_crit_p")
        val pctCritTotal = gemKeysSum(pctCritKeys).coerceAtMost(0.32f)
        val pctCritCapMul = preset.filter { it.affixKey in pctCritKeys }
            .maxOfOrNull { if (it.secondaryValue > 0f) it.secondaryValue else if (it.rarity >= 7) 5.0f else 4.5f }
            ?: 5.0f
        val infFireSec = gemKeysMax(setOf("inf_fire"))

        // Static modifiers only. Conditional hits, secondary projectiles and kill effects resolve in battle.
        val perSkillGemDmg = mutableMapOf<String, Float>()
        val perSkillGemPierce = mutableMapOf<String, Int>()
        val perSkillGemCd = mutableMapOf<String, Float>()
        val perSkillGemDur = mutableMapOf<String, Float>()
        val perSkillGemRadius = mutableMapOf<String, Float>()
        val perSkillGemKb = mutableMapOf<String, Float>()
        fun addSkillGemDmg(sid: String, delta: Float) { if (delta != 0f) perSkillGemDmg[sid] = (perSkillGemDmg[sid] ?: 0f) + delta }
        fun addSkillGemPierce(sid: String, delta: Int) { if (delta != 0) perSkillGemPierce[sid] = (perSkillGemPierce[sid] ?: 0) + delta }
        fun addSkillGemCd(sid: String, delta: Float) { if (delta != 0f) perSkillGemCd[sid] = ((perSkillGemCd[sid] ?: 0f) + delta).coerceAtMost(0.45f) }
        fun addSkillGemDur(sid: String, delta: Float) { if (delta != 0f) perSkillGemDur[sid] = (perSkillGemDur[sid] ?: 0f) + delta }
        fun addSkillGemRadius(sid: String, delta: Float) { if (delta != 0f) perSkillGemRadius[sid] = ((perSkillGemRadius[sid] ?: 0f) + delta).coerceAtMost(if (sid == "star_barrage") 1.40f else 1.20f) }
        fun addSkillGemKb(sid: String, delta: Float) { if (delta != 0f) perSkillGemKb[sid] = ((perSkillGemKb[sid] ?: 0f) + delta).coerceAtMost(if (sid == "thermo") 1.50f else 1.20f) }

        preset.forEach { g ->
            val k = g.affixKey
            val v = g.value
            val sv = g.secondaryValue
            when {
                k.startsWith("thermo_coeff") -> addSkillGemDmg("thermo", v)
                k.startsWith("thermo_blast") -> addSkillGemRadius("thermo", sv)
                k.startsWith("thermo_impact") -> addSkillGemKb("thermo", sv)
                k == "thermo_burn_a" -> addSkillGemDur("thermo", v)
                k.startsWith("cryo_coeff") -> addSkillGemDmg("cryo", v)
                k == "cryo_freeze_ag" -> addSkillGemDmg("cryo", v)
                k == "cryo_pierce_h" -> addSkillGemPierce("cryo", v.toInt())
                k.startsWith("arc_coeff") -> addSkillGemDmg("arc", v)
                k == "arc_splash_a" -> addSkillGemRadius("arc", v)
                k == "arc_para_g" -> addSkillGemDmg("arc", v)
                k.startsWith("crawler_dmg") -> { addSkillGemDmg("crawler", v); addSkillGemKb("crawler", sv) }
                k.startsWith("barrage_dmg") -> { addSkillGemDmg("star_barrage", v); addSkillGemRadius("star_barrage", sv) }
                k.startsWith("blade_dmg") -> { addSkillGemDmg("vibro_blade", v); addSkillGemKb("vibro_blade", sv) }
                k.startsWith("blade_pierce") -> addSkillGemPierce("vibro_blade", v.toInt())
                k.startsWith("napalm_dmg") -> addSkillGemDmg("napalm", v)
                k.startsWith("napalm_dur") -> addSkillGemDur("napalm", v) // Percentage, applied to the entire pool lifetime.
                k.startsWith("zero_field_dmg") -> { addSkillGemDmg("zero_field", v); addSkillGemRadius("zero_field", sv) }
                k == "laser_cd_h" -> addSkillGemCd("orbital_laser", v)
                k == "laser_dur_p" -> addSkillGemDur("orbital_laser", v)
                k == "beam_cd_g" -> addSkillGemCd("antimatter", v)
                k == "wind_pull_g" -> { addSkillGemDmg("singularity", v); addSkillGemKb("singularity", sv) }
                k.startsWith("orb_jump") -> addSkillGemPierce("quantum_orb", v.toInt())
            }
        }

        val critRateKeys = setOf("crit_rate", "crit_rate_a", "crit_rate_ag", "crit_rate_g", "crit_rate_p", "crit_rate_b")
        val critDmgKeys = setOf("crit_dmg_g", "crit_dmg_p")
        val cdKeys = setOf("cd", "cd_a", "cd_b")
        val gemCdReduction = gemKeysSum(cdKeys)
        val ccExtKeys = setOf("cc_ext_h", "cc_ext_a", "cc_ext_ag", "cc_ext_g", "cc_ext_p", "cc_ext")
        val fireKeys = setOf("fire_dmg_h", "fire_dmg_a", "fire_dmg", "fire_dmg_g", "fire_dmg_p", "fire_dmg_b")
        val iceKeys = setOf("ice_dmg_h", "ice_dmg_a", "ice_dmg", "ice_dmg_g", "ice_dmg_p", "ice_dmg_b")
        val elecKeys = setOf("elec_dmg_h", "elec_dmg_a", "elec_dmg_ag", "elec_dmg", "elec_dmg_p", "elec_dmg_b")
        val windKeys = setOf("wind_dmg_h", "wind_dmg_a", "wind_dmg_ag", "wind_dmg_g", "wind_dmg", "wind_dmg_b")
        val energyKeys = setOf("energy_dmg_h", "energy_dmg_a", "energy_dmg_ag", "energy_dmg_g", "energy_dmg_p", "energy_dmg")
        val physKeys = setOf("phys_dmg_h", "phys_dmg_a", "phys_dmg_ag", "phys_dmg_g", "phys_dmg_p", "phys_dmg_b")
        val fullHpKeys = setOf("full_hp_dmg_h", "full_hp_dmg_a", "full_hp_dmg_ag", "full_hp_dmg", "full_hp_dmg_p", "full_hp_dmg_b")
        val statusKeys = setOf("status_dmg_ag", "status_dmg_g", "status_dmg")
        val bossKeys = setOf("boss_dmg_ag", "boss_dmg_g", "boss_dmg")
        val first5Keys = setOf("first5_dmg_h", "first5_dmg_a", "first5_dmg_b")
        val lowWallKeys = setOf("low_wall_dmg_ag", "low_wall_dmg_g", "low_wall_dmg_p")
        val nearWallKeys = setOf("near_wall_dmg_g", "near_wall_dmg_p", "near_wall_dmg_b")
        val explKeys = setOf("expl_dmg_h", "expl_dmg_a", "expl_dmg_ag", "expl_dmg_g", "expl_dmg_p", "expl_dmg_b")
        val outDmgKeys = setOf("out_dmg_g", "out_dmg_p")

        return CombatBonuses(
            atkFlat = baseAtk + equippedSkinAtkFlat,
            gunAtkFlat = gunAtkFlat,
            physicalSkillAtkFlat = physicalSkillAtkFlat,
            atkPct = resAtkPct + cmdAtkPct + extraSkinAtkPct,
            gunResearchBonus = gunResearchBonus,
            gunResearchLevel = save.gunResearchLevel,
            gunDmgBonus = armguardGunDmg + gunCoeffBonus,
            gunCoeffBonus = gunCoeffBonus,
            gunPierceDmgDelta = gunPierceDelta,
            gunVolleyDmgDelta = gunVolleyDelta,
            prismaticFinalDamageBySkill = coreFinalDmg,
            ignoreSoftDr = gemKeysMax(setOf("ignore_dr")).coerceAtMost(0.70f),
            critRate = (0.10f + helmetCrit + cmdCritBonus + gemKeysSum(critRateKeys)).coerceAtMost(0.90f),
            // STRICT Rule 2: Base crit damage multiplier = 125% (1.25×), NEVER 150% or 175%!
            critDmg = 1.25f + resCritDmg + glovesCritDmg + coreBonusCritDmg + gemKeysSum(critDmgKeys),
            pctHpGeneric = gemKeysMax(setOf("hp_pct_dmg")),
            pctHpCrit = pctCritTotal,
            pctHpCritAtkCapMul = pctCritCapMul,
            pctHpBurn = if ("core_napalm" in activeCoreStars) 0.005f else 0f,
            instantKillChance = gemSum("instakill").coerceAtMost(0.10f),
            instantKillAtkCapMul = preset.filter { it.affixKey == "instakill" }.maxOfOrNull { g ->
                if (g.secondaryValue > 0f) g.secondaryValue else when (g.rarity) {
                    7 -> 10_000f
                    6 -> 5_000f
                    else -> 2_500f
                }
            } ?: 2_500f,
            teleportChance = gemSum("teleport").coerceAtMost(0.10f),
            extraVolley = gemIntSum("volley").coerceIn(0, 1),
            extraPierce = gemKeysIntSum(gunPierceKeys).coerceAtMost(6),
            allSkillPierce = gemKeysIntSum(setOf("all_pierce_g", "all_pierce_p")).coerceAtMost(6),
            infiniteFirepower = infFireSec > 0f,
            infiniteFirepowerSec = infFireSec,
            cdReduction = (pantsCd + gemCdReduction).coerceAtMost(0.50f),
            wallGemCdReduction = gemCdReduction.coerceIn(0f, .50f),
            killCdReduce = gemSum("drone_kill_cd_p").coerceAtMost(0.60f),
            arcKillAllCdReduce = gemSum("arc_kill_all_cd").coerceAtMost(0.25f),
            ccDurationBonus = gemKeysSum(ccExtKeys) + (if ("core_cryo" in activeCoreStars) 0.30f else 0f),
            extraFreeRefresh = 0,
            fireDmgBonus = skinElementBonus("cmd_crimson") +
                coreElements.getValue(ElementType.FIRE) + extraSkinFire * 0.55f +
                gemKeysSum(fireKeys),
            iceDmgBonus = skinElementBonus("cmd_glacier") +
                coreElements.getValue(ElementType.ICE) + extraSkinIce * 0.55f +
                gemKeysSum(iceKeys),
            electricDmgBonus = coreElements.getValue(ElementType.ELECTRIC) + extraSkinElec * 0.55f +
                gemKeysSum(elecKeys),
            windDmgBonus = coreElements.getValue(ElementType.WIND) + extraSkinWind * 0.55f + gemKeysSum(windKeys),
            energyDmgBonus = coreElements.getValue(ElementType.ENERGY) + extraSkinEnergy * 0.55f + gemKeysSum(energyKeys),
            physDmgBonus = gemKeysSum(physKeys) + coreElements.getValue(ElementType.PHYSICAL),
            first5WaveDmgBonus = gemKeysSum(first5Keys),
            lowWallHpDmgBonus = gemKeysSum(lowWallKeys),
            nearWall400DmgBonus = gemKeysSum(nearWallKeys),
            allExplosionDmgBonus = gemKeysSum(explKeys),
            outputDmgBonus = gemKeysSum(outDmgKeys),
            outputFluctMax = gemSum("out_fluct_ag"),
            skillSpeedBonus = gemSum("skill_speed_b"),
            fullHpDmgBonus = gemKeysSum(fullHpKeys),
            statusDmgBonus = gemKeysSum(statusKeys),
            shieldBreakBonus = (if ("core_arc" in activeCoreStars) 0.45f else 0f),
            critHealWall = 0f,
            levelUpHealWallPct = gemSum("lvup_heal_wall"),
            killHealWallFlat = gemSum("kill_heal_wall"),
            eliteBossKillHealPct = gemSum("elite_kill_heal"),
            lowWall25InvulnSec = gemSum("low_wall_invuln"),
            ammoSaveChance = gemSum("ammo_save").coerceAtMost(0.35f),
            perSkillLearnedDmg = gemSum("per_skill_dmg"),
            extraCastChance = gemSum("extra_cast").coerceAtMost(0.35f),
            fullHpGuaranteedCrit = preset.any { it.affixKey == "full_hp_crit" && it.value > 0f },
            gunStunChance = gemSum("gun_stun").coerceAtMost(0.20f),
            gunFreezeChance = gemSum("gun_freeze").coerceAtMost(0.20f),
            gunGrievousChance = gemSum("gun_grievous").coerceAtMost(0.20f),
            cryoStartExtra = gemIntSum("cryo_init_extra"),
            perSkillGemDmgBonus = perSkillGemDmg,
            perSkillGemPierceBonus = perSkillGemPierce,
            perSkillGemCdBonus = perSkillGemCd,
            perSkillGemDurBonus = perSkillGemDur,
            perSkillGemRadiusBonus = perSkillGemRadius,
            perSkillGemKbBonus = perSkillGemKb,
            defLossCrawlerPct = gemSum("loss_hp_crawler_h"),
            defLoss20CrawlerCount = gemIntSum("loss_20_crawler_a"),
            defLossAirstrikePct = gemSum("loss_hp_barrage_a"),
            barrageDropCritBonus = gemSum("barrage_crit_h"),
            orbKillFieldSec = gemSum("orb_kill_field_h"),
            thermoWallBounces = gemIntSum("thermo_bounce_h"),
            beamStunChance = gemSum("beam_stun_a").coerceAtMost(0.45f),
            crawlerExtraSlowSec = gemSum("crawler_slow_a"),
            iceGemFrostbiteStacks = gemIntSum("ice_frostbite_gem").coerceAtMost(6),
            iceGemFrostbiteDmgMul = preset.firstOrNull { it.affixKey == "ice_frostbite_gem" }?.secondaryValue ?: 0f,
            orbIgniteSec = gemSum("orb_ignite_a"),
            droneWallBounceDmgPct = gemSum("drone_wall_ag"),
            beamIceRefractChance = gemSum("beam_ice_ref_ag").coerceAtMost(0.50f),
            laserIceRefractChance = gemSum("laser_ice_ref_ag").coerceAtMost(1.0f),
            cryoExtraFreezeSec = preset.firstOrNull { it.affixKey == "cryo_freeze_ag" }?.secondaryValue ?: 0f,
            thermoReboundEnabled = preset.any { it.affixKey == "thermo_rebound_ag" && it.value > 0f },
            arcSpawnOrbJumps = gemIntSum("arc_spawn_orb_g").coerceAtMost(8),
            arcExtraParaSec = preset.firstOrNull { it.affixKey == "arc_para_g" }?.secondaryValue ?: 0f,
            windStatusDamage = gemKeysSum(setOf("wind_status_h", "wind_status_a", "wind_status_b")),
            windMiniDamage = gemSum("wind_mini_h"),
            windSpawnBladeChance = gemSum("wind_spawn_blade_g").coerceAtMost(0.35f),
            bladeIceShardPct = gemSum("blade_ice_shard_p"),
            cryoEndBoomChance = gemSum("cryo_end_boom_p").coerceAtMost(1.0f),
            thermoKillSparkChance = gemSum("thermo_spark_p").coerceAtMost(1.0f),
            bladeGrievousPct = gemSum("blade_grievous_p"),
            wallMaxHp = finalWallHp,
            wallDamageReduce = ((save.wallLevel * 0.005f).coerceAtMost(0.35f) + armorRed + wallSkinRed).coerceAtMost(0.65f),
            flatWallDr = flatWallDr,
            defenseSkillLevel = defenseSkillLv,
            wallBlocks = wallBlocks70 + wallBlocks60,
            wallBlocks70 = wallBlocks70,
            wallBlocks60 = wallBlocks60,
            wallShieldLv = shieldLv,
            wallRepairLv = repairLv,
            wallThornsLv = thornsLv,
            wallRepulsorLv = repulsorLv,
            hasShieldGrid = shieldLv > 0,
            hasAutoRepair = repairLv > 0,
            hasThorns = thornsLv > 0,
            xpBonus = if (hasVivi) 0.15f else 0f,
            bossDmgBonus = bootsBossDmg + gemKeysSum(bossKeys),
            startCoreSkill = core?.coreSkillId.orEmpty(),
            commanderSkinId = activeCmdId,
            commanderSkinStar = equippedSkinStars[activeCmdId] ?: 0,
            gunSkinId = active.gunSkinId,
            gunSkinStar = gunStar,
            coreSkinId = activeCoreId,
            equippedCoreStars = activeCoreStars,
            coreTier = coreTier,
            coreStar = coreStar,
            coreStarDmgBonus = coreStarBonus,
            prismaticDraftWeightBonus = prismaticWeightBonus,
            prismaticCoreSkillId = if (coreTier == CoreTier.PRISMATIC) core?.coreSkillId else prismCoreWeights.keys.firstOrNull(),
            equippedCoreGroups = explicitCoreGroups,
            equippedPrismaticCoreIds = cleanPrismCores,
            equippedSkinGroups = explicitSkinGroups,
            perSkillCoreDmgBonus = perSkillCoreDmg,
            perSkillSkinDmgBonus = perSkillSkinDmg,
            prismaticCoreWeights = prismCoreWeights,
            prismaticCoreGuarantees = prismCoreGuarantees,
            initialLearnedSkillsFromCores = initialSkillsFromCores.toList(),
            coreGrantedEntriesBySkill = coreGrantedEntriesBySkill.mapValues { it.value.toList() },
            equippedRegularSkinIds = activeRegularSkins,
            equippedPrismaticSkinIds = activePrismSkins,
            equippedSkinStars = equippedSkinStars,
            coreBonusCritDmg = coreBonusCritDmg,
            wallSkinId = active.activeWallId,
            wallSkinStar = wallSkinStar,
            activeWallStars = walls,
            mercLeftId = active.mercLeftId,
            mercRightId = active.mercRightId,
            mercCodexAtk = mercCodexAtk,
            mechId = if (BuildConfig.OFFLINE_ONLY) "" else save.mechId,
            equippedMechs = sanitizeEquippedMechs(save.equippedMechs),
            equippedChipSet = if (BuildConfig.OFFLINE_ONLY) "" else save.equippedChipSet,
            bulletColorHex = gun.bulletColorHex,
            gearLevelResonanceTier = lvRes,
            gearRarityResonanceTier = rarRes,
            skinCollectionAtk = skinColAtk,
            gunCollectionDmgBonus = gunSkinCollectionBonus,
            equippedGems = preset.associateBy { it.affixKey },
            openingDraft = preset.any { it.affixKey == "opening_draft" && it.value > 0f },
            deepFreezeChance = gemKeysMax(setOf("deep_freeze")),
            iceFirstHitCdRefund = gemKeysMax(setOf("ice_first_cd")),
            pctHpWind = gemKeysMax(setOf("wind_pct")),
            pctHpElecBurn = gemKeysMax(setOf("elec_burn_pct")),
            pctHpAirstrike = gemKeysMax(setOf("airstrike_pct")),
            pctHpThermo = gemKeysMax(setOf("thermo_pct")),
            pctHpLaser = gemKeysMax(setOf("laser_pct")),
            pctHpBlade = 0f,
            pctHpOrb = 0f,
            pctHpCrawler = 0f,
            playerPower = ratingForLoadout(active, skinColAtk).total,
        )
    }
}
