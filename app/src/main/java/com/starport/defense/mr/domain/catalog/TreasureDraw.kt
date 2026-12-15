package com.starport.defense.mr.domain.catalog

import com.starport.defense.mr.domain.model.PlayerSaveState
import kotlin.random.Random

object TreasureDraw {
    const val PITY = 200
    private const val SCALE = 10_000
    data class Prize(val label: String, val amount: Int, val rate: Int, val asset: String = "")
    data class Draw(val save: PlayerSaveState, val indices: List<Int>)

    // Clockwise order on the board. Rates are in basis points, before the guarantee.
    val prizes = listOf(
        Prize("赤晶", 5, 40), Prize("星币", 300, 1400), Prize("技能手册", 3, 1400),
        Prize("璀璨钥匙", 1, 60), Prize("基建材料", 3, 1400), Prize("图纸", 3, 1450),
        Prize("锻造石", 1, 1000), Prize("洗练水", 3, 1400), Prize("星币", 1500, 440),
        Prize("图纸", 8, 500), Prize("洗练水", 6, 400), Prize("普通钥匙", 1, 510),
    ).also { check(it.sumOf(Prize::rate) == SCALE) }

    fun cost(count: Int, useTickets: Boolean): Int {
        require(count == 1 || count == 5)
        return if (useTickets) count else if (count == 5) 270 else 60
    }

    internal fun prizeIndex(ticket: Int): Int {
        require(ticket in 0 until SCALE)
        var value = ticket
        return prizes.indexOfFirst { value -= it.rate; value < 0 }
    }

    fun draw(save: PlayerSaveState, count: Int, useTickets: Boolean, rng: Random = Random.Default): Draw? {
        if (count != 1 && count != 5) return null
        val price = cost(count, useTickets)
        if ((if (useTickets) save.treasureTickets else save.diamonds) < price) return null
        var misses = save.treasurePity.coerceIn(0, PITY - 1)
        val totals = IntArray(prizes.size)
        val indices = List(count) {
            val index = if (misses >= PITY - 1) 0 else prizeIndex(rng.nextInt(SCALE))
            misses = if (index == 0) 0 else misses + 1
            totals[index] += prizes[index].amount
            index
        }
        fun credit(balance: Int, amount: Int) =
            (balance.toLong() + amount).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val next = save.copy(
            treasureTickets = save.treasureTickets - if (useTickets) price else 0,
            diamonds = save.diamonds - if (useTickets) 0 else price,
            treasurePity = misses,
            redCrystals = credit(save.redCrystals, totals[0]),
            gold = credit(save.gold, totals[1] + totals[8]),
            manuals = credit(save.manuals, totals[2]),
            brilliantKeys = credit(save.brilliantKeys, totals[3]),
            wallMaterials = credit(save.wallMaterials, totals[4]),
            blueprints = credit(save.blueprints, totals[5] + totals[9]),
            forgeStones = credit(save.forgeStones, totals[6]),
            potions = credit(save.potions, totals[7] + totals[10]),
            supplyKeys = credit(save.supplyKeys, totals[11]),
        )
        return Draw(next, indices)
    }
}
