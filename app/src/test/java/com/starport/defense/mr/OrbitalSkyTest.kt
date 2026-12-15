package com.starport.defense.mr

import com.starport.defense.mr.scene.galaxyMesh
import com.starport.defense.mr.scene.skyOpacity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs

class OrbitalSkyTest {
    @Test fun packagedPanoramaHasMatchedPreviewAndCompleteAstcMipChain() {
        val art = File("src/main/assets/art/deck")
        // Inspect the JPEG SOF marker directly, without desktop-only ImageIO.
        RandomAccessFile(File(art, "galaxy_preview.jpg"), "r").use { jpg ->
            assertEquals(0xffd8, jpg.readUnsignedShort())
            while (true) {
                val marker = jpg.readUnsignedShort()
                assertTrue(marker in 0xffc0..0xfffe && marker != 0xffda && marker != 0xffd9)
                val length = jpg.readUnsignedShort()
                assertTrue(length >= 2)
                if (marker == 0xffc0 || marker == 0xffc2) {
                    assertEquals(8, jpg.readUnsignedByte())
                    assertEquals(1024, jpg.readUnsignedShort())
                    assertEquals(2048, jpg.readUnsignedShort())
                    break
                }
                jpg.seek(jpg.filePointer + length - 2)
            }
        }
        // Only read the container header and level lengths, without decoding or copying 8K pixels.
        RandomAccessFile(File(art, "galaxy_16k.ktx"), "r").use { ktx ->
            fun le32() = Integer.reverseBytes(ktx.readInt())
            assertEquals(0xAB4B5458.toInt(), ktx.readInt())
            ktx.seek(12)
            assertEquals(0x04030201, le32())
            ktx.seek(28)
            assertEquals(0x93D4, le32()) // GL_COMPRESSED_SRGB8_ALPHA8_ASTC_6x6_KHR
            ktx.seek(36)
            assertEquals(8192, le32())
            assertEquals(4096, le32())
            ktx.seek(56)
            assertEquals(14, le32())
            val metadata = le32()
            ktx.seek(64L + metadata)
            repeat(14) { level ->
                val width = 8192 shr level
                val height = (4096 shr level).coerceAtLeast(1)
                val bytes = le32()
                assertEquals(((width + 5) / 6) * ((height + 5) / 6) * 16, bytes)
                ktx.seek(ktx.filePointer + bytes)
            }
            assertEquals(ktx.length(), ktx.filePointer)
        }
    }

    @Test fun skyFadeIsContinuousAtTheOldDialCutoffAndAtBothEnds() {
        assertEquals(0f, skyOpacity(-.1f), 0f)
        assertEquals(1f, skyOpacity(1.1f), 0f)
        var last = skyOpacity(0f)
        for (i in 1..100) {
            val current = skyOpacity(i / 100f)
            assertTrue(current >= last && current - last < .031f)
            last = current
        }
        assertEquals(1f, last, 0f)
    }

    @Test fun panoramaFacesForwardAndClosesBehindTheViewer() {
        val mesh = galaxyMesh()
        val uv = requireNotNull(mesh.uv0)
        val vertices = mesh.positions
        assertEquals(vertices.size, uv.size)
        fun point(u: Float, v: Float) = vertices[uv.indexOfFirst { it.x == u && it.y == v }]
        assertTrue(point(.5f, .5f).z < 0f)
        assertTrue(point(.75f, .5f).x > 0f)
        assertTrue(point(.25f, .5f).x < 0f)
        assertTrue(point(.5f, 0f).y > 0f)
        assertTrue(point(.5f, 1f).y < 0f)
        for (edge in uv.filter { it.x == 0f }) {
            val a = point(0f, edge.y)
            val b = point(1f, edge.y)
            assertEquals(a.x, b.x, 0f)
            assertEquals(a.y, b.y, 0f)
            assertEquals(a.z, b.z, 0f)
        }
        // Each triangle samples one short longitude interval, including both polar caps.
        for ((i, j, k) in mesh.triangleIndices.chunked(3)) {
            val u = uv[i].x
            assertTrue(abs(uv[j].x - u) < .01f && abs(uv[k].x - u) < .01f)
        }
    }
}
