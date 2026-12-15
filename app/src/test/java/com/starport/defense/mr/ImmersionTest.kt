package com.starport.defense.mr

import com.starport.defense.mr.state.SkyTransition
import com.starport.defense.mr.state.SkyDial
import com.starport.defense.mr.state.dialPercent
import com.starport.defense.mr.scene.skyOpacity
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImmersionTest {
    @Test fun systemAlwaysUsesMixedWithoutAPeripheralBlackMask() {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/AndroidManifest.xml"))
        val metadata = doc.getElementsByTagName("meta-data")
        val actual = (0 until metadata.length).associate { i ->
            val attrs = metadata.item(i).attributes
            attrs.getNamedItem("android:name").nodeValue to attrs.getNamedItem("android:value")?.nodeValue
        }
        assertEquals("1", actual["pico.spatial.stage.style"])
        for (key in listOf("immersion", "immersion_min", "immersion_max")) {
            assertEquals("0", actual["pico.spatial.stage.$key"])
        }
    }

    @Test fun encoderAccumulatesSmallTurnsAndReversesImmediatelyAtTheStops() {
        val dial = SkyDial()
        var level = 0
        repeat(1800) { level = dial.advance(level, 1.0) }
        assertEquals(50, level)
        assertEquals(53, dial.advance(level, 103.0))
        assertEquals(100, dial.advance(53, 8000.0))
        assertEquals(99, dial.advance(100, -36.0))
        assertEquals(0, dial.advance(99, -6000.0))
        assertEquals(1, dial.advance(0, 36.0))
        assertEquals(26, dial.advance(25, 36.0))
        assertEquals(26, dial.advance(26, Double.NaN))
    }

    @Test fun controlsCanStopAnywhereAndHaveASymmetricMidpoint() {
        val sky = SkyTransition()
        for (i in 0..100) {
            repeat(60) { sky.advance(i, 1f / 90) }
            assertEquals(i / 100f, sky.amount, 0f)
            if (i > 0) assertTrue(skyOpacity(sky.amount) > skyOpacity((i - 1) / 100f))
        }
        assertEquals(.5f, skyOpacity(.5f), 0f)
        for (i in 0..100) {
            assertEquals(1f, skyOpacity(i / 100f) + skyOpacity((100 - i) / 100f), .00001f)
        }
    }

    @Test fun dialHonorsSystemRangeAndNeverTurnsIntoABinaryToggle() {
        val sweep = (70..100).map { requireNotNull(dialPercent(it, 70, 100)) }
        assertEquals(0, sweep.first())
        assertEquals(50, sweep[15])
        assertEquals(100, sweep.last())
        assertTrue(sweep.zipWithNext().all { (a, b) -> b - a in 3..4 })
        assertEquals(0, dialPercent(-3, 0, 100))
        assertEquals(100, dialPercent(120, 10, 90))
        assertEquals(50, dialPercent(45, 10, 80))
        assertNull(dialPercent(0, 0, 0))
        assertNull(dialPercent(100, 100, 100))
        assertNull(dialPercent(0, 80, 20))
    }

    @Test fun transitionUsesTimeAndSettlesExactlyAtEveryEndpoint() {
        for (hz in listOf(60, 72, 90, 120)) {
            val sky = SkyTransition()
            repeat(hz / 2) {
                val prev = skyOpacity(sky.amount)
                val next = skyOpacity(sky.advance(100, 1f / hz))
                assertTrue(next > prev && next - prev < .027f)
            }
            assertEquals(.525f, sky.amount, .00001f)
            for (target in listOf(100, 53, 0, 100, 0)) {
                repeat(hz * 2) { sky.advance(target, 1f / hz) }
                assertEquals(target / 100f, sky.amount, 0f)
            }
        }
    }

    @Test fun coarseNativeSamplesStillFadeAcrossFramesAndReverseWithoutAQueue() {
        val sky = SkyTransition()
        var previous = 0f
        var samples = 0
        for (raw in listOf(70, 75, 80, 85, 90, 95, 100)) {
            repeat(12) {
                val target = requireNotNull(dialPercent(raw, 70, 100))
                val rendered = skyOpacity(sky.advance(target, 1f / 90))
                assertTrue(rendered >= previous && rendered - previous < .018f)
                if (rendered != previous) samples++
                previous = rendered
            }
        }
        assertTrue(samples > 60)
        assertTrue(skyOpacity(sky.advance(0, 1f / 90)) < previous)
    }

    @Test fun rapidReversalFollowsCurrentTargetWithoutOvershooting() {
        val sky = SkyTransition(-4)
        val forward = sky.advance(150, .016f)
        assertTrue(forward > 0f && forward < .02f)
        val back = sky.advance(-40, .016f)
        assertTrue(back > 0f && back < forward)
        assertEquals(back, sky.advance(100, 0f), 0f)
        assertEquals(back, sky.advance(100, Float.NaN), 0f)
        assertTrue(sky.advance(50, 20f) - back < .036f)
    }
}
