package com.starport.defense.mr.ui.battle

import java.util.Locale
import kotlin.math.roundToInt

internal data class DamageShare(val source: String, val damage: Float, val fraction: Float)
internal data class DamageShares(val leaders: List<DamageShare>, val remaining: Float)

/** BattleSimulation returns the full breakdown in descending damage order. */
internal fun damageShares(breakdown: List<Pair<String, Float>>): DamageShares {
    val positive = breakdown.filter { it.second.isFinite() && it.second > 0f }
    val total = positive.sumOf { it.second.toDouble() }
    if (total == 0.0) return DamageShares(emptyList(), 0f)
    val leaders = positive.take(4).map { (source, damage) ->
        DamageShare(source, damage, (damage / total).toFloat())
    }
    val remaining = positive.drop(4).sumOf { it.second.toDouble() } / total
    return DamageShares(leaders, remaining.toFloat())
}

internal fun formatDamage(amount: Float): String = when {
    amount >= 1e12f -> String.format(Locale.ROOT, "%.1f万亿", amount / 1e12f)
    amount >= 1e8f -> String.format(Locale.ROOT, "%.1f亿", amount / 1e8f)
    amount >= 1e4f -> String.format(Locale.ROOT, "%.1f万", amount / 1e4f)
    else -> amount.roundToInt().toString()
}
