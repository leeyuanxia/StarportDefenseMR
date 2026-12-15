package com.starport.defense.mr

import com.starport.defense.mr.domain.model.BattleHudSnapshot
import com.starport.defense.mr.domain.model.WallCooldownHud
import com.starport.defense.mr.ui.battle.WallTimer
import com.starport.defense.mr.ui.battle.wallStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class WallCooldownStripTest {
    @Test fun timerOrderFollowsSlotsAndSkipsNonTimedEffects() {
        val view = BattleHudSnapshot(wallCooldowns = listOf(
            WallCooldownHud("wall_12", 96f, 192f),
            WallCooldownHud("wall_10", 0f, 0f),
            WallCooldownHud("wall_07", 0f, 48f),
            WallCooldownHud("wall_09", 144f, 144f),
            WallCooldownHud("wall_festival", 48f, 192f),
        )).wallStatus()
        assertEquals(listOf(
            WallTimer("wall_12", 96, 180),
            WallTimer("wall_07", 0, 0),
            WallTimer("wall_09", 144, 360),
            WallTimer("wall_festival", 48, 90),
        ), view.timers)
    }

    @Test fun portraitIsReadyOnlyWhenSimulatorTimerExpires() {
        fun view(left: Float) = BattleHudSnapshot(
            wallCooldowns = listOf(WallCooldownHud("wall_12", left, 240f)),
        ).wallStatus()
        assertEquals(view(0.12f), view(0.01f))
        assertEquals(WallTimer("wall_12", 1, 2), view(0.01f).timers.single())
        assertEquals(WallTimer("wall_12", 0, 0), view(0f).timers.single())
        assertEquals(view(0f), view(-0.01f))
    }
}
