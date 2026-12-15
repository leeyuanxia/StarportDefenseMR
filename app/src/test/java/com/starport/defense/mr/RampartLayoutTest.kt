package com.starport.defense.mr

import com.starport.defense.mr.scene.RampartLayout
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class RampartLayoutTest {
    private val models = File("src/main/assets/models")
    private val meta = JSONObject(File(models, "model-meta.json").readText())

    @Test fun wornCoreFacesOutOverTheShieldThroughoutItsSway() {
        // Each pair shares a parent, so their rest-pose delta is in the model frame.
        for ((id, front, rear) in listOf(
            Triple("core_cn_arc_g4", "fore_L", "hind_L"),
            Triple("core_cn_arc", "electric_neck", "static_tail"),
            Triple("core_cn_thermo", "ember_neck", "tail"),
            Triple("core_nine_fox", "neck", "brush4"),
        )) {
            val bytes = File(models, "$id.glb").readBytes()
            val length = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(12)
            val nodes = JSONObject(String(bytes, 20, length, Charsets.UTF_8)).getJSONArray("nodes")
            fun joint(name: String) = (0 until nodes.length()).map { nodes.getJSONObject(it) }
                .single { it.getString("name") == name }.getJSONArray("translation")
            val a = joint(front)
            val b = joint(rear)
            val dx = a.getDouble(0) - b.getDouble(0)
            val dz = a.getDouble(2) - b.getDouble(2)
            for (sway in listOf(-1, 0, 1)) {
                val angle = Math.toRadians((RampartLayout.CORE_YAW_DEG + sway * RampartLayout.CORE_SWAY_DEG).toDouble())
                val forwardZ = dz * cos(angle) - dx * sin(angle)
                assertTrue("$id turned away at sway $sway", forwardZ < 0.0)
            }
        }
    }

    @Test fun playersScaleWithoutEnlargingTheMercenariesOrOverrunningTheirPads() {
        assertEquals(.1887f, RampartLayout.PLAYER_HEIGHT, .000001f)
        assertEquals(.1836f, RampartLayout.ALLY_HEIGHT, .000001f)
        assertEquals(.0855f, RampartLayout.MERC_HEIGHT, .000001f)
        assertTrue(RampartLayout.PLAYER_RING * 1.08f < RampartLayout.PLAYER_PAD)
        assertTrue(RampartLayout.MERC_RING < RampartLayout.MERC_PAD)
        val layout = RampartLayout(1.1f, false)
        val deck = RampartLayout.PLATFORM_HEIGHT - RampartLayout.SEAT
        assertTrue(layout.top > deck && layout.top - RampartLayout.PAD_THICKNESS < deck)
    }

    @Test fun mercenarySolesStayAboveThePlatformDuringAnimation() {
        // Lowest signed Y and maximum sole radius after centring, in mm, across idle/shoot.
        val samples = mapOf("merc_iron" to (-4.48f to 33.95f), "merc_layla" to (-2.10f to 28.05f),
            "merc_chrono" to (0f to 17.88f),
            "merc_mk4" to (-2.47f to 25.53f), "merc_nova" to (-3.69f to 19.74f),
            "merc_rex" to (-2.30f to 27.27f), "merc_vivi" to (-2.53f to 22.51f))
        assertEquals(samples.keys, meta.keys().asSequence().filter { it.startsWith("merc_") }.toSet())
        for ((id, sample) in samples) {
            val stance = RampartLayout.mercStance(id)
            val clearance = sample.first + 1000f * stance.lift
            assertTrue(id, clearance in .2f..1f)
            assertTrue(id, sample.second + 5f < RampartLayout.MERC_RING * 500f)
        }
    }

    @Test fun allPadsClearEveryIntersectingWallTriangleInSoloAndCoop() {
        val walls = meta.keys().asSequence().filter { it.startsWith("wall_") }.toList()
        assertEquals(28, walls.size)
        val shapes = mutableSetOf<List<Byte>>()
        for (id in walls) {
            val bytes = File(models, "$id.glb").readBytes()
            val glb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val jsonBytes = glb.getInt(12)
            val doc = JSONObject(String(bytes, 20, jsonBytes, Charsets.UTF_8))
            val primitives = doc.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives")
            val accessors = doc.getJSONArray("accessors")
            fun view(a: JSONObject) = doc.getJSONArray("bufferViews").getJSONObject(a.getInt("bufferView"))
            fun offset(a: JSONObject) = 28 + jsonBytes + view(a).optInt("byteOffset") + a.optInt("byteOffset")
            val geometry = java.security.MessageDigest.getInstance("SHA-256")
            val pads = listOf(RampartLayout(1.10f, false), RampartLayout(1.48f, true)).flatMap { layout ->
                val sides = listOf(-layout.sideX, layout.sideX)
                val centres = if (layout.coop) sides else sides + 0f
                assertTrue(id, layout.sideX > .108f + .090f)
                assertEquals(if (layout.coop) -layout.sideX else 0f, layout.playerX, 0f)
                centres.map { x ->
                    // Include the 4 mm border around each pad. Convert to authored GLB coordinates.
                    val size = if (layout.coop || x == 0f) RampartLayout.PLAYER_PAD else RampartLayout.MERC_PAD
                    val half = size / 2f + .004f
                    val sx = layout.width / 1.10f
                    Pad((x - half) / sx, (x + half) / sx, half, layout.top)
                }
            }
            for (part in 0 until primitives.length()) {
                val mesh = primitives.getJSONObject(part)
                val pos = accessors.getJSONObject(mesh.getJSONObject("attributes").getInt("POSITION"))
                assertEquals(5126, pos.getInt("componentType"))
                val p = offset(pos)
                val stride = view(pos).optInt("byteStride", 12)
                val indices = if (mesh.has("indices")) accessors.getJSONObject(mesh.getInt("indices")) else null
                val ix = indices?.let { offset(it) } ?: 0
                val type = indices?.getInt("componentType")
                val count = (indices ?: pos).getInt("count")
                fun vertex(i: Int) = p + stride * when (type) {
                    null -> i
                    5121 -> glb.get(ix + i).toInt() and 255
                    5123 -> glb.getShort(ix + i * 2).toInt() and 65535
                    5125 -> glb.getInt(ix + i * 4)
                    else -> error("Unsupported index format $type")
                }
                for (i in 0 until count step 3) {
                    val a = vertex(i)
                    val b = vertex(i + 1)
                    val c = vertex(i + 2)
                    // Hash only triangle positions so renaming/recolouring a mesh cannot pass.
                    geometry.update(bytes, a, 12)
                    geometry.update(bytes, b, 12)
                    geometry.update(bytes, c, 12)
                    val ax = glb.getFloat(a)
                    val bx = glb.getFloat(b)
                    val cx = glb.getFloat(c)
                    val az = glb.getFloat(a + 8)
                    val bz = glb.getFloat(b + 8)
                    val cz = glb.getFloat(c + 8)
                    val peak = maxOf(glb.getFloat(a + 4), glb.getFloat(b + 4), glb.getFloat(c + 4))
                    assertTrue(id, peak <= .2201f && minOf(az, bz, cz) >= -RampartLayout.WALL_HALF_DEPTH - .0001f &&
                        maxOf(az, bz, cz) <= RampartLayout.WALL_HALF_DEPTH + .0001f)
                    for (pad in pads) {
                        if (minOf(ax, bx, cx) > pad.right || maxOf(ax, bx, cx) < pad.left) continue
                        if (minOf(az, bz, cz) > pad.halfDepth || maxOf(az, bz, cz) < -pad.halfDepth) continue
                        pad.peak = maxOf(pad.peak, peak)
                    }
                }
            }
            assertTrue("Reused geometry for $id", shapes.add(geometry.digest().toList()))
            for (pad in pads) {
                assertEquals("$id $pad", RampartLayout.PLATFORM_HEIGHT, pad.peak, .0001f)
                val clearance = pad.top - (pad.peak - RampartLayout.SEAT)
                assertTrue("$id $pad", clearance in .002f..RampartLayout.PAD_THICKNESS)
            }
        }
    }

    private data class Pad(
        val left: Float, val right: Float, val halfDepth: Float, val top: Float,
        var peak: Float = Float.NEGATIVE_INFINITY,
    )
}
