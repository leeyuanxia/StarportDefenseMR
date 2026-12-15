package com.starport.defense.mr.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Badge
import com.pico.spatial.ui.design.BadgeDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.graphics.SpatialHoverStyle
import com.starport.defense.mr.data.ArtRepository
import com.starport.defense.mr.domain.catalog.GemSynthesis
import com.starport.defense.mr.domain.model.GemItem
import com.starport.defense.mr.ui.theme.AppColors

/**
 * SpatialUI-ergonomic clickable modifier combining native PICO OS 6 gaze/ray hover highlight
 * with Compose `.clickable(...)` so every custom button/card clearly highlights on approach!
 */
fun Modifier.spatialClickable(
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier = this
    .spatialHoverEffect(SpatialHoverStyle.Highlight, enabled)
    .semantics { role = Role.Button }
    .clickable(enabled = enabled, role = Role.Button, onClick = onClick)

@Composable
fun AssetImage(
    assetPath: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    colorFilter: ColorFilter? = null,
    alpha: Float = 1f,
) {
    val context = LocalContext.current
    val bmp = remember(assetPath) { ArtRepository.loadImageBitmap(context, assetPath) }
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = contentScale,
            colorFilter = colorFilter,
            alpha = alpha,
        )
    } else {
        Box(
            modifier = modifier.background(Color(0x33FFFFFF), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("✦", color = AppColors.keplerAmber)
        }
    }
}

@Composable
fun ColoredTag(
    text: String,
    background: Color,
    foreground: Color = AppColors.darkInk,
    modifier: Modifier = Modifier,
) {
    Badge(
        modifier = modifier,
        badgeSize = BadgeDefaults.Regular,
        radius = 8.dp,
        badgeColor = BadgeDefaults.badgeColors(
            backgroundColor = background,
            contentColor = foreground,
        ),
    ) {
        Text(
            text = text,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            style = PicoTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun SmallTag(
    text: String,
    background: Color,
    foreground: Color = AppColors.darkInk,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(background)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = foreground,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ResourcePill(
    text: String,
    borderColor: Color = Color(0x2EFFFFFF),
    dotColor: Color? = null,
) {
    Row(
        modifier = Modifier
            .height(31.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(AppColors.pillDark)
            .border(1.dp, borderColor, RoundedCornerShape(999.dp))
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (dotColor != null) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
        }
        Text(text, color = AppColors.warmWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

/** Compact sleek telemetry chip for the CommandConsole Tier-2 resource ribbon (optionally clickable to jump tabs!). */
@Composable
fun TelemetryChip(
    text: String,
    borderColor: Color = Color(0x26FFFFFF),
    containerColor: Color = Color(0xB80E1422),
    textColor: Color = AppColors.warmWhite,
    dotColor: Color? = null,
    onClick: (() -> Unit)? = null,
) {
    val baseMod = Modifier
        .height(25.dp)
        .clip(RoundedCornerShape(999.dp))
        .background(containerColor)
        .border(1.dp, borderColor, RoundedCornerShape(999.dp))
    val finalMod = if (onClick != null) baseMod.spatialClickable(onClick = onClick) else baseMod
    Row(
        modifier = finalMod.padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (dotColor != null) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
        }
        Text(text, color = textColor, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

@Composable
fun PowerCrest(power: Int, level: Int = 1, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(999.dp))
            .spatialClickable(onClick = onClick)
            .background(Brush.horizontalGradient(listOf(AppColors.keplerAmber, AppColors.rarityColor(7))))
            .border(1.dp, Color(0x66FFF5C0), RoundedCornerShape(999.dp))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0x2E1A1205))
                .padding(horizontal = 6.dp, vertical = 1.dp),
        ) {
            Text("LV.$level", color = AppColors.amberInk, fontSize = 10.5.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false)
        }
        Text("⚔ 战力 ${String.format("%,d", power)}  ›", color = AppColors.amberInk, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
    }
}

/**
 * Compact frosted segmented pill bar calibrated 1:1 to `ui-gallery` (`01/04/08/11`).
 * Never stretches awkwardly across empty width or wraps sibling buttons!
 */
@Composable
fun FrostedSegmentBar(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(AppColors.segTrackBg)
            .border(1.dp, Color(0x38FFFFFF), RoundedCornerShape(13.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { idx, label ->
            val sel = idx == selectedIndex
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (sel) AppColors.segActiveBg else Color.Transparent)
                    .spatialClickable { onSelect(idx) }
                    .padding(horizontal = 15.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (sel) AppColors.darkInk else AppColors.warmWhite.copy(alpha = 0.90f),
                    fontSize = 12.5.sp,
                    fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** Compact frosted filter / preset pill matching `04-armory-gems-6x5.png` & `08-arsenal-skills-15.png`. */
@Composable
fun FrostedPillChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    accent: Color = AppColors.segActiveBg,
    modifier: Modifier = Modifier,
) {
    val isLight = selected && accent == AppColors.segActiveBg
    Box(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) accent else Color(0x34FFFFFF))
            .border(1.dp, if (selected) Color(0x88FFFFFF) else Color(0x28FFFFFF), RoundedCornerShape(999.dp))
            .spatialClickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (isLight) AppColors.darkInk else AppColors.warmWhite,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** Pitch-dark rounded icon pill for compact header / toolbar actions matching `01-sortie-campaign.png`. */
@Composable
fun DarkCircleAction(
    glyph: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    containerColor: Color = AppColors.pillDark,
    borderColor: Color = Color(0x40FFFFFF),
    contentColor: Color = AppColors.warmWhite,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(containerColor)
            .border(1.1.dp, borderColor, CircleShape)
            .spatialClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, color = contentColor, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

@Composable
fun TacticalCard(
    modifier: Modifier = Modifier,
    padding: Dp = 14.dp,
    borderColor: Color = AppColors.cardBorder,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.verticalGradient(listOf(AppColors.cardDarkAlt, AppColors.cardDark)))
            .border(1.dp, borderColor, RoundedCornerShape(20.dp))
            .padding(padding),
        content = content,
    )
}

@Composable
fun PedestalShowcase(
    glowColor: Color,
    height: Dp,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.radialGradient(
                    colors = listOf(glowColor.copy(alpha = 0.28f), Color(0xE0080C16)),
                )
            )
            .border(1.dp, glowColor.copy(alpha = 0.45f), RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp)
                .fillMaxWidth(0.62f)
                .height(8.dp)
                .clip(CircleShape)
                .background(glowColor.copy(alpha = 0.26f))
                .border(1.dp, glowColor.copy(alpha = 0.7f), CircleShape)
        )
        content()
    }
}

@Composable
fun GemCell(
    gem: GemItem,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rc = AppColors.rarityColor(gem.rarity)
    Box(
        modifier = modifier
            .height(54.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(Brush.verticalGradient(listOf(rc.copy(alpha = 0.30f), Color(0xE00A0E18))))
            .border(if (selected) 2.5.dp else 1.6.dp, if (selected) AppColors.warmWhite else rc, RoundedCornerShape(13.dp))
            .spatialClickable(onClick = onClick)
            .padding(top = 3.dp, bottom = 2.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        AssetImage(gem.assetPath, gem.displayLabel, Modifier.size(31.dp))
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0xCC070A12))
                .padding(horizontal = 3.dp),
        ) {
            Text(gem.displayLabel, color = AppColors.warmWhite, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
        if (GemSynthesis.requiresConfirmation(gem)) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(2.dp)
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(AppColors.rarityColor(7)),
                contentAlignment = Alignment.Center,
            ) {
                Text("★", color = AppColors.amberInk, fontSize = 8.5.sp, fontWeight = FontWeight.Black)
            }
        }
        if (gem.locked) {
            Text(
                "🔒",
                fontSize = 8.5.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(2.dp),
            )
        }
    }
}

/** Sleek recessed empty gem socket for Lv.1 · 0-power starter & unpopulated preset slots. */
@Composable
fun EmptyGemCell(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(54.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(if (selected) Color(0x40F2A93B) else Color(0x8A0A0E17))
            .border(
                width = if (selected) 2.dp else 1.2.dp,
                color = if (selected) AppColors.keplerAmber else Color(0x3094A3B8),
                shape = RoundedCornerShape(13.dp),
            )
            .spatialClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text("◇", color = if (selected) AppColors.amberBright else Color(0x6694A3B8), fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text("空槽", color = if (selected) AppColors.warmWhite else Color(0x7094A3B8), fontSize = 8.5.sp, maxLines = 1, softWrap = false)
        }
    }
}
