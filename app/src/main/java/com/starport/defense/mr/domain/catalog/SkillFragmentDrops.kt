package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.domain.model.ChapterStarChestSpec
import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.domain.model.PlayerSaveState
import com.starport.defense.mr.domain.model.SkillSpec
import kotlin.random.Random

/** Award fragments alongside newly earned manuals. Never use the player's manual balance. */
internal object SkillFragmentDrops {
    // Each pair of five-stage chapters belongs to one reward tier. Delaying a claim cannot raise it.
    private fun chapterTier(chapter: Int) = 1 + (chapter - 1) / 2

    fun chapterCount(save: PlayerSaveState, chapter: Int, chest: ChapterStarChestSpec): Int =
        count(save, chest.manuals, chapterTier(chapter))

    fun rollChapter(
        save: PlayerSaveState, chapter: Int, chest: ChapterStarChestSpec, rng: Random = Random.Default,
    ): Map<String, Int> = roll(save, chest.manuals, rng = rng, dropTier = chapterTier(chapter))

    private fun budget(save: PlayerSaveState, manuals: Int, tier: Int, need: Int): Int {
        if (manuals <= 0 || need <= 0) return 0
        val rate = 4 + 3 * tier.coerceIn(1, StarportCatalog.sideModeTier(save))
        return minOf(need.toLong(), manuals.toLong() * rate).toInt()
    }

    fun count(save: PlayerSaveState, manuals: Int, dropTier: Int = StarportCatalog.sideModeTier(save)): Int {
        val need = StarportCatalog.skills.sumOf { DailyForge.skillNeed(save, it.id) }
        return budget(save, manuals, dropTier, need)
    }

    private const val TRIAL_CAP = 250
    fun trialCount(save: PlayerSaveState, manuals: Int, dropTier: Int): Int {
        val need = StarportCatalog.skills.sumOf { minOf(TRIAL_CAP, DailyForge.skillNeed(save, it.id)) }
        return budget(save, manuals, dropTier, need)
    }

    private data class Target(val skill: SkillSpec, val need: Int)

    fun roll(
        save: PlayerSaveState,
        manuals: Int,
        trialElement: ElementType? = null,
        rng: Random = Random.Default,
        dropTier: Int = StarportCatalog.sideModeTier(save),
    ): Map<String, Int> {
        val pool = StarportCatalog.skills.mapNotNullTo(mutableListOf()) { skill ->
            val need = DailyForge.skillNeed(save, skill.id).let { if (trialElement != null) minOf(TRIAL_CAP, it) else it }
            if (need > 0) Target(skill, need) else null
        }
        var left = budget(save, manuals, dropTier, pool.sumOf { it.need })
        if (left == 0) return emptyMap()
        pool.shuffle(rng)
        // A stable sort retains the random order inside each group.
        if (trialElement != null) pool.sortByDescending { it.skill.element == trialElement }
        val types = minOf(pool.size, 2 + manuals / 2)
        return buildMap {
            // Keep the normal number of recipients. Redistribute any excess within the group
            // first, then draw more targets only if the whole group has enough to reach Lv.31.
            for (group in pool.chunked(types)) {
                if (left == 0) break
                val active = group.toMutableList()
                while (left > 0 && active.isNotEmpty()) {
                    val share = left / active.size
                    val extra = left % active.size
                    active.forEachIndexed { index, target ->
                        val id = target.skill.id
                        val previous = get(id) ?: 0
                        val amount = minOf(target.need - previous, share + if (index < extra) 1 else 0)
                        if (amount > 0) put(id, previous + amount)
                        left -= amount
                    }
                    active.removeAll { get(it.skill.id) == it.need }
                }
            }
        }
    }

    fun add(stock: Map<String, Int>, drops: Map<String, Int>): Map<String, Int> {
        if (drops.isEmpty()) return stock
        return stock.toMutableMap().apply {
            for ((id, amount) in drops) {
                this[id] = (getOrDefault(id, 0).toLong() + amount).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            }
        }
    }
}
