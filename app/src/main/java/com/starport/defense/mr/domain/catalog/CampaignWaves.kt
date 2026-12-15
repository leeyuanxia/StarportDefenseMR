package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.domain.model.StageSpec

/** A plan contains only the base spawns. Once a restricted unit is replaced it creates no backlog. */
object CampaignWaves {
    data class Event(
        val enemyId: String,
        val atSec: Float,
        val hpShare: Float = 1f,
        val afterPreviousBoss: Boolean = false,
    )

    fun events(stage: StageSpec, eliteMode: Boolean = false): List<Event> = buildList {
        val first = if (eliteMode) 60f else 90f
        val second = if (eliteMode) 150f else 210f
        val third = if (eliteMode) 210f else 330f
        if (eliteMode && stage.id == 1 && stage.eliteIds.isEmpty()) add(Event("sw_brood", first))
        stage.eliteIds.forEachIndexed { index, id ->
            add(Event(id, if (index == 0) first else second))
        }
        stage.bossIds.forEachIndexed { index, id ->
            val share = when {
                stage.bossIds.size == 1 -> 1f
                index == 0 -> 0.45f
                else -> 0.55f
            }
            add(Event(id, if (index == 0) second else third, share, afterPreviousBoss = index > 0))
        }
    }

    // Hamilton apportionment. Integer remainders and roster-order ties keep both co-op peers in sync.
    private fun apportion(count: Int, weights: IntArray): IntArray {
        val sum = weights.sum().toLong()
        val result = IntArray(weights.size) { (weights[it].toLong() * count / sum).toInt() }
        val extras = count - result.sum()
        if (extras > 0) {
            weights.indices.sortedByDescending { weights[it].toLong() * count % sum }
                .take(extras).forEach { result[it]++ }
        }
        return result
    }

    /**
     * counts already includes mode and surge modifiers. Allocate globally before splitting into waves,
     * so low-percentage units don't disappear when the individual waves are small.
     */
    fun plan(stage: StageSpec, counts: List<Int>): List<List<String>> {
        require(counts.all { it >= 0 })
        val names = stage.minions
        val weights = if (stage.minionWeights.isEmpty()) IntArray(names.size) { 1 }
            else stage.minionWeights.toIntArray()
        val total = apportion(counts.sum(), weights)
        val order = weights.indices.sortedByDescending { weights[it] }
        val stream = ArrayList<String>(counts.sum())

        // In each section, take the most overdue species first. A short burst per group on stage 88
        // alternates the two pairs instead of releasing all four threats simultaneously.
        fun emit(quota: IntArray) {
            val count = quota.sum()
            val debt = IntArray(names.size)
            val left = quota.copyOf()
            var pair = -1
            repeat(count) { slot ->
                var best = -1
                var inPair = -1
                for (index in left.indices) {
                    if (left[index] == 0) continue
                    debt[index] += quota[index]
                    if (best < 0 || debt[index] > debt[best]) best = index
                    if (index / 2 == pair && (inPair < 0 || debt[index] > debt[inPair])) inPair = index
                }
                if (names.size == 4) {
                    if (slot % 5 == 0 || inPair < 0) pair = best / 2 else best = inPair
                }
                stream.add(names[best])
                left[best]--
                debt[best] -= count
            }
        }

        // Distribute the other types throughout the introductory waves before a new type is eligible.
        fun delay(quota: IntArray, index: Int, slots: Int) {
            if (slots == 0) return
            val early = apportion(slots, quota.copyOf().apply { this[index] = 0 })
            emit(early)
            for (i in quota.indices) quota[i] -= early[i]
        }

        // Short side activities use one continuous mix. Only a full run follows the 5 / 7 / 8
        // learning windows and the debut-wave rules in the campaign design.
        if (counts.size == 20 && counts.all { it > 0 }) {
            val opener = counts.take(5).sum()
            val middle = counts.subList(5, 12).sum()
            val firstWeights = IntArray(names.size).apply {
                this[order[0]] = 82
                this[order[1]] = 18
                if (stage.id == 6 && "ae_drone" in names) {
                    this[order[0]] = 79
                    this[names.indexOf("ae_drone")] = 3
                }
            }
            val midWeights = IntArray(names.size) { weights[it] * 4 }.apply {
                this[order[0]] = weights[order[0]] * 5
                this[order[1]] = weights[order[1]] * 5
            }
            val lesson = stage.id == 5 && names == listOf("sw_grub", "sw_hopper", "n05")
            val early = apportion(opener, if (lesson) intArrayOf(46, 10, 0) else firstWeights)
            val mid = apportion(middle, if (lesson) intArrayOf(260, 111, 70) else midWeights)
            val late = IntArray(names.size) { total[it] - early[it] - mid[it] }
            val flight = if (stage.id == 6) names.indexOf("ae_drone") else -1
            val mother = names.indexOf("si_splitter")
            // The guard also permits tooling to request artificial, front-loaded wave sizes.
            if (late.all { it >= 0 } && early[order[0]] >= counts.first() &&
                (flight < 0 || early[flight] <= counts[4]) &&
                (mother < 0 || mid[mother] <= counts.subList(8, 12).sum())
            ) {
                repeat(counts.first()) { stream.add(names[order[0]]) }
                early[order[0]] -= counts.first()
                if (flight >= 0) delay(early, flight, counts.subList(1, 4).sum())
                emit(early)
                if (mother >= 0) delay(mid, mother, counts.subList(5, 8).sum())
                emit(mid)
                emit(late)
            }
        }
        if (stream.isEmpty()) emit(total)
        var position = 0
        return counts.map { size ->
            val start = position
            position += size
            stream.subList(start, position)
        }
    }
}
