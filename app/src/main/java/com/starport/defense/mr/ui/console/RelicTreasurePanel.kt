package com.starport.defense.mr.ui.console

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Text
import com.starport.defense.mr.domain.catalog.CollectionBoxes
import com.starport.defense.mr.domain.catalog.CollectionExchange
import com.starport.defense.mr.domain.catalog.DailyForge
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.TreasureDraw
import com.starport.defense.mr.domain.catalog.WeeklyActivity
import com.starport.defense.mr.domain.model.CosmeticCategory
import com.starport.defense.mr.domain.model.PlayerSaveState
import com.starport.defense.mr.state.StarportViewModel
import com.starport.defense.mr.ui.components.AssetImage
import com.starport.defense.mr.ui.components.FrostedSegmentBar
import com.starport.defense.mr.ui.components.TacticalCard
import com.starport.defense.mr.ui.components.spatialClickable
import com.starport.defense.mr.ui.theme.AppColors
import kotlinx.coroutines.delay
import java.util.Locale

private val ruby = Color(0xFFFF8797)
private val gold = AppColors.amberBright
private val ice = AppColors.shieldCyan
private val tile = RoundedCornerShape(12.dp)
private val ticketGuide = listOf(30, 60, 100).joinToString("   ·   ") { "$it 活跃领 ${DailyForge.ticketsAt(it)} 张" }
private val seriesNames = listOf("全部", "一代", "二代", "三代", "四代", "五代", "六代", "七代", "纪念", "炫彩")
private val exchangeCategories = listOf(CosmeticCategory.COMMANDER, CosmeticCategory.CORE, CosmeticCategory.WALL)
private val wallSeriesNames = listOf("全部", "红色城墙", "炫彩城墙")
private val CollectionBoxes.Box.series: Int
    get() = when {
        category == CosmeticCategory.WALL -> if (items.first().isPrismatic) 2 else 1
        items.first().isPrismatic -> 9
        generation == 0 -> 8
        else -> generation
    }
private val CollectionBoxes.Box.mode: String
    get() = if (items.size == 1) "单件自选" else "随机获得 1 件"

private data class DrawRequest(val count: Int, val tickets: Boolean) {
    val price = TreasureDraw.cost(count, tickets)
    val costLabel = if (tickets) "$price 张券" else "$price 星钻"
    val action = if (count == 1) "单抽" else "五连抽"
    fun affordable(save: PlayerSaveState) = (if (tickets) save.treasureTickets else save.diamonds) >= price
}

@Composable
internal fun RelicTreasurePanel(
    state: StarportViewModel.UiState,
    vm: StarportViewModel,
    modifier: Modifier = Modifier,
) = key(state.profile, state.treasureFocusId) {
    val save = state.save
    val focus = remember(state.treasureFocusId) { state.treasureFocusId?.let(CollectionBoxes::containing) }
    var tab by rememberSaveable { mutableIntStateOf(if (focus != null) 2 else 0) }
    var skip by rememberSaveable { mutableStateOf(false) }
    var result by rememberSaveable { mutableStateOf(intArrayOf()) }
    var lastExchange by rememberSaveable { mutableStateOf("") }
    var draw by remember { mutableStateOf<DrawRequest?>(null) }
    var exchange by remember { mutableStateOf<CollectionBoxes.Box?>(null) }
    var running by remember { mutableStateOf(false) }
    var cursor by remember { mutableIntStateOf(0) }
    var revealed by remember { mutableIntStateOf(0) }
    var category by rememberSaveable { mutableIntStateOf(focus?.let { exchangeCategories.indexOf(it.category) } ?: 0) }
    var series by rememberSaveable { mutableIntStateOf(focus?.series ?: 0) }
    val scroll = key(category, series) { rememberLazyListState() }

    // The VM grants exactly once on confirmation. Recomposition and skipping only affect playback.
    LaunchedEffect(running, result) {
        if (!running) return@LaunchedEffect
        val n = TreasureDraw.prizes.size
        result.forEachIndexed { index, target ->
            val distance = (target - cursor + n) % n
            val steps = distance + if (index == 0 || distance == 0) n else 0
            repeat(steps) { step ->
                delay(if (steps - step <= 3) 80L else 36L)
                cursor = (cursor + 1) % n
            }
            revealed = index + 1
            delay(190L)
        }
        running = false
    }

    Row(modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        TreasureWheel(save, if (running) cursor else result.lastOrNull(), Modifier.fillMaxWidth(0.44f).fillMaxHeight())
        TacticalCard(Modifier.weight(1f).fillMaxHeight(), padding = 14.dp) {
            val request = draw
            val box = exchange
            // Replace the entire action area so gaze cannot reach the previous controls.
            when {
                request != null -> {
                    val balance = if (request.tickets) save.treasureTickets else save.diamonds
                    ConfirmPurchase(
                        "确认${request.action}", request.costLabel,
                        "当前余额 $balance   ·   支付后剩余 ${balance - request.price}",
                        request.affordable(save), onCancel = { draw = null },
                        onConfirm = {
                            if (draw != request || running) return@ConfirmPurchase
                            draw = null
                            val prizes = vm.drawTreasure(request.count, request.tickets)
                            if (prizes.isNotEmpty()) {
                                cursor = result.lastOrNull() ?: 0
                                revealed = 0
                                result = prizes.toIntArray()
                                running = !skip
                            }
                        },
                    )
                }
                box != null -> ConfirmPurchase(
                    box.label, "${box.cost} 赤晶",
                    "${box.mode}。首次获得自动解锁，炫彩未满足前置时先入库。集齐满星所需整件后，重复件按 1:1 转为通用升星晶核。",
                    save.redCrystals >= box.cost && CollectionExchange.available(save, box),
                    onCancel = { exchange = null },
                    onConfirm = {
                        if (exchange != box) return@ConfirmPurchase
                        exchange = null
                        vm.exchangeTreasure(box.id)?.let { lastExchange = it }
                    },
                ) { Contents(save, box) }
                running -> {
                    Text("正在抽取   $revealed / ${result.size}", fontSize = 19.sp, color = gold)
                    Spacer(Modifier.weight(1f))
                    DrawResults(result, revealed)
                    Spacer(Modifier.weight(1f))
                    Action("跳过动画，查看结果", Modifier.fillMaxWidth()) { running = false }
                }
                else -> {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        FrostedSegmentBar(listOf("抽取宝藏", "奖池概率", "赤晶兑换"), tab, { tab = it })
                        Spacer(Modifier.weight(1f))
                        if (tab == 2) {
                            Text("升星晶核  ${save.universalStarCores}", color = gold, fontSize = 14.sp)
                        } else {
                            Text("宝藏券  ${save.treasureTickets}     星钻  ${save.diamonds}", color = ice, fontSize = 14.sp)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    when (tab) {
                        0 -> DrawControls(save, result, skip, { skip = !skip }) { draw = it }
                        1 -> Odds()
                        else -> {
                            val kind = exchangeCategories[category]
                            val walls = kind == CosmeticCategory.WALL
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                FrostedSegmentBar(listOf("时装", "核心", "城墙"), category, {
                                    category = it
                                    series = 0
                                    lastExchange = ""
                                })
                                if (walls && lastExchange.isEmpty()) {
                                    Text("黄色城墙 · 周活跃达到 ${WeeklyActivity.TARGET} 随机领取  ›",
                                        Modifier.weight(1f).padding(start = 10.dp).clip(tile)
                                            .background(AppColors.segTrackBg).spatialClickable { vm.openDaily(3) }
                                            .padding(horizontal = 10.dp, vertical = 9.dp),
                                        color = gold, fontSize = 13.sp, maxLines = 2)
                                } else {
                                    Text(lastExchange.ifEmpty { "整组集齐满星所需件数后不可兑换" },
                                        Modifier.weight(1f).padding(start = 12.dp), color = gold, fontSize = 13.sp, maxLines = 2)
                                }
                            }
                            val groups = remember(kind, focus) {
                                CollectionBoxes.boxes.filter { it.category == kind }
                                    .sortedByDescending { it.id == focus?.id }
                            }
                            Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                val filters = if (walls) wallSeriesNames else seriesNames
                                filters.forEachIndexed { i, name ->
                                    if (i == 0 || groups.any { it.series == i }) {
                                        Box(Modifier.weight(1f).height(40.dp).clip(tile)
                                            .background(if (series == i) gold else AppColors.segTrackBg)
                                            .spatialClickable { series = i; lastExchange = "" }, contentAlignment = Alignment.Center) {
                                            Text(name, color = if (series == i) AppColors.darkInk else AppColors.warmWhite,
                                                fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                            LazyColumn(Modifier.weight(1f), state = scroll, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(groups.filter { series == 0 || it.series == series }, key = { it.id }) { group ->
                                    val available = CollectionExchange.available(save, group)
                                    Row(Modifier.fillMaxWidth().background(AppColors.segTrackBg, tile).padding(9.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("${group.label}    ·    ${group.mode}    ·    ${group.cost} 赤晶", color = gold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                            Spacer(Modifier.height(5.dp))
                                            Contents(save, group)
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        Action(
                                            when {
                                                !available -> "已集齐"
                                                save.redCrystals < group.cost -> "赤晶不足"
                                                else -> "兑换"
                                            },
                                            Modifier.width(112.dp), enabled = available && save.redCrystals >= group.cost,
                                        ) { exchange = group }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Action(
    label: String,
    modifier: Modifier,
    enabled: Boolean = true,
    tint: Color? = gold,
    onClick: () -> Unit,
) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier.height(49.dp),
        colors = if (tint == null || !enabled) ButtonDefaults.buttonColors()
        else ButtonDefaults.buttonColors(containerColor = tint, contentColor = AppColors.darkInk)) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun ColumnScope.ConfirmPurchase(
    title: String,
    price: String,
    message: String,
    enabled: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    preview: @Composable () -> Unit = {},
) {
    Text(title, color = AppColors.warmWhite, fontSize = 21.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.weight(1f))
    preview()
    Spacer(Modifier.height(16.dp))
    Text("本次消耗   $price", color = gold, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(10.dp))
    Text(message, color = AppColors.mutedText, fontSize = 15.sp)
    Spacer(Modifier.weight(1f))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Action("取消", Modifier.weight(1f), tint = null, onClick = onCancel)
        Action("确认消耗 $price", Modifier.weight(1f), enabled, onClick = onConfirm)
    }
}

@Composable
private fun Contents(save: PlayerSaveState, group: CollectionBoxes.Box) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        group.items.forEach { item ->
            val star = StarportCatalog.cosmeticStar(save, item.id)
            val copies = save.cosmeticCopies.getOrDefault(item.id, 0)
            val owned = when (star) {
                0 -> "未解锁"
                5 -> "满星"
                else -> "$star 星"
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                AssetImage(item.assetPath, item.name, Modifier.size(42.dp).clip(tile).background(item.accentColor.copy(alpha = .18f)))
                Column(Modifier.weight(1f).padding(start = 5.dp)) {
                    Text(item.name, color = AppColors.warmWhite, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${CollectionBoxes.percent(group, item)}  $owned", fontSize = 11.sp, color = ice, maxLines = 1)
                    if (copies > 0) {
                        Text(if (star + copies >= 5) "已存 $copies 件 · 已集齐" else "已存 $copies 件",
                            color = AppColors.mutedText, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.DrawControls(
    save: PlayerSaveState,
    result: IntArray,
    skip: Boolean,
    onToggle: () -> Unit,
    choose: (DrawRequest) -> Unit,
) {
    Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.SpaceEvenly) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (result.isEmpty()) "宝藏券获取" else "上次获得   ·   已入账",
                Modifier.weight(1f), color = gold, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Action(if (skip) "跳过动画  ·  开" else "跳过动画  ·  关", Modifier.width(165.dp), tint = null, onClick = onToggle)
        }
        DrawResults(result)
        Text("每日活跃    $ticketGuide    ·    可跨日积存",
            color = AppColors.mutedText, fontSize = 13.sp)
    }
    listOf(true, false).forEach { tickets ->
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(1, 5).forEach { count ->
                val request = DrawRequest(count, tickets)
                Action("${request.action}    ·    ${request.costLabel}", Modifier.weight(1f),
                    request.affordable(save), if (tickets) ice else gold) { choose(request) }
            }
        }
    }
}

@Composable
private fun DrawResults(result: IntArray, revealed: Int = result.size) {
    if (result.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(92.dp).background(AppColors.segTrackBg, tile), contentAlignment = Alignment.Center) {
            Text("宝藏券与星钻独立使用，抽取后在此查看奖励", color = AppColors.mutedText, fontSize = 14.sp)
        }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            result.forEachIndexed { position, index ->
                val slot = Modifier.weight(1f).height(92.dp)
                if (position < revealed) {
                    RewardTile(index, false, slot)
                } else {
                    Box(slot.background(AppColors.segTrackBg, tile), contentAlignment = Alignment.Center) {
                        Text("第 ${position + 1} 抽", fontSize = 14.sp, color = AppColors.hintText)
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Odds() {
    Text("基础概率   ·   每抽独立结算，抽到赤晶后幸运值清零。", color = gold, fontSize = 14.sp)
    Text("连续 ${TreasureDraw.PITY - 1} 抽未中赤晶，下一抽必得。五连抽逐次计算保底。",
        color = AppColors.mutedText, fontSize = 13.sp)
    Spacer(Modifier.height(8.dp))
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TreasureDraw.prizes.indices.chunked(2).forEach { pair ->
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { i ->
                    val prize = TreasureDraw.prizes[i]
                    Row(Modifier.weight(1f).fillMaxHeight().background(AppColors.segTrackBg, tile).padding(horizontal = 9.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        PrizeIcon(i, Modifier.size(30.dp))
                        Text("${prize.label} × ${prize.amount}", Modifier.weight(1f).padding(start = 7.dp),
                            fontSize = 13.sp, color = AppColors.warmWhite)
                        Text(String.format(Locale.ROOT, "%.2f%%", prize.rate / 100.0), color = if (i == 0) ruby else ice,
                            fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

private val ring = listOf(0 to 0, 1 to 0, 2 to 0, 3 to 0, 3 to 1, 3 to 2, 3 to 3, 2 to 3, 1 to 3, 0 to 3, 0 to 2, 0 to 1)

@Composable
private fun TreasureWheel(save: PlayerSaveState, active: Int?, modifier: Modifier) {
    TacticalCard(modifier, padding = 9.dp, borderColor = gold.copy(alpha = 0.42f)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val gap = 6.dp
            val width = (maxWidth - gap * 3) / 4
            val height = (maxHeight - gap * 3) / 4
            ring.forEachIndexed { i, (x, y) ->
                RewardTile(i, i == active, Modifier.offset((width + gap) * x, (height + gap) * y).size(width, height))
            }
            Column(Modifier.align(Alignment.Center).size(width * 2 + gap, height * 2 + gap)
                .background(Brush.radialGradient(listOf(Color(0xFF452438), Color(0xFF151525))), tile)
                .border(1.dp, ruby.copy(alpha = .35f), tile).padding(10.dp),
                verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("先锋宝藏", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = gold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    PrizeIcon(0, Modifier.size(34.dp))
                    Text("赤晶  ${save.redCrystals}", fontSize = 18.sp, color = ruby, fontWeight = FontWeight.Bold)
                }
                val pity = TreasureDraw.PITY
                Text("幸运值   ${save.treasurePity} / $pity", color = AppColors.warmWhite, fontSize = 14.sp)
                Box(Modifier.fillMaxWidth(.85f).height(6.dp).clip(tile).background(AppColors.segTrackBg)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(save.treasurePity.toFloat() / pity)
                        .background(Brush.horizontalGradient(listOf(ruby, gold))))
                }
                val remaining = pity - save.treasurePity
                val guarantee = if (remaining == 1) "下一抽" else "最多再抽 $remaining 次"
                Text("$guarantee 必得 ${TreasureDraw.prizes.first().amount} 赤晶",
                    color = gold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun RewardTile(index: Int, selected: Boolean, modifier: Modifier) {
    val prize = TreasureDraw.prizes[index]
    val color = if (index == 0) ruby else AppColors.warmWhite
    val background = when {
        selected -> AppColors.cardSelected
        index == 0 -> ruby.copy(alpha = .15f)
        else -> AppColors.segTrackBg
    }
    Column(modifier.background(background, tile)
        .border(if (selected) 3.dp else 1.dp, if (selected) gold else color.copy(alpha = .22f), tile)
        .padding(5.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
        PrizeIcon(index, Modifier.size(43.dp))
        Text("${prize.label} × ${prize.amount}", fontSize = 13.sp, maxLines = 1, fontWeight = FontWeight.Bold,
            color = if (selected) gold else color)
    }
}

// Draw the missing currency icons at any display density using a 40-unit view box.
@Composable
private fun PrizeIcon(index: Int, modifier: Modifier) {
    val prize = TreasureDraw.prizes[index]
    if (index != 0 && prize.asset.isNotBlank()) {
        AssetImage(prize.asset, prize.label, modifier)
        return
    }
    Canvas(modifier) {
        scale(size.minDimension / 40f, pivot = Offset.Zero) {
            fun face(color: Color, vararg points: Int) {
                drawPath(Path().apply {
                    moveTo(points[0].toFloat(), points[1].toFloat())
                    for (i in 2 until points.size step 2) lineTo(points[i].toFloat(), points[i + 1].toFloat())
                    close()
                }, color)
            }
            when (index) {
                0 -> {
                    face(Color(0xFFAE173F), 5,14, 13,4, 29,4, 36,15, 19,38)
                    face(ruby, 5,14, 13,4, 29,4, 24,13)
                    face(Color(0xFFFF395F), 5,14, 24,13, 19,38)
                    face(Color(0xFFFF5C6E), 24,13, 29,4, 36,15)
                    face(Color(0xFFFFD6DC), 5,14, 13,4, 17,4, 12,13)
                    face(Color.White, 12,13, 24,13, 14,16)
                }
                1, 8 -> {
                    drawCircle(Color(0xFFAB5B20), 16f, Offset(20f, 22f))
                    drawCircle(gold, 16f, Offset(20f, 19f))
                    drawCircle(AppColors.keplerAmber, 12f, Offset(20f, 19f))
                    face(AppColors.warmWhite, 20,8, 23,16, 30,19, 23,22, 20,30, 17,22, 10,19, 17,16)
                }
                2 -> {
                    face(AppColors.titanium, 6,8, 31,5, 34,32, 8,36)
                    face(Color(0xFF768BF9), 6,6, 31,3, 33,29, 8,33)
                    face(ice, 6,6, 10,6, 12,32, 8,33)
                    face(Color.White, 14,12, 27,10, 27,14, 14,16)
                }
                3, 11 -> {
                    val metal = if (index == 3) gold else AppColors.titanium
                    drawLine(metal, Offset(21f, 18f), Offset(6f, 33f), 6f)
                    drawLine(metal, Offset(10f, 30f), Offset(15f, 35f), 5f)
                    drawCircle(metal, 9f, Offset(26f, 13f), style = Stroke(5f))
                    drawCircle(if (index == 3) AppColors.elemElectric else ice, 4f, Offset(26f, 13f))
                }
                4 -> {
                    face(ice, 4,12, 20,4, 36,12, 20,20)
                    face(Color(0xFF3781D2), 4,12, 20,20, 20,37, 4,29)
                    face(Color(0xFF1A5DA3), 20,20, 36,12, 36,29, 20,37)
                    face(Color.White, 11,8, 15,6, 30,14, 30,22, 26,24, 26,16)
                }
                5, 9 -> {
                    drawRect(Color(0xFF247FF4), Offset(5f, 5f), Size(30f, 30f))
                    drawRect(ice, Offset(8f, 9f), Size(24f, 22f), style = Stroke(1.4f))
                    drawCircle(AppColors.titanium, 7f, Offset(20f, 20f), style = Stroke(1.7f))
                    drawLine(ice, Offset(10f, 20f), Offset(30f, 20f), 1.3f)
                    drawLine(ice, Offset(20f, 10f), Offset(20f, 30f), 1.3f)
                }
                6 -> {
                    face(AppColors.titanium, 3,21, 13,8, 31,6, 37,20, 26,34, 9,32)
                    face(Color(0xFF557197), 3,21, 23,17, 26,34, 9,32)
                    face(Color(0xFF8CA9CE), 23,17, 31,6, 37,20, 26,34)
                    face(gold, 3,21, 23,17, 31,6, 23,21)
                }
                else -> {
                    face(AppColors.titanium, 14,4, 26,4, 26,14, 34,24, 30,35, 10,35, 6,24, 14,14)
                    face(AppColors.elemWind, 11,21, 29,19, 32,25, 28,33, 12,33, 8,25)
                    drawRect(gold, Offset(12f, 3f), Size(16f, 6f))
                    drawCircle(Color.White, 2.5f, Offset(15f, 25f))
                }
            }
        }
    }
}
