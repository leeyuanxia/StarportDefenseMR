package com.starport.defense.mr

import com.starport.defense.mr.scene.DamageText
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.DamageStyle
import com.starport.defense.mr.domain.engine.BattleSimulation.VfxKind
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ElementType
import kotlin.math.abs
import kotlin.math.roundToLong
import org.junit.Assert.*
import org.junit.Test

class DamageTextTest {
    @Test fun smallHitsAreExact() {
        for (n in 0L..999L) assertEquals(n.toString(), DamageText.format(n))
    }

    @Test fun unitsRoundWithoutZeroPaddingOrCrossingThresholds() {
        val cases = mapOf(
            1_000L to "1K", 1_234L to "1.23K", 1_235L to "1.24K",
            3_600L to "3.6K", 6_025L to "6.03K", 40_100L to "40.1K",
            999_994L to "999.99K", 999_999L to "999.999K", 1_000_000L to "1M",
            3_855_384L to "3.86M", 40_428_044L to "40.43M", 194_730_288L to "194.73M",
            999_999_999L to "1000M", 3_203_798_720L to "3204M", Long.MAX_VALUE to "9223372036855M",
        )
        for ((n, label) in cases) {
            assertEquals(n.toString(), label, DamageText.format(n))
            assertTrue(label.all { it in DamageText.GLYPHS })
            assertTrue((DamageText.CRITICAL + label).all { it in DamageText.CRIT_GLYPHS })
        }
    }

    @Test fun hugeHitCanReachTheRendererWithoutIntClipping() {
        val hit = BattleSimulation.VfxEvent(BattleSimulation.VfxKind.CRIT_HIT, 0f, 0f, damage = 3_203_798_720L)
        assertEquals("3204M", DamageText.format(hit.damage))
    }

    @Test fun executionAndCappedNoticesUseGreenAndPercentageNumbersStayRedOnCrit() {
        for (symbol in listOf(DamageText.EXECUTE, DamageText.CAPPED)) {
            val ink = DamageText.noticeInk(symbol)
            assertEquals(0xFF52FF82.toInt(), ink.fill)
            assertTrue(symbol in ink.glyphs)
        }
        assertEquals(0xFF5DF4FF.toInt(), DamageText.noticeInk(DamageText.TELEPORT).fill)
        for (critical in listOf(false, true)) {
            val percent = DamageText.ink(DamageStyle.PERCENT, critical)
            val execution = DamageText.ink(DamageStyle.EXECUTION, critical)
            assertEquals(0xFFFF4B50.toInt(), percent.fill)
            assertEquals(0xFF52FF82.toInt(), execution.fill)
            assertTrue(DamageText.CRIT_GLYPHS.all { it in percent.glyphs && it in execution.glyphs })
        }
        assertEquals(DamageText.Ink.NORMAL, DamageText.ink(DamageStyle.STANDARD, false))
        assertEquals(DamageText.Ink.CRIT, DamageText.ink(DamageStyle.STANDARD, true))
    }

    private fun battle(stats: CombatBonuses, hp: Float = 1_000_000f) = BattleSimulation(47L).apply {
        start(StarportCatalog.stageMap.getValue(1), stats, mapOf("gun" to 1), false, customSeed = 47L)
        enemies.clear()
        enemies += BattleSimulation.LiveEnemy(101, StarportCatalog.enemyMap.getValue("sw_grub"),
            0f, 1.6f, 0f, hp, hp, 0f, 0f, 0)
        pendingVfx.clear()
    }

    @Test fun cappedPercentageAndBurnShowResolvedDamageWithoutRepeatedFrameNotices() {
        val stats = CombatBonuses(atkFlat = 1, critRate = 0f, pctHpThermo = .5f)
        val sim = battle(stats)
        val e = sim.enemies.single()
        repeat(2) { sim.applyNonGemPercent(e, 400_000f, ElementType.ICE, "cryo") }
        val event = sim.pendingVfx.single()
        assertEquals(VfxKind.PERCENT_DAMAGE, event.kind)
        assertEquals(DamageStyle.PERCENT, event.damageStyle)
        assertEquals(10_000L, event.damage)
        assertEquals(980_000f, e.hp, 0f)

        val burn = battle(stats)
        val target = burn.enemies.single()
        target.thermoBurnTimer = 1f
        burn.tickNegativeDamage(target, 1f)
        assertEquals(150_000L, burn.pendingVfx.single { it.kind == VfxKind.PERCENT_DAMAGE }.damage)
        assertEquals(850_000f, target.hp, 0f)
    }

    @Test fun mixedImpactsEmitExactlyOneNumberAndExecutionTakesPriorityOnlyWhenItAddsDamage() {
        fun hit(stats: CombatBonuses, expected: DamageStyle, base: Float = 10f, embedded: Boolean = false) {
            val sim = battle(stats)
            val shot = BattleSimulation.LiveBullet(20, 0f, 1.6f, 0f, 0f, 1f, damage = base,
                element = ElementType.PHYSICAL, colorHex = 0xFFFFFFFF, pierceLeft = 1,
                canSplit = false, sourceSkill = "gun", life = 1f)
            val result = sim.applyDamage(sim.enemies.single(), base, shot.element, shot.sourceSkill,
                isProjectile = true, impact = shot, includesPercent = embedded)
            val event = sim.pendingVfx.single { it.damage > 0L }
            assertEquals(abs(result).roundToLong(), event.damage)
            assertEquals(if (result < 0f) VfxKind.CRIT_HIT else VfxKind.HIT, event.kind)
            assertEquals(expected, event.damageStyle)
        }
        val plain = CombatBonuses(atkFlat = 1, critRate = 0f)
        hit(plain, DamageStyle.STANDARD)
        hit(plain, DamageStyle.PERCENT, embedded = true)
        hit(plain.copy(pctHpGeneric = .01f), DamageStyle.PERCENT)
        hit(plain.copy(pctHpCrit = .01f), DamageStyle.STANDARD)
        hit(plain.copy(pctHpCrit = .01f, fullHpGuaranteedCrit = true), DamageStyle.PERCENT)
        val both = plain.copy(pctHpGeneric = .01f, instantKillChance = 1f)
        hit(both, DamageStyle.EXECUTION)
        hit(both, DamageStyle.PERCENT, base = 500_000f)
    }
}
