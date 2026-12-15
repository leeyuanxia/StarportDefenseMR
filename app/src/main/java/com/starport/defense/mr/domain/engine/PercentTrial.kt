package com.starport.defense.mr.domain.engine

/** Scenario selection is local to a replay. Every battle starts in LIVE and no save stores it. */
internal enum class PercentTrial(
    val thermoInterval: Float = 1f,
    val otherInterval: Float = 1f,
    val hitOnly: Boolean = false,
) {
    LIVE,
    THERMO_2S(2f),
    BURNS_2S(2f, 2f),
    THERMO_HIT_1S(hitOnly = true),
    THERMO_HIT_2S(2f, hitOnly = true),
}
