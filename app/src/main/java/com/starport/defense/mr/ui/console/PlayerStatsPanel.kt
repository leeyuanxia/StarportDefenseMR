package com.starport.defense.mr.ui.console

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.WallCatalog
import com.starport.defense.mr.domain.engine.*
import com.starport.defense.mr.domain.model.*
import com.starport.defense.mr.ui.components.FrostedSegmentBar
import com.starport.defense.mr.ui.components.spatialClickable
import com.starport.defense.mr.ui.theme.AppColors
import java.util.Locale

private fun Int.points() = String.format(Locale.US, "%,d", this)
private fun Float.decimals() = String.format(Locale.US, "%.2f", this).trimEnd('0').trimEnd('.')
private fun Float.percent() = (this * 100f).decimals() + "%"
private fun Float.delta() = (if (this > 0f) "+" else "") + percent()
private fun Float.factor() = "×" + decimals()

@Composable
internal fun PlayerStatsPanel(save: PlayerSaveState, onClose: () -> Unit) {
    val stats = remember(save) { StarportCatalog.computeBonuses(save) }
    var page by remember { mutableIntStateOf(0) }
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier.width(972.dp).heightIn(max = 550.dp).fillMaxHeight(0.98f)
            .clip(shape).background(Color(0xFF111B2E))
            .border(1.dp, Color(0x556CA2D2), shape).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("角色属性", color = AppColors.warmWhite, fontSize = 21.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.width(20.dp))
            Text("LV.${save.commanderLevel}    战力 ${stats.playerPower.points()}",
                color = AppColors.amberBright, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("宝石方案 ${save.activePreset + 1}  ·  局外属性", fontSize = 13.sp, color = AppColors.mutedText)
            Spacer(Modifier.width(20.dp))
            Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF293C55))
                .spatialClickable(onClick = onClose).padding(horizontal = 22.dp, vertical = 10.dp)) {
                Text("关闭", fontSize = 14.sp, color = AppColors.warmWhite, fontWeight = FontWeight.Bold)
            }
        }
        FrostedSegmentBar(
            listOf("属性总览", "枪械与技能", "控制与防线", "百分比伤害", "战力来源"),
            page, { page = it },
        )
        key(page) {
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (page) {
                    0 -> Overview(stats, save)
                    1 -> SkillDetails(save, stats)
                    2 -> ControlDetails(stats, save)
                    3 -> PercentDetails(stats)
                    4 -> RatingDetails(save)
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, hint: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(3.dp, 15.dp).background(AppColors.keplerAmber))
        Text(title, color = AppColors.warmWhite, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        if (hint.isNotEmpty()) Text(hint, color = AppColors.hintText, fontSize = 12.5.sp)
    }
}

@Composable
private fun StatRows(vararg items: Pair<String, String>, elements: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        items.asList().chunked(3).forEachIndexed { row, cells ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                cells.forEachIndexed { col, (label, value) ->
                    val ink = if (elements) ElementType.entries[row * 3 + col].color else AppColors.shieldCyan
                    Row(Modifier.weight(1f).height(37.dp).background(ink.copy(alpha = 0.075f), RoundedCornerShape(9.dp))
                        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, color = AppColors.mutedText, fontSize = 13.sp)
                        Spacer(Modifier.weight(1f))
                        Text(value, color = ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
                repeat(3 - cells.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Overview(s: CombatBonuses, save: PlayerSaveState) = with(s) {
    val gunLevel = save.skillLevels["gun"] ?: 0
    SectionTitle("基础属性", "主弹基础伤害按普通子弹计算，尚未计入火力倍率、距离、暴击和目标减免")
    StatRows(
        "面板攻击" to panelAttack().decimals(), "枪械攻击" to gunAttack().decimals(),
        "主弹基础伤害" to gunShotBase(gunAttack(), gunLevel).decimals(),
        "暴击率" to critRate.percent(), "暴击伤害" to critDmg.percent(), "枪械增伤" to gunDmgBonus.delta(),
        "负面延长" to ccDurationBonus.delta(), "技能冷却缩减" to cdReduction.percent(), "防线生命" to wallMaxHp.points(),
    )
    SectionTitle("各系伤害", "含核心、皮肤与宝石。普通弹和分裂弹享受物理加成，转属性后只享受对应系加成")
    StatRows(*ElementType.entries.map {
        val bonus = elementDamageBonus(it)
        "${it.displayName}系" to "${(1f + bonus).factor()}   ${bonus.delta()}"
    }.toTypedArray(), elements = true)
    SectionTitle("其中 · 已装配核心", "同系核心按星级全额相加。仅穿戴外观不生效，技能专属增伤单独计算")
    val coreElements = StarportCatalog.coreElementBonuses(equippedCoreStars)
    StatRows(*ElementType.entries.map {
        "${it.displayName}系" to coreElements.getValue(it).delta()
    }.toTypedArray(), elements = true)
    SectionTitle("额外伤害", "条件增伤仅在满足条件时生效")
    StatRows("输出增伤" to outputDmgBonus.delta(), "通用最终增伤" to finalDmgBonus.delta(), "精英与首领增伤" to bossDmgBonus.delta(),
        "异常目标增伤" to statusDmgBonus.delta(), "近墙增伤" to nearWall400DmgBonus.delta(), "破盾增伤" to shieldBreakBonus.delta())
    if (prismaticFinalDamageBySkill.isNotEmpty()) {
        StatRows(*prismaticFinalDamageBySkill.map { (id, bonus) ->
            "${StarportCatalog.skillMap[id]?.name ?: id}终伤" to bonus.delta()
        }.toTypedArray())
    }
    val equipment = StarportCatalog.gearAttack(save)
    val skin = atkFlat - StarportCatalog.STARTING_ATTACK - equipment - skinCollectionAtk
    SectionTitle("面板攻击构成", "基础与装备、皮肤加成相加，再计算攻击增幅。佣兵攻击只作用于佣兵")
    StatRows("初始攻击" to StarportCatalog.STARTING_ATTACK.points(), "六部位装备" to equipment.points(),
        "皮肤图鉴" to skinCollectionAtk.points(), "生效皮肤" to skin.points(),
        "装备与皮肤增幅" to atkPct.delta(), "佣兵专属加成" to mercCodexAtk.points())
}

@Composable
private fun SkillDetails(save: PlayerSaveState, s: CombatBonuses) = with(s) {
    SectionTitle("枪械  LV.${save.skillLevels["gun"] ?: 0}", "研究 LV.$gunResearchLevel   ·   转属性后保留枪攻，失去物理加成，对应系增伤替代普通枪械增伤")
    StatRows(
        "主弹系数" to BattleSimulation.GUN_MAIN_COEFF.percent(), "次级弹占主弹" to SecondaryDamage.split(1f, save.skillLevels["gun"] ?: 1, false).percent(),
        "基础火力倍率" to BattleSimulation.GUN_BASE_FIREPOWER_MUL.factor(),
        "研究增伤" to gunResearchBonus.delta(), "枪皮收藏系数" to gunCollectionDmgBonus.delta(),
        "枪械增伤（含宝石）" to gunDmgBonus.delta(),
        "物理系增伤" to physDmgBonus.delta(), "枪械核心增伤" to (perSkillCoreDmgBonus["gun"] ?: 0f).delta(),
        "穿透伤害修正" to gunPierceDmgDelta.delta(), "齐射伤害修正" to gunVolleyDmgDelta.delta(),
        "额外穿透" to extraPierce.toString(), "额外齐射" to extraVolley.toString(), "物理固定攻击" to physicalSkillAtkFlat.toString(),
    )
    SectionTitle("已解锁技能", "宝石列为折算后实际增幅。一阶倍率含等级、核心、皮肤与宝石，另乘技能系数及各系倍率")
    SkillLine("技能", "等级", "技能系数", "专属宝石增伤", "一阶倍率", AppColors.hintText)
    StarportCatalog.unlockedActiveSkills(save.commanderLevel).forEach { skill ->
        val level = save.skillLevels[skill.id] ?: 0
        SkillLine(skill.name, "LV.$level", skill.coeffLabel,
            (perSkillGemDmgBonus[skill.id] ?: 0f).delta(), activeSkillScale(skill.id, level).factor(), skill.element.color)
    }
}

@Composable
private fun SkillLine(name: String, level: String, base: String, gem: String, scale: String, ink: Color) {
    Row(Modifier.fillMaxWidth().background(Color(0x0CFFFFFF), RoundedCornerShape(8.dp))
        .padding(horizontal = 12.dp, vertical = 7.dp)) {
        Text(name, Modifier.weight(1.25f), color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text(level, Modifier.weight(0.7f), color = AppColors.mutedText, fontSize = 13.sp)
        Text(base, Modifier.weight(1.5f), color = AppColors.warmWhite, fontSize = 13.sp)
        Text(gem, Modifier.weight(1f), color = AppColors.mutedText, fontSize = 13.sp)
        Text(scale, Modifier.weight(0.65f), color = ink, fontSize = 13.sp)
    }
}

@Composable
private fun ControlDetails(s: CombatBonuses, save: PlayerSaveState) = with(s) {
    SectionTitle("负面状态", "负面延长宝石可镶嵌在六个部位，单颗增加 10% 到 50%。控制时长还受目标抗性和免疫影响")
    StatRows("负面延长" to ccDurationBonus.delta(), "异常目标增伤" to statusDmgBonus.delta(), "深度冻结概率" to deepFreezeChance.percent(),
        "子弹眩晕" to gunStunChance.percent(), "子弹冰冻" to gunFreezeChance.percent(), "子弹重伤" to gunGrievousChance.percent())
    SectionTitle("触发与冷却", "传送和秒杀仅对普通怪物生效")
    StatRows("传送概率" to teleportChance.percent(), "秒杀概率" to instantKillChance.percent(), "无视减伤概率" to ignoreSoftDr.percent(),
        "冷却缩减" to cdReduction.percent(), "击杀减冷却" to "${killCdReduce.decimals()} 秒", "额外刷新" to extraFreeRefresh.toString())
    SectionTitle("防线")
    StatRows("防线生命" to wallMaxHp.points(), "百分比减伤" to wallDamageReduce.percent(), "固定减伤" to flatWallDr.toString(),
        "免伤次数" to wallBlocks.toString(), "升级回血" to levelUpHealWallPct.percent(), "击杀回血" to killHealWallFlat.decimals())
    val walls = remember(save.cosmeticStars) { WallCatalog.collectionBonus(save) }
    SectionTitle("城墙收藏", "解锁即生效，无需装配。收藏耐久计入基础值，已包含在上方防线数据中")
    StatRows("已解锁 / 满星" to "${walls.unlocked} / ${walls.maxed}",
        "收藏基础耐久" to "+${walls.durability.points()}", "收藏固定减伤" to "+${walls.flatReduction}")
}

@Composable
private fun PercentDetails(s: CombatBonuses) = with(s) {
    SectionTitle("通用百分比伤害", "显示词条比例，实际伤害还受触发条件、攻击上限与怪物减免影响")
    StatRows("伤害百分比" to pctHpGeneric.percent(), "暴击百分比" to pctHpCrit.percent(), "燃烧百分比" to pctHpBurn.percent())
    SectionTitle("技能百分比宝石", "不同技能有各自的触发条件，持续伤害按每次结算计算上限")
    StatRows("引力飓风眼" to pctHpWind.percent(), "天穹雷矛" to pctHpElecBurn.percent(), "星火熔爆弹" to pctHpThermo.percent(),
        "星舰天火雨" to pctHpAirstrike.percent(), "天眼追踪束" to pctHpLaser.percent())
    val attack = panelAttack()
    SectionTitle("单次追加伤害上限", "面板攻击 ${attack.decimals()}   ·   未镶嵌的词条不生效。战力、枪械专属攻击和临时增益均不计入上限")
    fun ceiling(value: Float, factor: Float) = if (value > 0f) (attack * factor).decimals() else "未镶嵌"
    StatRows("伤百  ×${pctHpGenericAtkCapMul.decimals()}" to ceiling(pctHpGeneric, pctHpGenericAtkCapMul), "暴百  ×${pctHpCritAtkCapMul.decimals()}" to ceiling(pctHpCrit, pctHpCritAtkCapMul),
        "秒杀" to ceiling(instantKillChance, instantKillAtkCapMul),
        "天火  ×10万" to ceiling(pctHpAirstrike, BattleSimulation.AIRSTRIKE_GEM_CAP),
        "其余技能  ×15万" to ceiling(maxOf(pctHpWind, pctHpElecBurn, pctHpThermo, pctHpLaser), BattleSimulation.L2_PERCENT_ATK_CAP_MUL))
}

@Composable
private fun RatingDetails(save: PlayerSaveState) {
    val score = remember(save) { StarportCatalog.powerBreakdown(save) }
    val gems = save.gemPresets.getOrNull(save.activePreset).orEmpty().values.flatten()
    val stage = save.selectedStageId
    SectionTitle("战力构成", "第 $stage 关推荐 ${StarportCatalog.recommendedPowerForStage(stage).points()}   ·   战力仅供参考，通关还取决于搭配和操作")
    val rows = listOf(
        Triple("已镶宝石", "${gems.size} 颗，按品质 ${(1..7).joinToString("/") { StarportCatalog.gemRatingFor(it).toString() }}，核心宝石另加 300", score.gems),
        Triple("技能等级", "已解锁技能合计 ${score.skills / 100} 级，每级 100", score.skills),
        Triple("枪械研究", "从 1 级起，每次升级 25", score.research),
        Triple("装备养成", "强化每级 190，品级合计 ${save.equipSlots.values.sumOf { it.rarity.coerceIn(0, 7) * 520 }}，超过 1 阶后每阶 260", score.equipment),
        Triple("装备共鸣", "强化共鸣每档 850，品级共鸣每档 1,400", score.resonance),
        Triple("城墙与机关", "城墙每级 240，机关每级 320", score.wall),
        Triple("人物与城墙图鉴", "每点收藏攻击力折算 12", score.collection),
        Triple("枪械皮肤", "每星 +${StarportCatalog.GUN_SKIN_PERCENT_PER_STAR}% 枪伤系数，战力每星 +${StarportCatalog.GUN_SKIN_POWER_PER_STAR}", score.gunSkins),
        Triple("效果槽", "已生效的人物皮肤与核心每星 120，单独穿戴外观不加分", score.effects),
    )
    rows.forEach { (title, hint, points) ->
        val share = points.toFloat() / score.total.coerceAtLeast(1)
        Column(Modifier.background(Color(0x0CFFFFFF), RoundedCornerShape(9.dp)).padding(horizontal = 13.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.width(110.dp), color = AppColors.warmWhite, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(hint, Modifier.weight(1f), color = AppColors.mutedText, fontSize = 13.sp)
                Text(share.percent(), Modifier.width(95.dp), color = AppColors.shieldCyan, fontSize = 13.sp)
                Text(points.points(), color = AppColors.amberBright, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            if (share > 0f) Box(Modifier.padding(top = 5.dp).fillMaxWidth(share.coerceAtMost(1f)).height(3.dp)
                .background(AppColors.shieldCyan, RoundedCornerShape(3.dp)))
        }
    }
    Text("战力只用于实力对照，不参与伤害、奖励或关卡解锁。", color = AppColors.mutedText, fontSize = 13.sp)
}
