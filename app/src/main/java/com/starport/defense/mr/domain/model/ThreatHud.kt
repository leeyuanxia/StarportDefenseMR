package com.starport.defense.mr.domain.model

/** Shared visual order and colors for the tabletop badges and the detailed status strip. */
enum class EnemyDebuff(val label: String, val tint: Long) {
    DEEP_FREEZE("深冻", 0xFFADEBFF),
    FREEZE("冻结", 0xFF71D6FF),
    FEAR("恐惧", 0xFF61FFF0),
    PARALYZE("麻痹", 0xFFFCE67A),
    STUN("眩晕", 0xFFFFCE70),
    SLOW("减速", 0xFF7EF2CD),
    GRIEVOUS("重伤", 0xFFFF8796),
    SHOCK("感电", 0xFFD9AEFF),
    VULNERABLE("易伤", 0xFFFF9CCD),
    BROKEN("破损", 0xFFFFCCA4),
    FROSTBITE("冻伤", 0xFF8DC4FF),
    BURN("灼烧", 0xFFFFA265),
    ELECTRIC_BURN("电燃", 0xFFE0CFFF),
    THERMAL_BURN("热燃", 0xFFFFBD70),
    BLEED("流血", 0xFFFF757C),
    NO_SPLIT("禁裂", 0xFF98EDBE);

    val bit: Int get() = 1 shl ordinal
}

/** null duration is a lasting mark, not a one-second timer refreshed every step. */
data class EnemyDebuffHud(val kind: EnemyDebuff, val seconds: Int?, val stacks: Int = 0)

data class ThreatHud(
    val id: Int,
    val name: String,
    val isBoss: Boolean,
    val hpRatio: Float,
    val enraged: Boolean,
    val enrageSeconds: Int,
    val debuffs: List<EnemyDebuffHud>,
    val phaseText: String? = null,
)
