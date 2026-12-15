package com.starport.defense.mr.ui.console

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.ConsoleTab
import com.starport.defense.mr.domain.model.CosmeticCategory
import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.domain.model.EquipSlotState
import com.starport.defense.mr.domain.model.GemItem
import com.starport.defense.mr.state.StarportViewModel
import com.starport.defense.mr.ui.components.AssetImage
import com.starport.defense.mr.ui.components.spatialClickable
import com.starport.defense.mr.ui.theme.AppColors

@Composable
internal fun GemLoadoutBoard(
    state: StarportViewModel.UiState,
    vm: StarportViewModel,
    modifier: Modifier,
    selected: EquipSlot?,
    onSlot: (EquipSlot) -> Unit,
) {
    val save = state.save
    val preset = save.gemPresets.getOrNull(save.activePreset).orEmpty()
    val skin = StarportCatalog.commanderSkin(save.commanderSkinId)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(0.39f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            val frame = RoundedCornerShape(16.dp)
            Column(
                Modifier.weight(1f).fillMaxWidth().clip(frame).background(AppColors.holoCardBg)
                    .border(1.dp, skin.accentColor.copy(alpha = .55f), frame),
            ) {
                Row(
                    Modifier.fillMaxWidth().height(46.dp).background(AppColors.pillDark)
                        .spatialClickable { vm.openModal(StarportViewModel.ModalKind.PLAYER_STATS) }
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("战力", color = AppColors.amberBright, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(String.format("%,d", state.power), modifier = Modifier.weight(1f),
                        color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, maxLines = 1)
                    Text("›", color = AppColors.amberBright, fontSize = 20.sp)
                }
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                    PortraitHalo(skin.accentColor)
                    // The portrait sheets are square, with a centered full-length figure.
                    // Anchor the zoom at the hairline so the head stays inside the panel.
                    AssetImage(
                        skin.assetPath, skin.name,
                        Modifier.fillMaxSize().graphicsLayer {
                            transformOrigin = TransformOrigin(.5f, 0f)
                            scaleX = 1.65f
                            scaleY = 1.65f
                        },
                        contentScale = ContentScale.Crop,
                    )
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF3091020))))
                            .padding(start = 13.dp, top = 35.dp, end = 10.dp, bottom = 13.dp),
                    ) {
                        Text("指挥官  Lv.${save.commanderLevel}", color = AppColors.shieldCyan,
                            fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(skin.name, color = AppColors.warmWhite, fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            LoadoutAction("更换外观", primary = false) {
                vm.selectTab(ConsoleTab.VANGUARD)
                vm.selectVanguardSub(CosmeticCategory.COMMANDER)
            }
        }
        Column(Modifier.weight(0.61f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            for (row in 0..2) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    for (column in 0..1) {
                        val slot = EquipSlot.entries[row * 2 + column]
                        LoadoutPart(slot, save.equipSlots[slot], preset[slot].orEmpty(), selected == slot,
                            Modifier.weight(1f).fillMaxHeight()) { onSlot(slot) }
                    }
                }
            }
            LoadoutAction("装备锻造", primary = true) { vm.selectArmorySub(1) }
        }
    }
}

@Composable
private fun PortraitHalo(accent: Color) {
    Canvas(Modifier.fillMaxSize()) {
        val origin = Offset(size.width * .5f, size.height * .32f)
        val radius = size.width * .43f
        drawRect(Brush.radialGradient(listOf(accent.copy(alpha = .54f), Color.Transparent), origin, radius * 1.7f))
        for (ring in 0..2) {
            drawCircle(accent.copy(alpha = if (ring == 1) .58f else .25f), radius * (.85f + .13f * ring),
                center = origin, style = Stroke(1.dp.toPx()))
        }
        repeat(11) { i ->
            val y = (i + 1) * size.height / 12
            val len = if (i % 5 == 0) 11.dp.toPx() else 5.dp.toPx()
            val tint = AppColors.shieldCyan.copy(alpha = .5f)
            drawLine(tint, Offset(0f, y), Offset(len, y), 1.dp.toPx())
            drawLine(tint, Offset(size.width - len, y), Offset(size.width, y), 1.dp.toPx())
        }
    }
}

@Composable
private fun LoadoutPart(
    slot: EquipSlot,
    equip: EquipSlotState?,
    gems: List<GemItem>,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(13.dp)
    val tint = AppColors.rarityColor(equip?.grade ?: 0)
    val edge = if (selected) AppColors.shieldCyan else tint.copy(alpha = .45f)
    Column(
        modifier.clip(shape).background(AppColors.cardDark)
            .background(Brush.linearGradient(listOf(tint.copy(alpha = .20f), Color.Transparent)))
            .border(if (selected) 2.dp else 1.dp, edge, shape)
            .spatialClickable(onClick = onClick).padding(8.dp),
    ) {
        Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AssetImage(slot.assetPath, slot.displayName,
                Modifier.weight(1.1f).fillMaxHeight()
                    .background(Brush.radialGradient(listOf(tint.copy(alpha = .28f), Color.Transparent))))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(slot.displayName, color = if (selected) AppColors.shieldCyan else AppColors.warmWhite,
                    fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
                if (equip == null) {
                    Text("未装备", color = AppColors.hintText, fontSize = 11.sp)
                } else {
                    Text("${equip.tier} 阶", color = tint, fontSize = 12.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1)
                    Text("+${equip.level}", color = AppColors.warmWhite, fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
        SocketLights(gems)
    }
}

@Composable
private fun SocketLights(gems: List<GemItem>) {
    Canvas(Modifier.fillMaxWidth().height(21.dp).semantics {
        contentDescription = "已镶嵌 ${gems.size} 颗，共 5 个宝石槽"
    }) {
        val pitch = size.width / 5f
        val r = minOf(pitch * .34f, size.height * .36f)
        for (i in 0 until 5) {
            val gem = gems.getOrNull(i)
            val tint = AppColors.rarityColor(gem?.rarity ?: 0)
            val x = pitch * (i + .5f)
            val y = size.height * .54f
            val diamond = Path().apply {
                moveTo(x, y - r)
                lineTo(x + r, y)
                lineTo(x, y + r)
                lineTo(x - r, y)
                close()
            }
            if (gem != null) {
                drawCircle(tint.copy(alpha = .14f), r * 1.36f, Offset(x, y))
                drawPath(diamond, tint)
                drawLine(Color.White.copy(alpha = .85f), Offset(x - r * .55f, y), Offset(x, y - r * .55f), 1.2.dp.toPx())
            } else {
                drawPath(diamond, AppColors.darkInk)
            }
            drawPath(diamond, if (gem == null) tint else Color.White.copy(alpha = .7f),
                style = Stroke(1.dp.toPx()))
        }
    }
}

@Composable
private fun LoadoutAction(label: String, primary: Boolean, onClick: () -> Unit) {
    val frame = RoundedCornerShape(13.dp)
    val fill = if (primary) AppColors.keplerAmber else AppColors.holoCardBg
    Box(
        Modifier.fillMaxWidth().height(44.dp).clip(frame).background(fill)
            .border(1.dp, if (primary) AppColors.amberBright else AppColors.cardBorder, frame)
            .spatialClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text("$label  ›", color = if (primary) AppColors.amberInk else AppColors.warmWhite,
            fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}
