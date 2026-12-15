package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.domain.model.FreePack
import com.starport.defense.mr.domain.model.PlayerSaveState
import java.time.LocalDate

/** One claim per current calendar period, using the same 04:00 boundary as daily forging. */
object FreePacks {
    data class Availability(val day: Long, val ready: List<FreePack>, val clockBehind: Boolean)

    fun availability(save: PlayerSaveState, now: Long = System.currentTimeMillis() / 1000L): Availability {
        val day = DailyForge.dayKey(now)
        if (day < save.dailyForge.dayKey || save.freePackDays.values.any { it > day }) {
            return Availability(day, emptyList(), true)
        }
        val date = LocalDate.ofEpochDay(day)
        val ready = FreePack.entries.filter { pack ->
            val first = when (pack) {
                FreePack.DAILY -> day
                FreePack.WEEKLY -> day - date.dayOfWeek.value + 1
                FreePack.MONTHLY -> day - date.dayOfMonth + 1
            }
            (save.freePackDays[pack] ?: Long.MIN_VALUE) < first
        }
        return Availability(day, ready, false)
    }

    data class Receipt(
        val save: PlayerSaveState,
        val packs: List<FreePack> = emptyList(),
        val error: String? = null,
    ) {
        val diamonds get() = packs.sumOf { it.diamonds }
        val potions get() = packs.sumOf { it.potions }
        val forgeStones get() = packs.sumOf { it.forgeStones }
        val message get() = error ?: "已领取${packs.joinToString("、") { it.title }} · 星钻 +$diamonds · 洗练水 +$potions · 锻造石 +$forgeStones"
    }

    /** Null requests all currently available packs. Check the live save again on every click. */
    fun claim(
        save: PlayerSaveState,
        only: FreePack? = null,
        now: Long = System.currentTimeMillis() / 1000L,
    ): Receipt {
        val status = availability(save, now)
        if (status.clockBehind) return Receipt(save, error = "设备日期早于存档记录，请检查本地时间")
        val packs = status.ready.filter { only == null || it == only }
        if (packs.isEmpty()) return Receipt(save, error = "本期礼包已领取")
        val receipt = Receipt(save, packs)
        if (save.diamonds > Int.MAX_VALUE - receipt.diamonds ||
            save.potions > Int.MAX_VALUE - receipt.potions ||
            save.forgeStones > Int.MAX_VALUE - receipt.forgeStones
        ) return Receipt(save, error = "资源库存已满，礼包仍可领取")

        return receipt.copy(save = save.copy(
            diamonds = save.diamonds + receipt.diamonds,
            potions = save.potions + receipt.potions,
            forgeStones = save.forgeStones + receipt.forgeStones,
            freePackDays = save.freePackDays + packs.associateWith { status.day },
        ))
    }
}
