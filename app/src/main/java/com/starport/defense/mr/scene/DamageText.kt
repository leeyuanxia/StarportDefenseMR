package com.starport.defense.mr.scene

import com.starport.defense.mr.domain.engine.BattleSimulation.DamageStyle

/** Integer combat events, compacted only when rendered. No locale or float rounding on the UI path. */
internal object DamageText {
    const val GLYPHS = "0123456789.KM"
    const val CRITICAL = '!'
    const val TELEPORT = 'T'
    const val EXECUTE = 'X'
    const val CAPPED = 'C'
    const val CRIT_GLYPHS = GLYPHS + CRITICAL

    enum class Ink(val glyphs: String, val fill: Int, val outline: Int) {
        NORMAL(GLYPHS, 0xFFFFFBF2.toInt(), 0xEB0A0E18.toInt()),
        CRIT(CRIT_GLYPHS, 0xFFFFDA44.toInt(), 0xF5481604.toInt()),
        WARP(TELEPORT.toString(), 0xFF5DF4FF.toInt(), 0xF5042738.toInt()),
        EXECUTION(CRIT_GLYPHS + EXECUTE + CAPPED, 0xFF52FF82.toInt(), 0xF503331C.toInt()),
        PERCENT(CRIT_GLYPHS, 0xFFFF4B50.toInt(), 0xF540080F.toInt()),
    }

    fun ink(style: DamageStyle, critical: Boolean) = when (style) {
        DamageStyle.STANDARD -> if (critical) Ink.CRIT else Ink.NORMAL
        DamageStyle.PERCENT -> Ink.PERCENT
        DamageStyle.EXECUTION -> Ink.EXECUTION
    }

    fun noticeInk(symbol: Char) = if (symbol == TELEPORT) Ink.WARP else Ink.EXECUTION

    fun format(amount: Long): String {
        if (amount < 1_000L) return amount.toString()
        if (amount < 1_000_000L) {
            // Keep K below a million, even when rounding would give "1000K".
            if (amount >= 999_995L) return "999.${amount % 1000}K"
            return hundredths((amount + 5L) / 10L, 'K')
        }
        // Retain M for very large hits as well. Divide before rounding to avoid Long overflow.
        if (amount >= 1_000_000_000L) {
            val millions = amount / 1_000_000L + if (amount % 1_000_000L >= 500_000L) 1 else 0
            return "${millions}M"
        }
        return hundredths((amount + 5_000L) / 10_000L, 'M')
    }

    private fun hundredths(value: Long, suffix: Char) = buildString(7) {
        append(value / 100)
        val tail = (value % 100).toInt()
        if (tail != 0) {
            append('.')
            append(tail / 10)
            if (tail % 10 != 0) append(tail % 10)
        }
        append(suffix)
    }
}
