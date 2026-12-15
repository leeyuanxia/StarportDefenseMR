package com.starport.defense.mr.domain.model

/** Stable enum keys are used in the save. Bundle amounts also drive the lobby preview. */
enum class FreePack(
    val title: String,
    val resets: String,
    val diamonds: Int,
    val potions: Int,
    val forgeStones: Int,
) {
    DAILY("每日礼包", "每天", 30, 40, 1),
    WEEKLY("每周礼包", "每周一", 180, 20, 8),
    MONTHLY("每月礼包", "每月 1 日", 600, 60, 25),
}
