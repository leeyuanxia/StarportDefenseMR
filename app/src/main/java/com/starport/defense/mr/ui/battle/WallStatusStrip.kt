package com.starport.defense.mr.ui.battle

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.BattleHudSnapshot
import com.starport.defense.mr.domain.model.WallImpactHud
import com.starport.defense.mr.ui.components.AssetImage
import kotlin.math.ceil
import kotlin.math.roundToInt

private const val MAX_TIMERS = 4
private val healthWidth = 640.dp
private val portraitWidth = 50.dp
private val gap = 14.dp
private fun statusWidth(count: Int) = healthWidth + (portraitWidth + gap) * count
internal val WALL_STATUS_WIDTH = statusWidth(MAX_TIMERS)
internal val WALL_STATUS_HEIGHT = 88.dp

// Only publish changes that can be seen on this small, non-interactive panel.
internal data class WallStatus(
    val hp: Int, val capacity: Int, val shield: Int, val blocks: Int,
    val invincible: Int, val impact: WallImpactHud?, val ally: Int?, val repair: Int = 0,
    val timers: List<WallTimer> = emptyList(),
)

internal data class WallTimer(val id: String, val seconds: Int, val sweep: Int)

internal fun BattleHudSnapshot.wallStatus(): WallStatus {
    fun points(amount: Float) = if (amount > 0f) amount.roundToInt().coerceAtLeast(1) else 0
    return WallStatus(
        points(hp), points(maxHp).coerceAtLeast(1), points(shieldHp + guaranteedShieldHp),
        wallBlocksLeft, ceil(wallInvincibleSec).toInt(), wallImpact, if (isCoop) points(allyHp) else null, engineerRepairSec,
        // Quantize to visible changes before HomeStage.distinctUntilChanged. The timer follows
        // simulation time, including pauses and instant cooldown refunds.
        if (wallCooldowns.isEmpty()) emptyList() else buildList {
            for (timer in wallCooldowns) {
                if (timer.totalSec <= 0f) continue
                val remaining = timer.remainingSec.coerceAtLeast(0f)
                val fraction = (remaining / timer.totalSec).coerceAtMost(1f)
                add(WallTimer(timer.wallId, ceil(remaining).toInt(), ceil(fraction * 180f).toInt() * 2))
                if (size == MAX_TIMERS) break
            }
        },
    )
}

private val lifeGreen = Color(0xFF67FA83)
private val shieldBlue = Color(0xFF67D8FF)
private val blockGold = Color(0xFFFFCC60)
private val lossRed = Color(0xFFFF8E86)
private val white = Color(0xFFF5FAFF)

@Composable
internal fun WallStatusStrip(w: WallStatus) {
    val ratio = (w.hp.toFloat() / w.capacity).coerceIn(0f, 1f)
    val hit = w.impact
    val frame = RoundedCornerShape(14.dp)
    val tint = when {
        hit == null -> Color(0xFF697B92)
        hit.hpLoss > 0f -> lossRed
        hit.shieldLoss > 0f -> shieldBlue
        else -> blockGold
    }
    Row(
        Modifier.fillMaxSize().wrapContentWidth().width(statusWidth(w.timers.size)).clip(frame)
            .background(Brush.verticalGradient(listOf(Color(0xFB233449), Color(0xFA0A1322))))
            .border(2.dp, tint, frame)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        for (timer in w.timers) WallPortrait(timer)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                Modifier.fillMaxWidth().height(24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Caption(if (w.repair > 0) "维修 ${w.repair}s" else if (w.ally == null) "防线" else "我方", white)
                if (w.ally != null) Caption("友军 ${w.ally}", shieldBlue)
                Spacer(Modifier.weight(1f))
                if (hit != null) {
                    if (hit.hpLoss > 0f) Caption("生命 −${hit.hpLoss.roundToInt().coerceAtLeast(1)}", lossRed)
                    if (hit.shieldLoss > 0f) Caption("护盾 −${hit.shieldLoss.roundToInt().coerceAtLeast(1)}", shieldBlue)
                    if (hit.immunitiesUsed > 0) Caption("格挡 ×${hit.immunitiesUsed}", blockGold)
                    if (hit.protection.isNotEmpty() && w.invincible == 0) Caption(hit.protection, blockGold)
                }
                if (w.invincible > 0) Caption("无敌 ${w.invincible}s", blockGold)
            }
            val fill = when {
                ratio <= 0.25f -> listOf(Color(0xFFFF8075), Color(0xFFC62837))
                ratio <= 0.50f -> listOf(Color(0xFFFFD359), Color(0xFFD47312))
                else -> listOf(Color(0xFF58EE72), Color(0xFF109139))
            }
            val rim = RoundedCornerShape(6.dp)
            Box(
                Modifier.fillMaxWidth().height(30.dp).clip(rim)
                    .background(Color(0xFF080F19)).border(1.dp, Color(0xFF91A6B7), rim).padding(2.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val end = size.width * ratio
                    drawRect(Brush.verticalGradient(fill), size = Size(end, size.height))
                    drawRect(Color(0x60FFFFFF), size = Size(end, 2.dp.toPx()))
                    for (n in 1..9) {
                        val x = size.width * n / 10f
                        drawLine(Color(0x45202F40), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                    }
                }
                Text(
                    "${w.hp} / ${w.capacity}", color = Color.White, modifier = Modifier.align(Alignment.Center),
                    fontSize = 19.sp, lineHeight = 22.sp, fontWeight = FontWeight.Black,
                    style = TextStyle(shadow = Shadow(Color.Black, Offset(1f, 2f), 3f)),
                    softWrap = false, maxLines = 1,
                )
            }
            // Same scale as health: a 15% shield occupies exactly 15% of the rail.
            Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF040D17))) {
                Box(Modifier.fillMaxWidth((w.shield.toFloat() / w.capacity).coerceIn(0f, 1f)).fillMaxHeight()
                    .background(Brush.horizontalGradient(listOf(Color(0xFF318EFC), shieldBlue))))
            }
        }
        Box(Modifier.width(1.dp).height(64.dp).background(Color(0x5FFFFFFF)))
        Column(Modifier.width(142.dp)) {
            WallStat(WallSymbol.HEART, "生命", "${w.hp}", lifeGreen)
            WallStat(WallSymbol.SHIELD, "护盾", "${w.shield}", shieldBlue)
            WallStat(WallSymbol.BLOCK, "免疫", "${w.blocks}次", blockGold)
        }
    }
}

@Composable
private fun WallPortrait(timer: WallTimer) {
    val wall = remember(timer.id) { StarportCatalog.wallSkin(timer.id) }
    // Same-theme walls currently share artwork. Keep the name visible even during cooldown.
    val name = remember(wall.name) { wall.name.removePrefix("炫彩·").removeSuffix("城墙").take(4) }
    val cooling = timer.seconds > 0
    val tint = if (cooling) Color(0xFFAFBDCE) else wall.accentColor
    val gray = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) }
    Column(Modifier.width(portraitWidth), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF0A1422))
                .then(if (cooling) Modifier else Modifier.border(2.dp, tint, CircleShape)),
            contentAlignment = Alignment.Center,
        ) {
            AssetImage(
                wall.assetPath, wall.name, Modifier.requiredSize(74.dp),
                colorFilter = if (cooling) gray else null,
            )
            if (cooling) {
                Canvas(Modifier.fillMaxSize()) {
                    // Reveal the portrait clockwise from twelve o'clock.
                    drawArc(Color(0xAB252D39), -90f, -timer.sweep.toFloat(), useCenter = true)
                    val stroke = 2.dp.toPx()
                    drawCircle(Color(0xFF58687A), radius = (size.minDimension - stroke) / 2, style = Stroke(stroke))
                    drawArc(
                        tint, -90f, 360f - timer.sweep, useCenter = false,
                        topLeft = Offset(stroke / 2, stroke / 2),
                        size = Size(size.width - stroke, size.height - stroke), style = Stroke(stroke),
                    )
                }
                Text(
                    "${timer.seconds}", color = Color.White, fontWeight = FontWeight.Black,
                    fontSize = 17.sp, lineHeight = 21.sp, maxLines = 1, softWrap = false,
                    style = TextStyle(shadow = Shadow(Color.Black, Offset(0f, 1f), 3f)),
                )
            }
        }
        Text(name, color = tint, fontSize = 12.sp, lineHeight = 17.sp, maxLines = 1,
            softWrap = false, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Caption(label: String, tint: Color) {
    Text(label, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold,
        maxLines = 1, softWrap = false, color = tint)
}

private enum class WallSymbol { HEART, SHIELD, BLOCK }

@Composable
private fun WallStat(symbol: WallSymbol, label: String, value: String, color: Color) {
    Row(Modifier.fillMaxWidth().height(25.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(19.dp)) {
            val s = size.minDimension
            val path = Path().apply {
                when (symbol) {
                    WallSymbol.HEART -> {
                        moveTo(s * .5f, s * .94f)
                        cubicTo(-.55f * s, .22f * s, .24f * s, -.19f * s, .5f * s, .23f * s)
                        cubicTo(.76f * s, -.19f * s, 1.55f * s, .22f * s, .5f * s, .94f * s)
                    }
                    WallSymbol.SHIELD -> {
                        moveTo(.5f * s, .02f * s)
                        lineTo(.93f * s, .17f * s)
                        quadraticTo(.94f * s, .74f * s, .5f * s, .98f * s)
                        quadraticTo(.06f * s, .74f * s, .07f * s, .17f * s)
                    }
                    WallSymbol.BLOCK -> {
                        for (offset in listOf(.04f, .49f)) {
                            moveTo(.06f * s, (offset + .23f) * s)
                            lineTo(.5f * s, offset * s)
                            lineTo(.94f * s, (offset + .23f) * s)
                            lineTo(.94f * s, (offset + .48f) * s)
                            lineTo(.5f * s, (offset + .26f) * s)
                            lineTo(.06f * s, (offset + .48f) * s)
                            close()
                        }
                    }
                }
                close()
            }
            drawPath(path, color)
        }
        Spacer(Modifier.width(7.dp))
        Caption(label, color)
        Spacer(Modifier.weight(1f))
        Text(value, fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.ExtraBold,
            color = white, maxLines = 1, softWrap = false)
    }
}
