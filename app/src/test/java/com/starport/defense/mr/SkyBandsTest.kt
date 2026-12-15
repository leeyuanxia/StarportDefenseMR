package com.starport.defense.mr

import com.pico.spatial.core.ecs.resource.MeshModel
import com.starport.defense.mr.scene.galaxyMesh
import com.starport.defense.mr.scene.splitSkyBands
import com.starport.defense.mr.scene.SKY_BANDS
import com.starport.defense.mr.scene.skyBandOpacity
import com.starport.defense.mr.state.SkyTransition
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

class SkyBandsTest {
    private fun area(model: MeshModel): Double {
        val uv = requireNotNull(model.uv0)
        assertEquals(model.positions.size, uv.size)
        var total = 0.0
        for ((i, j, k) in model.triangleIndices.chunked(3)) {
            val a = model.positions[i]
            val b = model.positions[j]
            val c = model.positions[k]
            val x = b.x.toDouble() - a.x
            val y = b.y.toDouble() - a.y
            val z = b.z.toDouble() - a.z
            val u = c.x.toDouble() - a.x
            val v = c.y.toDouble() - a.y
            val w = c.z.toDouble() - a.z
            val nx = y * w - z * v
            val ny = z * u - x * w
            val nz = x * v - y * u
            val size = sqrt(nx * nx + ny * ny + nz * nz) * .5
            assertTrue(size > 0)
            total += size
            val span = maxOf(uv[i].x, uv[j].x, uv[k].x) - minOf(uv[i].x, uv[j].x, uv[k].x)
            assertTrue(span <= 1f / 128)
        }
        return total
    }

    @Test fun roomStartsBehindAndRecedesOnTheSamePath() {
        val back = SKY_BANDS - 1
        assertEquals(1f, skyBandOpacity(.5f, 0), 0f)
        assertEquals(0f, skyBandOpacity(.5f, back), 0f)
        for (i in 0..back) {
            assertEquals(1f, skyBandOpacity(1f, i), 0f)
            assertEquals(0f, skyBandOpacity(0f, i), 0f)
            for (n in 0..100) {
                val t = n / 100f
                val alpha = skyBandOpacity(t, i)
                assertEquals(1f, alpha + skyBandOpacity(1f - t, back - i), .00001f)
                if (i > 0) assertTrue(skyBandOpacity(t, i - 1) >= alpha)
            }
        }
    }

    @Test fun evenAnInstantDialSweepKeepsEveryBandContinuous() {
        val sky = SkyTransition()
        for (target in listOf(100, 0)) repeat(120) {
            val before = sky.amount
            val after = sky.advance(target, 1f / 90)
            for (i in 0 until SKY_BANDS) {
                val diff = skyBandOpacity(after, i) - skyBandOpacity(before, i)
                assertTrue(kotlin.math.abs(diff) < .042f)
                assertTrue(if (target == 100) diff >= 0f else diff <= 0f)
            }
        }
    }

    @Test fun partitionsPreserveAreaUvSeamAndSharedEdges() {
        val sphere = galaxyMesh()
        assertSame(sphere, splitSkyBands(sphere, 1, 18f).single())
        val original = area(sphere)
        for (count in listOf(2, 9, 32, SKY_BANDS)) {
            val bands = splitSkyBands(sphere, count, 18f)
            assertEquals(count, bands.size)
            assertEquals(original, bands.sumOf { area(it) }, original * 1e-6)
            var previous = emptySet<List<Float>>()
            for ((i, band) in bands.withIndex()) {
                val lo = (-18 * cos(i * PI / count)).toFloat()
                val hi = (-18 * cos((i + 1) * PI / count)).toFloat()
                assertEquals(lo, band.positions.minOf { it.z }, 0f)
                assertEquals(hi, band.positions.maxOf { it.z }, 0f)
                val uv = requireNotNull(band.uv0)
                fun edge(z: Float) = band.positions.indices.filter { band.positions[it].z == z }.map {
                    val p = band.positions[it]
                    // Each longitude owns a separate UV at the common pole.
                    if (kotlin.math.abs(p.y) == 18f) listOf(0f, p.y)
                    else listOf(p.x, p.y, uv[it].x, uv[it].y)
                }.toSet()
                if (i > 0) assertEquals(previous, edge(lo))
                previous = edge(hi)
            }
        }
    }
}
