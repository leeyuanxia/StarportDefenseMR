package com.starport.defense.mr

import com.starport.defense.mr.domain.engine.BattleSimulation.DamageStyle
import com.starport.defense.mr.domain.engine.BattleSimulation.VfxEvent
import com.starport.defense.mr.domain.engine.BattleSimulation.VfxKind
import com.starport.defense.mr.scene.BattleRenderBudget
import com.starport.defense.mr.scene.takeRenderSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BattleRenderBudgetTest {
    @Test
    fun burstHoldsDecorationLimitBrieflyAndResetsBetweenBattles() {
        val budget = BattleRenderBudget()
        budget.update(.02f, 4, 3, 1, 1, 12)
        assertFalse(budget.busy)
        budget.update(.02f, 4, 3, 1, 16, 12)
        assertTrue(budget.busy)
        budget.update(.2f, 4, 3, 1, 1, 12)
        assertTrue(budget.busy)
        budget.update(.2f, 4, 3, 1, 1, 12)
        assertFalse(budget.busy)
        budget.update(.02f, 72, 0, 0, 0, 0)
        assertTrue(budget.busy)
        budget.reset()
        assertFalse(budget.busy)
    }

    @Test
    fun activeSkillsRemainVisibleAfterLargeGroupDies() {
        val budget = BattleRenderBudget()
        budget.update(.02f, 3, 1, 68, 1, 0)
        val count = budget.selectEffects(68) { it < 60 }
        assertEquals(13, count)
        assertEquals((60..67).toList() + (0..4).toList(), budget.visible.take(count))
        assertEquals(20, budget.selectEffects(100) { it < 60 })
        assertEquals((60..79).toList(), budget.visible.take(20))
        budget.reset()
        assertEquals(12, budget.selectEffects(12) { true })
        assertEquals((0..11).toList(), budget.visible.take(12))
        assertEquals(0, budget.selectEffects(0) { false })
    }

    @Test
    fun crowdCutsOnlyDecorativeBurstsAndRecoversAfterTheHold() {
        val budget = BattleRenderBudget()
        fun frame(n: Int, dt: Float = .016f) = budget.update(dt, n, 0, 0, 0, 0)
        fun draws(kind: VfxKind, scale: Float = 1f) = (1..8).count {
            budget.drawEvent(VfxEvent(kind, 0f, 0f, scale = scale))
        }
        frame(71)
        assertEquals(6, draws(VfxKind.HIT))
        frame(72)
        assertEquals(4, draws(VfxKind.HIT))
        assertEquals(2, draws(VfxKind.DEATH))
        assertEquals(2, budget.trailSlots)
        frame(144)
        assertEquals(2, draws(VfxKind.HIT))
        assertEquals(1, draws(VfxKind.CRIT_HIT))
        assertEquals(0, draws(VfxKind.SPAWN))
        assertEquals(1, draws(VfxKind.DEATH))
        assertEquals(1, budget.trailSlots)
        assertEquals(8, draws(VfxKind.DEATH, 1.65f))
        assertEquals(8, draws(VfxKind.GEM_TELEPORT))
        assertEquals(8, draws(VfxKind.GEM_EXECUTE))
        assertEquals(8, draws(VfxKind.PERCENT_DAMAGE))
        assertTrue(budget.drawEvent(VfxEvent(VfxKind.HIT, 0f, 0f, damageStyle = DamageStyle.EXECUTION)))
        frame(0, .2f)
        assertTrue(budget.swarm)
        assertEquals(2, draws(VfxKind.HIT))
        frame(0, .2f)
        assertFalse(budget.crowded)
        assertFalse(budget.swarm)
        assertEquals(8, draws(VfxKind.HIT))
        frame(1500)
        assertEquals(1, budget.contactSlots)
        budget.reset()
        assertFalse(budget.swarm)
        assertFalse(budget.crowded)
    }

    @Test
    fun lateWarningIsDrawnAheadOfSkillsAndMinorDeathsInASwarm() {
        val budget = BattleRenderBudget()
        budget.update(.016f, 1500, 0, 800, 0, 0)
        val n = budget.selectEffects(800, isWarning = { it == 799 }) { it < 700 }
        assertEquals(10, n)
        assertEquals(listOf(799) + (700..708), budget.visible.take(n))
        assertEquals(0, budget.selectEffects(800) { true })
        assertEquals(20, budget.selectEffects(800, isWarning = { true }) { false })
    }

    @Test
    fun droppedProjectileDoesNotRebindEveryRemainingModel() {
        // 32 three-part projectiles. Expire the first between frames.
        val slots = ArrayList((0 until 96).toList())
        val wanted = (3 until 96).toList()
        assertEquals(93, wanted.indices.count { slots[it] != wanted[it] })
        var rebinds = 0
        for (i in wanted.indices) {
            val slot = slots.takeRenderSlot(i, 96) { it == wanted[i] }
            if (slot != wanted[i]) rebinds++
        }
        assertEquals(0, rebinds)
        assertEquals(wanted, slots.take(wanted.size))
        assertEquals((0 until 96).toSet(), slots.toSet())
    }

    @Test
    fun lookaheadNeverTakesClaimedOrDisabledSlots() {
        val slots = arrayListOf("claimed", "a", "b", "disabled")
        assertEquals("a", slots.takeRenderSlot(1, 3) { it == "claimed" || it == "disabled" })
        assertEquals("b", slots.takeRenderSlot(1, 3) { it == "b" })
        assertEquals(listOf("claimed", "b", "a", "disabled"), slots)
        assertEquals("disabled", slots.takeRenderSlot(3, 3) { true })
    }
}
