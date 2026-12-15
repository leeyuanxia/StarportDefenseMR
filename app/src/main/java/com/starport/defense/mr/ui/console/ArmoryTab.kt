package com.starport.defense.mr.ui.console

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.*
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.DailyForge
import com.starport.defense.mr.domain.engine.GearForging
import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.state.StarportViewModel
import com.starport.defense.mr.ui.components.AssetImage
import com.starport.defense.mr.ui.components.FrostedPillChip
import com.starport.defense.mr.ui.components.FrostedSegmentBar
import com.starport.defense.mr.ui.components.PedestalShowcase
import com.starport.defense.mr.ui.components.SmallTag
import com.starport.defense.mr.ui.components.TacticalCard
import com.starport.defense.mr.ui.components.spatialClickable
import com.starport.defense.mr.ui.theme.AppColors

private val armoryTabs = listOf(0 to "装备与宝石", 1 to "装备强化", 2 to "装备升品与换装")

@Composable
fun ArmoryTab(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val bagOpen = state.armorySub == 0 || state.armorySub == 3
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(Modifier.fillMaxWidth().height(40.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            FrostedSegmentBar(
                options = armoryTabs.map { it.second },
                selectedIndex = if (bagOpen) 0 else state.armorySub,
                onSelect = { vm.selectArmorySub(armoryTabs[it].first) },
            )
            if (state.armorySub == 2) {
                Text("高阶装备来自环球救援　·　锻造石  ${state.save.forgeStones}", color = AppColors.amberBright, fontSize = 14.sp)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("镶嵌方案", color = AppColors.hintText, fontSize = 12.sp)
                    listOf("1　推关通用", "2　首领爆发", "3　极寒控场").forEachIndexed { idx, label ->
                        FrostedPillChip(label, state.save.activePreset == idx, { vm.selectPreset(idx) })
                    }
                }
            }
        }
        if (bagOpen) {
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                GemLoadoutBoard(state, vm, Modifier.width(478.dp).fillMaxHeight(), state.gemQuery.slot) { slot ->
                    vm.filterGemBag(state.gemQuery.copy(slot = slot.takeUnless { it == state.gemQuery.slot }))
                }
                GemInventoryPanel(state, vm, Modifier.weight(1f).fillMaxHeight())
            }
        } else GearForgeView(state, vm)
    }
}

@Composable
private fun ColumnScope.GearForgeView(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val sel = state.selectedGearSlot
    val eq = state.save.equipSlots[sel] ?: return
    val rc = AppColors.rarityColor(eq.grade)

    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(0.46f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            EquipSlot.entries.forEach { slot ->
                val item = state.save.equipSlots[slot] ?: return@forEach
                val active = slot == sel
                val col = AppColors.rarityColor(item.grade)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(55.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (active) AppColors.cardSelected else Color(0xB80E1422))
                        .border(1.5.dp, if (active) AppColors.keplerAmber else col.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .spatialClickable { vm.selectGearSlot(slot) }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AssetImage(slot.assetPath, slot.displayName, Modifier.size(38.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${slot.displayName}  ${item.tier} 阶  ·  强化 +${item.level}", color = AppColors.warmWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                        Text("装备攻击 +${item.atkBonus}${if (item.hpBonus > 0) " · 防线生命 +${item.hpBonus}" else ""}", color = AppColors.hintText, fontSize = 11.sp)
                    }
                    if (state.armorySub == 2) {
                        val stock = state.save.spareGear[slot].orEmpty()
                        val count = stock.values.sumOf { it.toLong() }
                        if (GearForging.upgradeBlockReason(state.save, slot) == null) {
                            SmallTag("可升品", AppColors.success)
                        }
                        if (stock.keys.any { GearForging.equipBlockReason(state.save, slot, it) == null }) {
                            SmallTag("可换装", AppColors.shieldCyan)
                        }
                        Text("备件 ×$count", color = if (count > 0) AppColors.shieldCyan else AppColors.hintText, fontSize = 12.sp)
                    }
                    SmallTag(gearGradeName(item), col, AppColors.rarityInk(item.grade))
                }
            }
        }

        TacticalCard(Modifier.weight(0.54f).fillMaxHeight(), padding = 16.dp) {
            if (state.armorySub == 2) {
                GearTierPanel(state.save, eq, vm)
                return@TacticalCard
            }
            val (lvResTier, rarResTier) = StarportCatalog.computeGearResonance(state.save)
            val minLv = state.save.equipSlots.values.minOfOrNull { it.level } ?: 0
            val minRar = state.save.equipSlots.values.minOfOrNull { it.grade } ?: 1
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("${sel.displayName}  ${eq.tier} 阶  ·  强化 +${eq.level}", style = PicoTheme.typography.headlineSmall, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
                    SmallTag("${gearGradeName(eq)} · 品级 ${eq.grade}/${GearForging.MAX_RARITY}", rc, AppColors.rarityInk(eq.grade))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallTag("强化共鸣 ${lvResTier}/4（最低 +$minLv）", if (lvResTier > 0) AppColors.success else Color(0x30FFFFFF), if (lvResTier > 0) AppColors.darkInk else AppColors.warmWhite)
                    SmallTag("品级共鸣 ${rarResTier}/4（最低${AppColors.rarityName(minRar)}）", if (rarResTier > 0) AppColors.rarityColor(5) else Color(0x30FFFFFF), if (rarResTier > 0) AppColors.darkInk else AppColors.warmWhite)
                }
                val cost = DailyForge.upgradeCost(eq.level)
                val blocked = DailyForge.levelBlock(state.save, eq.level)
                val available = state.save.dailyForge.forgeBalance
                Row(Modifier.fillMaxWidth().spatialClickable { vm.openDaily() }.padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(blocked ?: if (cost > 0) "强化另需 $cost 点打造进度 · 持有 $available" else "打造进度 $available · 上限 +${DailyForge.gearLimit(state.save)}",
                        color = if (available < cost) AppColors.warning else AppColors.shieldCyan, fontSize = 12.sp)
                    Text("每日活跃  ›", fontSize = 12.sp, color = AppColors.amberBright, fontWeight = FontWeight.Bold)
                }
                PedestalShowcase(rc, 102.dp) {
                    AssetImage(sel.assetPath, sel.displayName, Modifier.size(102.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("六部位装备攻击合计 ${state.save.equipSlots.values.sumOf { it.atkBonus }} ÷ 3 向下取整，角色基础攻击 +${StarportCatalog.gearAttack(state.save)}", color = AppColors.shieldCyan, fontSize = 12.sp)
                    Text("装备攻击 +${eq.atkBonus}${if (eq.hpBonus > 0) " ｜ 防线耐久 +${eq.hpBonus}" else ""} ｜ 部位专精：${sel.focus}", color = AppColors.warmWhite, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    val nextGear = eq.copy(level = eq.level + 1)
                    val attackGain = nextGear.atkBonus - eq.atkBonus
                    val totalAttack = state.save.equipSlots.values.sumOf { it.atkBonus }
                    val baseGain = (totalAttack + attackGain) / 3 - totalAttack / 3
                    Text(if (eq.level >= 150) "已达完美强化" else "强化至 ${nextGear.level} 级  ·  装备攻击 +$attackGain  ·  角色基础攻击 +$baseGain",
                        color = AppColors.shieldCyan, fontSize = 11.5.sp)
                    if (eq.level < 150) Text("强化消耗：🪙 ${eq.upgradeCostGold} · 📜 图纸×${eq.upgradeCostBlueprint}（持有 ${state.save.blueprints} 张）", color = AppColors.mutedText, fontSize = 11.5.sp)
                    val gradeHint = if (eq.grade == GearForging.MAX_RARITY) "品级已满" else
                        "升至${AppColors.rarityName(eq.grade + 1)}需 ${GearForging.upgradeCost(eq)} 枚锻造石"
                    Text("$gradeHint  ·  更高阶装备可在环球救援获得", color = AppColors.hintText, fontSize = 11.sp)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.selectArmorySub(2) },
                        size = ButtonDefaults.Small,
                        modifier = Modifier.weight(1f),
                    ) { Text("升品与换装", maxLines = 1, softWrap = false) }
                    Button(
                        onClick = { vm.upgradeLowestGear() },
                        size = ButtonDefaults.Small,
                        modifier = Modifier.weight(0.95f),
                    ) { Text("一键强最低", maxLines = 1, softWrap = false) }
                    Button(
                        onClick = { vm.upgradeSelectedGear() },
                        enabled = blocked == null,
                        size = ButtonDefaults.Small,
                        modifier = Modifier.weight(0.85f),
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                    ) { Text("强化 +1", maxLines = 1, softWrap = false) }
                }
            }
        }
    }
}
