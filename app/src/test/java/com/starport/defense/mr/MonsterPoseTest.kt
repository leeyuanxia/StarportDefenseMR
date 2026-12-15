package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.nextWindupSeconds
import com.starport.defense.mr.scene.MonsterPose
import org.junit.Assert.*
import org.junit.Test

class MonsterPoseTest {
    private fun enemy(code: String) = LiveEnemy(
        1, StarportCatalog.enemyMap.values.single { it.codexId == code },
        0f, 1f, 0f, 10f, 10f, 0f, 0f, 0,
    )

    @Test fun warningDoesNotLoopTheAttack() {
        val e = enemy("B06")
        e.attackCooldown = 0f
        e.windupTimer = 1.15f
        e.attackAnim = .65f
        assertTrue(MonsterPose.attackTime(e) < 0f)
        e.windupTimer = .25f
        assertEquals(0f, MonsterPose.attackTime(e), .0001f)
        e.windupTimer = .125f
        assertEquals(.25f, MonsterPose.attackTime(e), .0001f)
        e.windupTimer = 0f
        e.attackCooldown = .8f
        e.attackAnim = 1f
        assertEquals(.5f, MonsterPose.attackTime(e), .0001f)
        e.attackAnim = .2f
        assertTrue(MonsterPose.attackTime(e) < 0f)
    }

    @Test fun alternatingAttacksUseTheUpcomingWindupWithoutMutation() {
        val e = enemy("E03")
        e.attackCooldown = .1f
        assertEquals(.3f, MonsterPose.attackTime(e), .0001f)
        e.attackCount = 1
        assertEquals(e.spec.attackWindupSec, e.nextWindupSeconds(), 0f)
        assertEquals(0f, e.windupTimer, 0f)
        assertEquals(1, e.attackCount)
        e.burrowed = true
        assertTrue(MonsterPose.attackTime(e) < 0f)
    }

    @Test fun shortComboGapIsNotASecondStrike() {
        val e = enemy("N08")
        e.attackCount = 1
        e.attackCooldown = .08f
        e.attackAnim = 1f
        assertEquals(.38f, e.nextWindupSeconds(), .0001f)
        assertEquals(.5f, MonsterPose.attackTime(e), .0001f)
    }
}
