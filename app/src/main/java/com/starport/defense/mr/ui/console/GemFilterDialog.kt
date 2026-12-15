package com.starport.defense.mr.ui.console

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.starport.defense.mr.domain.catalog.GemFilter
import com.starport.defense.mr.domain.catalog.GemInventory
import com.starport.defense.mr.domain.catalog.GemQuery
import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.state.StarportViewModel
import com.starport.defense.mr.ui.components.AssetImage
import com.starport.defense.mr.ui.components.spatialClickable
import com.starport.defense.mr.ui.theme.AppColors

@Composable
internal fun GemFilterDialog(state: StarportViewModel.UiState, vm: StarportViewModel) {
    var draft by remember(state.gemQuery) { mutableStateOf(state.gemQuery) }
    val all = remember(state.save) { GemInventory.collect(state.save) }
    // Each facet describes the choices available after applying the other two.
    // Collect returns one row per physical stone, even when all presets share it.
    val bySlot = remember(all, draft.grades, draft.status) {
        draft.copy(slot = null).results(all).groupingBy { it.gem.slot }.eachCount()
    }
    val byGrade = remember(all, draft.slot, draft.status) {
        draft.scope(all).groupingBy { it.gem.rarity }.eachCount()
    }
    val byStatus = remember(all, draft.slot, draft.grades) {
        val scope = draft.copy(status = GemFilter.ALL).results(all)
        GemFilter.entries.associateWith { status -> scope.count(status::matches) }
    }
    val total = byStatus.getValue(draft.status)
    val frame = RoundedCornerShape(26.dp)
    Column(
        Modifier.size(760.dp, 540.dp).clip(frame)
            .background(Brush.verticalGradient(listOf(Color(0xFF162940), Color(0xFF0B1526))))
            .border(1.dp, Color(0x997098C1), frame).padding(horizontal = 24.dp, vertical = 21.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("筛选宝石", fontSize = 22.sp, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.weight(1f))
            Text("符合条件  ", fontSize = 13.sp, color = AppColors.mutedText)
            Text("$total / ${all.size} 颗", fontSize = 16.sp, color = AppColors.amberBright, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(AppColors.cardBorder))
        FilterSection("装备部位", "选择一个部位") {
            Row(Modifier.fillMaxWidth().height(90.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChoice("全部部位", bySlot.values.sum(), draft.slot == null, Modifier.weight(1f), icon = "") {
                    draft = draft.copy(slot = null)
                }
                EquipSlot.entries.forEach { slot ->
                    FilterChoice(slot.displayName, bySlot[slot] ?: 0, draft.slot == slot, Modifier.weight(1f),
                        icon = slot.assetPath) { draft = draft.copy(slot = slot) }
                }
            }
        }
        FilterSection("宝石品质", "可多选 · 再次点击取消") {
            Row(Modifier.fillMaxWidth().height(90.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChoice("全部品质", byGrade.values.sum(), draft.grades.isEmpty(), Modifier.weight(1f), icon = "") {
                    draft = draft.copy(grades = emptySet())
                }
                for (grade in 1..7) {
                    FilterChoice(AppColors.rarityName(grade), byGrade[grade] ?: 0, grade in draft.grades, Modifier.weight(1f),
                        icon = "art/gems/r$grade.png", ink = AppColors.rarityColor(grade)) {
                        draft = draft.toggle(grade)
                    }
                }
            }
        }
        FilterSection("宝石状态", "可洗练仅包含未锁定、未镶嵌的黄色及以上宝石") {
            Row(Modifier.fillMaxWidth().height(59.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GemFilter.entries.forEach { status ->
                    FilterChoice(status.label, byStatus.getValue(status), draft.status == status, Modifier.weight(1f)) {
                        draft = draft.copy(status = status)
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(AppColors.cardBorder))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilterAction("重置", Modifier.width(112.dp)) { draft = GemQuery() }
            Spacer(Modifier.weight(1f))
            FilterAction("取消", Modifier.width(124.dp)) { vm.closeModal() }
            FilterAction("应用筛选  ·  $total 颗", Modifier.width(202.dp), primary = true) {
                vm.filterGemBag(draft)
            }
        }
    }
}

@Composable
private fun FilterSection(title: String, hint: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(3.dp).height(14.dp).background(AppColors.keplerAmber, RoundedCornerShape(2.dp)))
            Spacer(Modifier.width(8.dp))
            Text(title, color = AppColors.warmWhite, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(hint, color = AppColors.mutedText, fontSize = 12.sp, maxLines = 1)
        }
        content()
    }
}

@Composable
private fun FilterChoice(
    label: String,
    count: Int,
    active: Boolean,
    modifier: Modifier,
    icon: String? = null,
    ink: Color = AppColors.warmWhite,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier.fillMaxHeight().clip(shape)
            .background(if (active) Color(0xFF493523) else Color(0xFF1B3048))
            .border(if (active) 2.dp else 1.dp, if (active) AppColors.keplerAmber else AppColors.cardBorder, shape)
            .semantics { selected = active }.spatialClickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        if (icon != null) {
            if (icon.isEmpty()) {
                Canvas(Modifier.size(32.dp)) {
                    val cell = size.width * .34f
                    val gap = size.width * .43f
                    val inset = (size.width - cell - gap) * .5f
                    repeat(4) { i ->
                        drawRoundRect(if (active) AppColors.amberBright else AppColors.mutedText,
                            Offset(inset + (i % 2) * gap, inset + (i / 2) * gap),
                            Size(cell, cell), CornerRadius(2.dp.toPx()))
                    }
                }
            } else {
                AssetImage(icon, null, Modifier.size(32.dp))
            }
        }
        Text(label, color = if (active) AppColors.amberBright else ink, fontSize = 13.sp,
            fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        Text("$count 颗", color = if (active) AppColors.warmWhite else AppColors.mutedText,
            fontSize = 11.5.sp, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun FilterAction(label: String, modifier: Modifier, primary: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier.height(46.dp).clip(shape)
            .background(if (primary) AppColors.keplerAmber else Color(0xFF233953))
            .border(1.dp, if (primary) AppColors.amberBright else AppColors.cardBorder, shape)
            .spatialClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Bold,
            color = if (primary) AppColors.amberInk else AppColors.warmWhite, maxLines = 1)
    }
}
