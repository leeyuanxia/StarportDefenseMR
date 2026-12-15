package com.starport.defense.mr.ui.console

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.starport.defense.mr.domain.catalog.GemQuery
import com.starport.defense.mr.domain.model.ConsoleTab
import com.starport.defense.mr.domain.catalog.GemFilter
import com.starport.defense.mr.domain.catalog.GemInventory
import com.starport.defense.mr.domain.catalog.GemStack
import com.starport.defense.mr.domain.catalog.GemStacks
import com.starport.defense.mr.domain.catalog.GemSynthesis
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.GemItem
import com.starport.defense.mr.state.StarportViewModel
import com.starport.defense.mr.ui.components.AssetImage
import com.starport.defense.mr.ui.components.SmallTag
import com.starport.defense.mr.ui.components.spatialClickable
import com.starport.defense.mr.ui.theme.AppColors

// The displayed weight must not round a rare value up to the confirmation boundary.
internal fun GemItem.weightLabel(): String {
    val value = GemSynthesis.weight(this)
    return when {
        value == 0.0 -> "权重 0 · 洗练合成禁出"
        value < 0.001 -> "权重 < 0.001"
        value % 1.0 == 0.0 -> "权重 ${value.toLong()}"
        else -> "权重 ${java.math.BigDecimal.valueOf(value).setScale(3, java.math.RoundingMode.DOWN).stripTrailingZeros().toPlainString()}"
    }
}

private const val COLUMNS = 6
private const val ROWS = 4
private const val PAGE_SIZE = ROWS * COLUMNS
private val ink = Color(0xFF0B1526)
private val gold = Color(0xFFFFCD66)
private val aqua = Color(0xFF72EDDF)

@Composable
internal fun GemInventoryPanel(state: StarportViewModel.UiState, vm: StarportViewModel, modifier: Modifier) {
    val save = state.save
    val query = state.gemQuery
    val inventory = remember(save.gemBag, save.gemPresets, save.activePreset) { GemInventory.collect(save) }
    val results = remember(inventory, query) { query.results(inventory) }
    val stacks = remember(results) { GemStacks(results) }
    val count = remember(save.gemBag, save.gemPresets) { GemSynthesis.preview(save).count }
    val filterTags = buildList {
        query.slot?.let { add(it.displayName) }
        if (query.grades.isNotEmpty()) add(if (query.grades.size == 1) AppColors.rarityName(query.grades.first()) else "${query.grades.size} 种品质")
        if (query.status != GemFilter.ALL) add(query.status.label)
    }
    var page by rememberSaveable(query, state.gemFocus) { mutableIntStateOf(0) }
    var anchor by rememberSaveable(query, state.gemFocus) { mutableStateOf(state.gemFocus) }
    val slice = stacks.Page(page, PAGE_SIZE, anchor?.let { "id:$it" })
    val marked = slice.visible.firstOrNull { stack -> stack.members.any { it.gem.uid == anchor } }
    fun turn(n: Int) { anchor = null; page = n.coerceIn(0, slice.last) }
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xE8112035))
        .border(1.dp, Color(0x344AA5BB), RoundedCornerShape(20.dp)).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("我的背包", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = AppColors.warmWhite)
            Text("${results.size} 颗 · ${stacks.groups.size} 组", color = aqua, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            BagAction(if (filterTags.isEmpty()) "筛选  ▾" else "筛选  ·  ${filterTags.size}", accent = filterTags.isNotEmpty()) {
                vm.openModal(StarportViewModel.ModalKind.GEM_FILTER)
            }
            BagAction("一键合成  $count", accent = true, enabled = count > 0) { vm.requestMergeAllGems() }
        }
        if (results.isEmpty()) {
            Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                Text(if (inventory.isEmpty()) "获得宝石后可在这里镶嵌" else "没有符合筛选条件的宝石", color = AppColors.warmWhite, fontSize = 16.sp)
                Spacer(Modifier.height(12.dp))
                if (filterTags.isNotEmpty()) BagAction("查看全部宝石", accent = true) { vm.filterGemBag(GemQuery()) }
                else BagAction("前往补给", accent = true) { vm.selectTab(ConsoleTab.SUPPLY); vm.selectSupplySub(0) }
            }
        } else repeat(ROWS) { r ->
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                repeat(COLUMNS) { c ->
                    val stack = slice.visible.getOrNull(r * COLUMNS + c)
                    val cell = Modifier.weight(1f).fillMaxHeight()
                    if (stack == null) Spacer(cell) else key(stack.key) {
                        BagStone(stack, stack === marked, cell) {
                            val stone = stack.inspectFirst.gem
                            page = slice.index
                            anchor = stone.uid
                            vm.inspectGem(stone)
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(35.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (filterTags.isEmpty()) "全部宝石" else filterTags.joinToString(" · "), color = AppColors.warmWhite,
                fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (filterTags.isNotEmpty()) BagAction("重置") { vm.filterGemBag(GemQuery()) }
            Spacer(Modifier.weight(1f))
            Text("可洗 ${results.count { it.washable }} 颗", color = aqua, fontSize = 12.sp)
            BagAction("上一页", enabled = slice.index > 0) { turn(slice.index - 1) }
            Text("${slice.index + 1} / ${slice.last + 1}", color = AppColors.warmWhite, fontSize = 13.sp)
            BagAction("下一页", enabled = slice.index < slice.last) { turn(slice.index + 1) }
        }
    }
}

@Composable
internal fun BagAction(label: String, modifier: Modifier = Modifier, accent: Boolean = false,
                       enabled: Boolean = true, action: () -> Unit) {
    val shape = RoundedCornerShape(11.dp)
    val bg = when {
        !enabled -> Color(0x152F5981)
        accent -> gold
        else -> Color(0xFF233851)
    }
    Box(modifier.heightIn(min = 34.dp).clip(shape).background(bg)
        .border(1.dp, Color(0x2FFFFFFF), shape).spatialClickable(enabled = enabled, onClick = action)
        .padding(horizontal = 12.dp, vertical = 5.dp), contentAlignment = Alignment.Center) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = when { !enabled -> Color(0xFF8594AB); accent -> ink; else -> AppColors.warmWhite })
    }
}

@Composable
private fun BagStone(stack: GemStack, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val item = stack.inspectFirst
    val g = item.gem
    val color = AppColors.rarityColor(g.rarity)
    val shape = RoundedCornerShape(11.dp)
    val grad = if (g.rarity == 7) listOf(Color(0xFF34366B), Color(0xFF15536A), Color(0xFF4D2D51))
        else listOf(color.copy(alpha = .19f), Color(0xFF132035))
    val presets = stack.worn?.positions.orEmpty().map { it.preset + 1 }.sorted()
    Box(modifier.clip(shape).background(Brush.linearGradient(grad))
        .border(if (selected) 2.dp else 1.dp, if (selected) gold else color.copy(alpha = .5f), shape)
        .spatialClickable(onClick = onClick).padding(4.dp)) {
        Box(Modifier.fillMaxSize().padding(bottom = 19.dp), contentAlignment = Alignment.Center) {
            AssetImage(g.assetPath, g.displayLabel, Modifier.size(42.dp))
            AssetImage(g.slot.assetPath, g.slot.displayName, Modifier.align(Alignment.BottomStart).size(20.dp)
                .background(ink.copy(alpha = .85f), RoundedCornerShape(5.dp)).padding(2.dp))
            if (presets.isNotEmpty()) Text("G${presets.joinToString("·")}", modifier = Modifier.align(Alignment.TopStart)
                .background(ink, RoundedCornerShape(4.dp)).padding(horizontal = 3.dp),
                color = aqua, fontWeight = FontWeight.Bold, fontSize = 10.sp)
            Text("×${stack.count}", modifier = Modifier.align(Alignment.TopEnd)
                .background(ink, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
                fontSize = 11.sp, color = AppColors.warmWhite, fontWeight = FontWeight.ExtraBold)
            val marker = when {
                stack.locks == stack.count -> "锁"
                stack.washable.isNotEmpty() && stack.used > 0 -> "可洗"
                stack.locks > 0 -> "锁${stack.locks}"
                item.rare -> "★"
                else -> ""
            }
            if (marker.isNotEmpty()) Text(marker, modifier = Modifier.align(Alignment.BottomEnd)
                .background(ink.copy(alpha = .88f), RoundedCornerShape(4.dp)).padding(horizontal = 3.dp),
                fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (marker == "可洗") aqua else gold)
        }
        Text((if (item.rare && (stack.locks > 0 || stack.washable.isNotEmpty() && stack.used > 0)) "★" else "") + g.displayLabel, modifier = Modifier.align(Alignment.BottomCenter),
            maxLines = 1, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, overflow = TextOverflow.Ellipsis,
            color = if (item.rare) gold else AppColors.warmWhite)
    }
}

@Composable
internal fun RefineOwnershipHint(state: StarportViewModel.UiState, gem: GemItem, result: Boolean = false) {
    val save = state.save
    val owned = remember(save.gemBag, save.gemPresets, gem) { GemInventory.affixOwnership(save, gem) }
    val exact = owned.identical > 0
    val variants = owned.otherVariants > 0
    val tint = when {
        exact -> AppColors.shieldCyan
        variants -> Color(0xFFD5BAFF)
        else -> AppColors.amberBright
    }
    val badge = when {
        exact -> "已拥有同款"
        variants -> "已拥有同词条"
        else -> if (result) "洗练前未拥有" else "唯一词条"
    }
    val note = when {
        exact -> "另有 ${owned.identical} 颗同款" + if (owned.presets.isEmpty()) " · 在背包中"
            else " · 方案 ${owned.presets.joinToString("、")} 在用"
        variants -> "另有 ${owned.otherVariants} 颗品级或数值不同 · 同款仅此 1 颗"
        else -> "${gem.slot.displayName} · 当前仅此 1 颗"
    }
    val shape = RoundedCornerShape(10.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(tint.copy(alpha = .11f))
        .border(1.dp, tint.copy(alpha = .38f), shape).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        SmallTag(badge, tint, AppColors.darkInk)
        Text(note, modifier = Modifier.weight(1f), color = AppColors.warmWhite, fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 2, lineHeight = 17.sp)
    }
}

// A stack is always inspected against the complete inventory, independent of the list filter.
@Composable
internal fun GemDetailDialog(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val shown = state.inspectingGem
    val save = state.save
    val items = remember(save.gemBag, save.gemPresets, save.activePreset) { GemInventory.collect(save) }
    val group = remember(items, shown) { GemStacks(items).groups.firstOrNull { it.members.any { m -> m.gem == shown } } }
    if (group == null || shown == null) {
        BagAction("返回背包") { vm.closeModal() }
        return
    }
    val index = group.members.indexOfFirst { it.gem == shown }
    val item = group.members[index]
    val worn = group.worn
    val current = worn?.equippedAt
    val active = save.gemPresets.getOrNull(save.activePreset)?.get(shown.slot).orEmpty()
    val matching = active.indexOfFirst { it.affixKey == shown.affixKey }
    val full = active.size >= 5
    var selected by remember(shown, active) {
        mutableIntStateOf(when { matching >= 0 -> matching; !full -> active.size; else -> -1 })
    }
    val cost = StarportCatalog.refineStoneCost(shown.rarity)
    val wash = group.refineTarget(item)
    val grade = AppColors.rarityName(shown.rarity)
    val tint = if (shown.rarity == 7) Color(0xFFDCBEFF) else AppColors.rarityColor(shown.rarity)
    val usage = worn?.positions?.map { it.preset + 1 }?.sorted()?.joinToString("、")
    val actionTarget = if (worn != null && current == null) worn else item
    val canPick = full && matching < 0
    fun use(action: () -> Unit) = vm.useGemDetail(shown, action)
    fun release(all: Boolean) {
        val gem = worn?.gem ?: return
        use {
            if (all) vm.unequipGemFromAll(gem)
            else if (current != null) {
                vm.selectGem(current.slot, current.column)
                vm.unequipSelectedGem()
            }
            vm.reopenGem(gem.uid)
        }
    }
    val frame = RoundedCornerShape(25.dp)
    Column(Modifier.size(952.dp, 544.dp).clip(frame).background(Color(0xFF0C192B))
        .border(1.dp, Color(0x664D7797), frame).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("${shown.slot.displayName} · ${grade}宝石", color = tint, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
            if (item.rare) SmallTag("★ 稀有词条", gold, ink)
            Spacer(Modifier.weight(1f))
            Text("洗练水  ${save.potions} 瓶", color = aqua, fontSize = 14.sp)
            BagAction("返回背包  ×") { vm.closeModal() }
        }
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val shape = RoundedCornerShape(16.dp)
            Column(Modifier.weight(1f).fillMaxHeight().clip(shape).background(Color(0xFF14273E))
                .border(1.dp, tint.copy(alpha = .28f), shape).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(Modifier.fillMaxWidth().height(101.dp).background(Brush.linearGradient(
                    if (shown.rarity == 7) listOf(Color(0xFF1E5565), Color(0xFF453D82), Color(0xFF673D72))
                    else listOf(tint.copy(alpha=.28f), Color(0xFF18263E))), shape).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AssetImage(shown.assetPath, shown.displayLabel, Modifier.size(75.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(shown.displayLabel, color = AppColors.warmWhite, fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("共 ${group.count} 颗　占用 ${group.used} 颗　可洗 ${group.washable.size} 颗", maxLines = 1,
                            color = AppColors.warmWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        Text(if (usage == null) "同款均在背包" else "已镶嵌到方案 $usage",
                            color = aqua, fontSize = 12.sp)
                    }
                    BagAction(if (shown.locked) "解锁" else "锁定", enabled = shown.uid.isNotBlank()) {
                        use {
                            vm.toggleOwnedGemLock(shown.uid)
                            vm.reopenGem(shown.uid)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().height(37.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (group.count > 1) BagAction("上一颗") { vm.inspectGem(group.adjacent(index, -1).gem) }
                    val position = when {
                        item.positions.isNotEmpty() -> "方案在用"
                        worn != null -> "背包备用"
                        else -> "背包"
                    }
                    Text("${index+1} / ${group.count}  ·  $position${if (shown.locked) "  ·  已锁" else ""}",
                        modifier = Modifier.weight(1f), color = AppColors.warmWhite, fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    if (group.count > 1) BagAction("下一颗") { vm.inspectGem(group.adjacent(index, 1).gem) }
                }
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("宝石效果   /   ${shown.weightLabel()}", color = tint, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(shown.fullName, color = AppColors.warmWhite, fontSize = 15.sp, lineHeight = 21.sp)
                    if (cost > 0) RefineOwnershipHint(state, shown)
                }
                if (worn != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BagAction("本方案卸下", Modifier.weight(1f), enabled = current != null) { release(false) }
                        BagAction("全方案卸下", Modifier.weight(1f)) { release(true) }
                    }
                }
                val hint = when {
                    cost <= 0 -> "传说及以上品质可以洗练。"
                    wash != null && worn != null -> "仅洗背包备用宝石，保留方案 $usage 的同款。"
                    item.positions.isNotEmpty() && group.count == 1 -> "这颗宝石正在使用，洗练前请先从所有方案卸下。"
                    wash == null && group.locks > 0 -> "洗练前请选中背包中的宝石并解锁。"
                    wash == null -> "这颗宝石当前不能洗练。"
                    item.rare -> "这是稀有词条，洗练前需要确认。"
                    else -> "洗练后立即替换这颗宝石的词条。"
                }
                Text(hint, fontSize = 12.5.sp, color = if (wash == null) AppColors.hintText else aqua, maxLines = 2)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    val label = when {
                        cost <= 0 -> "不可洗练"
                        wash != null && save.potions < cost -> "洗练水不足"
                        worn != null && wash != null -> "洗练备用 · $cost 瓶"
                        else -> "洗练 · $cost 瓶"
                    }
                    BagAction(label, Modifier.weight(1f).height(45.dp), accent = true,
                        enabled = wash != null && save.potions >= cost) {
                        if (wash != null) use { vm.requestRefineGem(wash.gem, fromInventory = true) }
                    }
                    val equipLabel = when {
                        current != null -> "本方案已镶嵌"
                        selected < 0 -> "请在右侧选择替换位"
                        matching >= 0 || full -> "替换第 ${selected + 1} 孔"
                        worn != null -> "共用镶嵌"
                        else -> "镶嵌"
                    }
                    BagAction(equipLabel, Modifier.weight(1f).height(45.dp), accent = true,
                        enabled = current == null && selected >= 0 && actionTarget.canEquip) {
                        use {
                            vm.selectGem(shown.slot, selected)
                            vm.equipBagGem(actionTarget.gem.uid)
                        }
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("方案 ${save.activePreset+1}  ·  ${shown.slot.displayName}   ${active.size}/5", color = AppColors.warmWhite,
                        fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.weight(1f))
                    Text(when {
                        canPick -> "点选要替换的孔位"
                        current != null -> "已装备同款"
                        matching >= 0 -> "同词条替换"
                        else -> "优先使用空孔"
                    }, color = gold, fontSize = 12.sp)
                }
                repeat(5) { pos ->
                    val other = active.getOrNull(pos)
                    val chosen = pos == selected
                    val edge = if (chosen) gold else Color(0x405D7999)
                    Row(Modifier.fillMaxWidth().weight(1f).clip(shape)
                        .background(if (chosen) Color(0xFF3F3428) else Color(0xFF172B43))
                        .border(if (chosen) 1.5.dp else 1.dp, edge, shape)
                        .then(if (canPick) Modifier.spatialClickable { selected = pos } else Modifier)
                        .padding(horizontal = 11.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("0${pos+1}", color = if (chosen) gold else AppColors.hintText, fontSize = 12.sp)
                        if (other == null) {
                            Text("◇   空孔位", color = AppColors.hintText, fontSize = 15.sp)
                        } else {
                            AssetImage(other.assetPath, other.displayLabel, Modifier.size(44.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(other.displayLabel, color = if (chosen) gold else AppColors.warmWhite, fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(other.fullName, color = AppColors.mutedText, fontSize = 12.sp, lineHeight = 16.sp,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}
