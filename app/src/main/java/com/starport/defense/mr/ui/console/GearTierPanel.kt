package com.starport.defense.mr.ui.console

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Text
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.GearForging
import com.starport.defense.mr.domain.model.EquipSlotState
import com.starport.defense.mr.domain.model.PlayerSaveState
import com.starport.defense.mr.domain.model.SortieMode
import com.starport.defense.mr.state.StarportViewModel
import com.starport.defense.mr.ui.components.AssetImage
import com.starport.defense.mr.ui.components.DarkCircleAction
import com.starport.defense.mr.ui.components.FrostedPillChip
import com.starport.defense.mr.ui.theme.AppColors

private enum class GearAction { GRADE, EQUIP, SALVAGE }

internal fun gearGradeName(item: EquipSlotState): String =
    if (item.rarity == 1) "普通·旧制" else AppColors.rarityName(item.grade)

@Composable
internal fun GearTierPanel(save: PlayerSaveState, item: EquipSlotState, vm: StarportViewModel) {
    val slot = item.slot
    val name = slot.displayName
    val stock = save.spareGear[slot].orEmpty()
    val cost = GearForging.upgradeCost(item)
    val gradeBlock = GearForging.upgradeBlockReason(save, slot)
    val next = if (item.grade < GearForging.MAX_RARITY) item.copy(rarity = item.grade + 1) else null

    // Invalidate the entire quote after a slot change or a mutation to any displayed balance.
    key(slot, save.equipSlots, stock, save.forgeStones) {
        val tiers = remember { stock.filterValues { it > 0 }.keys.sortedDescending() }
        var selectedTier by rememberSaveable { mutableIntStateOf(tiers.firstOrNull() ?: 0) }
        val tier = selectedTier.takeIf { it in tiers } ?: tiers.firstOrNull() ?: 0
        val quantity = stock[tier] ?: 0
        var requestedCount by rememberSaveable(tier) { mutableIntStateOf(1) }
        val count = requestedCount.coerceIn(1, quantity.coerceAtLeast(1))
        // Returning from a modal restores the quote inputs, never a pending consumption.
        var pending by remember { mutableStateOf<GearAction?>(null) }
        val gain = GearForging.salvageValue(tier).toLong() * count
        val remaining = quantity - count
        val canSalvage = count in 1..quantity && gain + save.forgeStones <= Int.MAX_VALUE
        val canEquip = quantity > 0 && GearForging.equipBlockReason(save, slot, tier) == null
        val action = pending
        if (action != null) {
            val valid = when (action) {
                GearAction.GRADE -> next != null && gradeBlock == null
                GearAction.EQUIP -> canEquip
                GearAction.SALVAGE -> canSalvage
            }
            val title = when (action) {
                GearAction.GRADE -> "$name  ·  ${gearGradeName(item)} → ${AppColors.rarityName(item.grade + 1)}"
                GearAction.EQUIP -> "换装$name  ·  ${item.tier} 阶 → $tier 阶"
                GearAction.SALVAGE -> "分解 $tier 阶$name ×$count"
            }
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    AssetImage(slot.assetPath, name, Modifier.size(58.dp))
                    GearHeading(title)
                }
                Column(Modifier.fillMaxWidth().background(Color(0x34070E1B), RoundedCornerShape(12.dp)).padding(15.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    when (action) {
                        GearAction.GRADE -> {
                            if (next != null) GearGain(save, item, next)
                            Text("锻造石   ${save.forgeStones} → ${save.forgeStones - cost}   (−$cost)",
                                color = AppColors.amberBright, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                        GearAction.EQUIP -> {
                            GearGain(save, item, item.copy(tier = tier))
                            Text("穿戴 $tier 阶$name ×1，${item.tier} 阶$name 退回备件库",
                                color = AppColors.warmWhite, fontSize = 14.sp)
                            Text("继承${gearGradeName(item)}品级、强化 +${item.level} 与已镶宝石", color = AppColors.mutedText, fontSize = 13.sp)
                        }
                        GearAction.SALVAGE -> {
                            Text("$tier 阶${name}备件   $quantity → $remaining", color = AppColors.warmWhite, fontSize = 14.sp)
                            Text("锻造石   ${save.forgeStones} → ${save.forgeStones + gain}   (+$gain)",
                                color = AppColors.amberBright, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                val note = when {
                    action == GearAction.GRADE -> "消耗 $cost 枚锻造石，保留 ${item.tier} 阶、强化 +${item.level} 与已镶宝石。"
                    action == GearAction.EQUIP -> "换装免费，换下的装备可分解成锻造石。"
                    tier > item.tier && remaining == 0 -> "将分解最后一件 $tier 阶$name，它比当前装备等阶更高。分解无法撤销。"
                    else -> "仅消耗备件，已穿戴的$name 不受影响。分解无法撤销。"
                }
                Text(note, color = if (action == GearAction.SALVAGE) AppColors.warning else AppColors.mutedText, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = {
                            if (pending == action && valid) {
                                pending = null
                                when (action) {
                                    GearAction.GRADE -> vm.upgradeGearGrade(slot)
                                    GearAction.EQUIP -> vm.equipSpareGear(slot, tier)
                                    GearAction.SALVAGE -> vm.salvageGear(slot, tier, count)
                                }
                            }
                        },
                        enabled = valid, modifier = Modifier.weight(1f), size = ButtonDefaults.Small,
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                    ) {
                        Text(when (action) {
                            GearAction.GRADE -> "确认升品"
                            GearAction.EQUIP -> "确认换装"
                            GearAction.SALVAGE -> "确认分解 $count 件"
                        })
                    }
                    Button(onClick = { pending = null }, modifier = Modifier.weight(1f), size = ButtonDefaults.Small) { Text("取消") }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AssetImage(slot.assetPath, name, Modifier.size(46.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        GearHeading("$name   ${item.tier} 阶  ·  强化 +${item.level}")
                        Text("品级 ${item.grade}/${GearForging.MAX_RARITY}  ·  ${gearGradeName(item)}" +
                            if (next != null) "  →  ${gearGradeName(next)}" else "  ·  已满级",
                            fontSize = 13.sp, color = AppColors.mutedText)
                    }
                    Button(
                        onClick = { pending = GearAction.GRADE }, enabled = next != null && gradeBlock == null,
                        size = ButtonDefaults.Small,
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.keplerAmber, contentColor = AppColors.amberInk),
                    ) { Text(if (next == null) "品级已满" else "提升品级", fontSize = 13.sp) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (grade in 1..GearForging.MAX_RARITY) {
                        val current = item.grade == grade
                        val color = AppColors.rarityColor(grade)
                        val shape = RoundedCornerShape(7.dp)
                        Box(Modifier.weight(1f).height(25.dp)
                            .background(if (current) color else color.copy(alpha = .14f), shape)
                            .border(1.dp, color.copy(alpha = if (current) 1f else .60f), shape),
                            contentAlignment = Alignment.Center) {
                            Text(AppColors.rarityName(grade), fontSize = 11.5.sp, fontWeight = FontWeight.Bold,
                                color = if (current) AppColors.rarityInk(grade) else AppColors.warmWhite)
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().background(Color(0x31070E1B), RoundedCornerShape(11.dp)).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (next != null) {
                        GearGain(save, item, next)
                        Text("升品消耗 $cost 枚锻造石    ·    ${gradeBlock ?: "持有 ${save.forgeStones} 枚"}",
                            fontSize = 12.5.sp, color = if (gradeBlock == null) AppColors.mutedText else AppColors.warning)
                    } else {
                        Text("已达至尊品级，装备攻击 +${item.atkBonus}。可通过强化或换装提升攻击。", fontSize = 13.sp, color = AppColors.amberBright)
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(AppColors.cardBorder))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    GearHeading("${name}备件")
                    Text("换装继承品级和强化，分解获得锻造石", fontSize = 12.sp, color = AppColors.hintText)
                    FrostedPillChip("去环球救援", false, { vm.openSortie(SortieMode.RESCUE) })
                }
                if (tiers.isEmpty()) {
                    Text("暂无${name}备件。通过环球救援获得更高阶装备后，可在这里免费换装。",
                        fontSize = 13.sp, color = AppColors.mutedText, lineHeight = 21.sp)
                } else {
                    GearTierPicker(tiers, stock, tier) { selectedTier = it }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            if (canEquip) {
                                GearGain(save, item, item.copy(tier = tier))
                                Text("比当前装备高 ${tier - item.tier} 阶，建议优先换装", color = AppColors.success, fontSize = 12.sp)
                            } else {
                                Text(GearForging.equipBlockReason(save, slot, tier).orEmpty(), fontSize = 13.sp, color = AppColors.mutedText)
                            }
                        }
                        Button(onClick = { pending = GearAction.EQUIP }, enabled = canEquip, size = ButtonDefaults.Small) {
                            Text("换装 $tier 阶", fontSize = 12.5.sp)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("分解数量", color = AppColors.mutedText, fontSize = 12.sp)
                        DarkCircleAction("−", { if (count > 1) requestedCount = count - 1 }, contentColor = if (count > 1) AppColors.warmWhite else AppColors.hintText)
                        Text(count.toString(), color = AppColors.warmWhite, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        DarkCircleAction("+", { if (count < quantity) requestedCount = count + 1 }, contentColor = if (count < quantity) AppColors.warmWhite else AppColors.hintText)
                        if (quantity > 1) {
                            FrostedPillChip("留一件", count == quantity - 1, { requestedCount = quantity - 1 })
                            FrostedPillChip("全部", count == quantity, { requestedCount = quantity })
                        }
                        Spacer(Modifier.weight(1f))
                        Button(onClick = { pending = GearAction.SALVAGE }, enabled = canSalvage, size = ButtonDefaults.Small) {
                            Text("分解预览", fontSize = 12.5.sp)
                        }
                    }
                    val salvageHint = when {
                        !canSalvage -> "锻造石已达持有上限"
                        tier > item.tier && remaining == 0 -> "将分解最后一件更高阶备件"
                        else -> "剩余 $remaining 件"
                    }
                    Text("分解可得 $gain 枚锻造石    ·    $salvageHint", fontSize = 12.5.sp, color = AppColors.amberBright)
                }
            }
        }
    }
}

/** Fixed pages keep every tier reachable with discrete controller clicks. */
@Composable
private fun GearTierPicker(tiers: List<Int>, stock: Map<Int, Int>, selected: Int, choose: (Int) -> Unit) {
    val pageSize = 4
    val start = tiers.indexOf(selected).coerceAtLeast(0) / pageSize * pageSize
    val multi = tiers.size > pageSize
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (multi) DarkCircleAction("‹", { choose(tiers[if (start == 0) tiers.lastIndex / pageSize * pageSize else start - pageSize]) })
        for (tier in tiers.drop(start).take(pageSize)) {
            FrostedPillChip("$tier 阶 ×${stock.getValue(tier)}", selected == tier, { choose(tier) }, modifier = Modifier.weight(1f))
        }
        if (multi) DarkCircleAction("›", { choose(tiers.getOrElse(start + pageSize) { tiers.first() }) })
    }
}

@Composable
private fun GearGain(save: PlayerSaveState, item: EquipSlotState, next: EquipSlotState) {
    val panelGain = remember(save.equipSlots, next) {
        val upgraded = save.copy(equipSlots = save.equipSlots + (item.slot to next))
        StarportCatalog.gearAttack(upgraded) - StarportCatalog.gearAttack(save)
    }
    val wall = next.hpBonus - item.hpBonus
    Text("装备攻击 ${item.atkBonus} → ${next.atkBonus}   ·   角色基础攻击 +$panelGain" +
        if (wall > 0) "   ·   防线耐久 +$wall" else "",
        fontSize = 12.5.sp, color = AppColors.shieldCyan, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun GearHeading(text: String) {
    Text(text, color = AppColors.warmWhite, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
}
