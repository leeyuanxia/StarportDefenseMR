package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.domain.model.EquipSlot
import com.starport.defense.mr.domain.model.GemItem
import com.starport.defense.mr.domain.model.PlayerSaveState

internal data class GemPosition(val preset: Int, val slot: EquipSlot, val column: Int)

internal data class OwnedGem(
    val key: String,
    val gem: GemItem,
    val positions: List<GemPosition>,
    val equippedAt: GemPosition?,
    val inBag: Boolean,
    val duplicateInActive: Boolean = false,
) {
    val rare = GemSynthesis.requiresConfirmation(gem)
    val canEquip = equippedAt == null && gem.uid.isNotBlank() && !duplicateInActive
    val washable = inBag && positions.isEmpty() && gem.uid.isNotBlank() && !gem.locked && StarportCatalog.canRefineRarity(gem.rarity)
    val canEquipFromBag = canEquip && inBag
}

enum class GemFilter(val label: String) {
    ALL("全部状态"), ACTIVE("当前镶嵌"), RESERVED("仅其他方案"), LOOSE("当前可换"), LOCKED("已锁定"), RARE("稀有词条"), WASHABLE("可洗练");

    internal fun matches(item: OwnedGem): Boolean = when (this) {
        ALL -> true
        ACTIVE -> item.equippedAt != null
        RESERVED -> item.canEquip && item.positions.isNotEmpty()
        LOOSE -> item.canEquip
        LOCKED -> item.gem.locked
        RARE -> item.rare
        WASHABLE -> item.washable
    }
}

/** A quality count includes every physical copy once, never the number of preset references. */
data class GemQuery(
    val slot: EquipSlot? = null,
    val grades: Set<Int> = emptySet(),
    val status: GemFilter = GemFilter.ALL,
) {
    internal fun scope(items: List<OwnedGem>) = items.filter {
        (slot == null || it.gem.slot == slot) && status.matches(it)
    }

    internal fun results(items: List<OwnedGem>) = scope(items).filter {
        grades.isEmpty() || it.gem.rarity in grades
    }

    fun toggle(grade: Int): GemQuery {
        val picked = if (grade in grades) grades - grade else grades + grade
        return copy(grades = if (grade !in 1..7 || picked.size == 7) emptySet() else picked)
    }
}

/** One item per physical gem. A preset is a reference, never another copy of the gem. */
internal object GemInventory {
    fun isEquipped(save: PlayerSaveState, uid: String): Boolean =
        save.gemPresets.any { preset -> preset.values.any { row -> row.any { it.uid == uid } } }

    fun hasEquippedTwin(save: PlayerSaveState, gem: GemItem): Boolean {
        val key = gem.stackKey()
        return save.gemPresets.any { preset ->
            preset[gem.slot].orEmpty().any {
                it.uid.isNotBlank() && it.uid != gem.uid && it.stackKey() == key
            }
        }
    }

    data class AffixOwnership(
        val identical: Int,
        val otherVariants: Int,
        val presets: List<Int>,
    )

    /** Refining commits before the animation. Count only OTHER stones, including
     * locked ones, regardless of the active preset, filter or the previous roll. */
    fun affixOwnership(save: PlayerSaveState, shown: GemItem): AffixOwnership {
        val key = shown.stackKey()
        var same = 0
        var variants = 0
        val presets = sortedSetOf<Int>()
        for (item in collect(save)) {
            val gem = item.gem
            if (gem.uid == shown.uid || gem.slot != shown.slot || gem.affixKey != shown.affixKey) continue
            if (gem.stackKey() == key) {
                same++
                item.positions.mapTo(presets) { it.preset + 1 }
            } else variants++
        }
        return AffixOwnership(same, variants, presets.toList())
    }

    fun needsRefineConfirmation(save: PlayerSaveState, gem: GemItem): Boolean =
        GemSynthesis.requiresConfirmation(gem) && !hasEquippedTwin(save, gem)

    fun collect(save: PlayerSaveState): List<OwnedGem> {
        val items = linkedMapOf<String, GemItem>()
        val positions = mutableMapOf<String, MutableList<GemPosition>>()
        val bagKeys = mutableSetOf<String>()
        val locked = GemSynthesis.lockedIds(save)

        // Prefer the active preset's copy when legacy saves disagree about the gem's properties.
        for (index in save.gemPresets.indices.sortedBy { it != save.activePreset }) {
            for ((slot, row) in save.gemPresets[index]) {
                row.forEachIndexed { column, gem ->
                    val key = if (gem.uid.isBlank()) "preset:$index:${slot.id}:$column" else "id:${gem.uid}"
                    items.putIfAbsent(key, gem)
                    positions.getOrPut(key) { mutableListOf() }.add(GemPosition(index, slot, column))
                }
            }
        }
        save.gemBag.forEachIndexed { index, gem ->
            // A missing UID is not proof that two otherwise identical gems are the same.
            val key = if (gem.uid.isBlank()) "bag:$index" else "id:${gem.uid}"
            bagKeys.add(key)
            items.putIfAbsent(key, gem)
        }

        val activeEffects = save.gemPresets.getOrNull(save.activePreset)?.values.orEmpty()
            .flatten().mapTo(hashSetOf()) { it.stackKey() }
        return items.map { (key, gem) ->
            val locations = positions[key].orEmpty()
            OwnedGem(
                key,
                if (gem.uid.isNotBlank() && gem.uid in locked && !gem.locked) gem.copy(locked = true) else gem,
                locations,
                locations.firstOrNull { it.preset == save.activePreset },
                key in bagKeys,
                gem.uid.isNotBlank() && locations.none { it.preset == save.activePreset } && gem.stackKey() in activeEffects,
            )
        }.sortedWith(
            compareByDescending<OwnedGem> { it.gem.rarity }
                .thenByDescending { it.rare }
                .thenBy { it.gem.slot.rowIndex }
        )
    }

    fun bySlot(items: List<OwnedGem>, slot: EquipSlot?): List<OwnedGem> =
        if (slot == null) items else items.filter { it.gem.slot == slot }

    data class Change(
        val save: PlayerSaveState,
        val gem: GemItem,
        val replaced: GemItem? = null,
        val shared: Boolean = false,
    )

    /** A socket takes a reference. The gem stays in every other preset using it. */
    fun equip(save: PlayerSaveState, uid: String, targetColumn: Int): Change? {
        if (uid.isBlank()) return null
        val preset = save.gemPresets.getOrNull(save.activePreset) ?: return null
        val inventory = collect(save)
        val requested = inventory.firstOrNull { it.gem.uid == uid && it.canEquip } ?: return null
        // Equipping a stack adds a reference to its existing stone, even when the
        // player inspected an unused duplicate to see its details.
        val item = inventory.firstOrNull { it.positions.isNotEmpty() && it.canEquip &&
            it.gem.stackKey() == requested.gem.stackKey() } ?: requested
        val gem = item.gem
        val row = preset[gem.slot].orEmpty().toMutableList()
        val same = row.indexOfFirst { it.affixKey == gem.affixKey }
        val column = when {
            same >= 0 -> same
            row.size < 5 -> row.size
            else -> targetColumn.coerceIn(0, 4)
        }
        val replaced = row.getOrNull(column)
        val equipped = gem.copy(colIndex = column)
        if (replaced == null) row.add(equipped) else row[column] = equipped
        return Change(commit(save, gem.slot, row, replaced), equipped, replaced, item.positions.isNotEmpty())
    }

    /** Only the last preset to release a gem returns it to the loose inventory. */
    fun unequip(save: PlayerSaveState, slot: EquipSlot, column: Int): Change? {
        val row = save.gemPresets.getOrNull(save.activePreset)?.get(slot)?.toMutableList() ?: return null
        if (column !in row.indices) return null
        val removed = row.removeAt(column)
        val next = commit(save, slot, row, removed)
        return Change(next, removed, shared = removed.uid.isNotBlank() && next.gemBag.none { it.uid == removed.uid })
    }

    /** Detach just this physical stone from all presets in one transaction. A legacy bag
     * mirror cannot create another copy or clear a lock. Never switch the current preset. */
    fun unequipAll(save: PlayerSaveState, shown: GemItem): Change? {
        val uid = shown.uid
        if (uid.isBlank()) return null
        val owned = collect(save).singleOrNull { it.gem.uid == uid } ?: return null
        if (owned.positions.isEmpty() || owned.gem.copy(colIndex = shown.colIndex) != shown) return null
        if (owned.positions.any { it.slot != shown.slot }) return null
        val presets = save.gemPresets.map { preset ->
            val row = preset[shown.slot].orEmpty()
            if (row.none { it.uid == uid }) preset else {
                val kept = row.filterNot { it.uid == uid }.mapIndexed { i, gem -> gem.copy(colIndex = i) }
                preset + (shown.slot to kept)
            }
        }
        val released = owned.gem.copy(colIndex = -1)
        val bag = save.gemBag.filterNot { it.uid == uid } + released
        return Change(save.copy(gemPresets = presets, gemBag = bag, mergeableBagGems = bag.size), released)
    }

    private fun commit(save: PlayerSaveState, slot: EquipSlot, row: List<GemItem>, removed: GemItem?): PlayerSaveState {
        val presets = save.gemPresets.toMutableList()
        presets[save.activePreset] = presets[save.activePreset] +
            (slot to row.mapIndexed { i, gem -> gem.copy(colIndex = i) })
        val bag = if (removed == null) save.gemBag else {
            val mirrors = save.gemBag.filter { removed.uid.isNotBlank() && it.uid == removed.uid }
            val others = if (mirrors.isEmpty()) save.gemBag else save.gemBag.filterNot { it.uid == removed.uid }
            others + removed.copy(colIndex = -1, locked = removed.locked || mirrors.any { it.locked })
        }
        return reconcile(save.copy(gemPresets = presets, gemBag = bag))
    }

    /** Older saves may mirror a socket in the bag. Keep any lock before dropping a mirror.
     * Missing IDs never imply identity, even when the effect and grade match exactly. */
    fun reconcile(save: PlayerSaveState): PlayerSaveState {
        val locked = GemSynthesis.lockedIds(save)
        fun safe(g: GemItem) =
            if (g.uid.isNotBlank() && !g.locked && g.uid in locked) g.copy(locked = true) else g
        val used = mutableSetOf<String>()
        val canonical = mutableMapOf<String, GemItem>()
        for (index in save.gemPresets.indices.sortedBy { it != save.activePreset }) {
            for (row in save.gemPresets[index].values) for (gem in row) {
                if (gem.uid.isNotBlank()) canonical.putIfAbsent(gem.uid, safe(gem))
            }
        }
        val overflow = mutableListOf<GemItem>()
        val normalized = save.gemPresets.map { preset ->
            val seen = mutableSetOf<String>()
            preset.mapValues { (slot, row) ->
                val unique = row.mapNotNull { gem ->
                    val source = canonical[gem.uid] ?: gem
                    source.takeIf { it.slot == slot && (it.uid.isBlank() || seen.add(it.uid)) }
                }
                val (kept, extra) = StarportCatalog.deduplicateSlotGems(unique)
                kept.mapTo(used) { it.uid }
                overflow.addAll(extra)
                kept
            }
        }
        // A loadout owns a socket, not an extra copy. Retain a locked equipped
        // stone first, then the active loadout's, then the first by preset order.
        // Only the UID changes in a socket. Each displaced stone keeps its own lock.
        val shared = mutableMapOf<GemStackKey, GemItem>()
        for (index in normalized.indices.sortedBy { it != save.activePreset }) {
            for (row in normalized[index].values) for (gem in row) {
                if (gem.uid.isBlank()) continue
                val key = gem.stackKey()
                val first = shared[key]
                if (first == null || gem.locked && !first.locked) shared[key] = gem
            }
        }
        val displaced = linkedMapOf<String, GemItem>()
        val presets = normalized.map { preset ->
            preset.mapValues { (_, row) ->
                row.map { gem ->
                    val keep = if (gem.uid.isBlank()) null else shared[gem.stackKey()]
                    if (keep == null || keep.uid == gem.uid) gem else {
                        displaced.putIfAbsent(gem.uid, gem.copy(colIndex = -1))
                        keep.copy(colIndex = gem.colIndex)
                    }
                }
            }
        }
        // Filter legacy bag mirrors before returning displaced IDs exactly once.
        // Leave ambiguous repeated bag entries protected by the synthesis duplicate-ID guard.
        val bag = save.gemBag.filterTo(mutableListOf()) { it.uid.isBlank() || it.uid !in used }
        bag.addAll(displaced.values)
        bag.mapTo(used) { it.uid }
        overflow.filterTo(bag) { it.uid.isBlank() || used.add(it.uid) }
        return save.copy(gemPresets = presets, gemBag = bag.map(::safe), mergeableBagGems = bag.size)
    }

    /** Both armory screens count the same physical items, before applying any status filter.
     * A spare also referenced by an inactive preset can be equipped and is counted only once. */
    class Breakdown(inventory: List<OwnedGem>, slot: EquipSlot?) {
        val items = bySlot(inventory, slot)
        val equipped = items.count(GemFilter.ACTIVE::matches)
        val reservedOnly = items.count(GemFilter.RESERVED::matches)
        val exchangeable = items.filter(GemFilter.LOOSE::matches)
        val duplicateSpares = items.count { it.duplicateInActive }
        val unnumbered = items.size - equipped - exchangeable.size - duplicateSpares
        val label = "${slot?.displayName ?: "全部"}共 ${items.size} · 已装 $equipped · 可换 ${exchangeable.size}（含其他方案 $reservedOnly）" +
            (if (duplicateSpares > 0) " · 同款备用 $duplicateSpares" else "") +
            (if (unnumbered > 0) " · 无编号 $unnumbered" else "")
    }

    /** Unlocking the last item in a filtered view can remove the entire current page. */
    class Page(items: List<OwnedGem>, requested: Int, size: Int, followKey: String? = null) {
        val last = items.lastIndex.coerceAtLeast(0) / size
        // A reroll can change rarity-of-effect sorting. Follow the same gem unless filtered out.
        private val anchor = if (followKey == null) -1 else items.indexOfFirst { it.key == followKey }
        val index = if (anchor >= 0) anchor / size else requested.coerceIn(0, last)
        val visible = items.subList(index * size, minOf((index + 1) * size, items.size))
    }
}
