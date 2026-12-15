package com.starport.defense.mr

import com.starport.defense.mr.domain.model.Biome
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.scene.FieldLayout
import com.starport.defense.mr.scene.StarportSandtableScene
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.max

class FieldLayoutTest {
    private val assets = File("src/main/assets")
    private val models = File(assets, "models")
    private val meta = JSONObject(File(models, "model-meta.json").readText())

    private fun geometry(id: String, limit: Int): JSONObject {
        val entry = meta.getJSONObject(id)
        assertTrue(id, entry.getInt("triangles") in 1..limit)
        assertFalse(id, entry.getBoolean("hasSkin"))
        val bytes = ByteBuffer.wrap(File(models, "$id.glb").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(id, 0x46546c67, bytes.int)
        assertEquals(id, 2, bytes.int)
        assertEquals(id, bytes.capacity(), bytes.int)
        val json = ByteArray(bytes.int)
        assertEquals(id, 0x4e4f534a, bytes.int)
        bytes.get(json)
        val gltf = JSONObject(String(json, Charsets.UTF_8))
        val meshes = gltf.getJSONArray("meshes")
        assertEquals(1, meshes.length())
        val parts = meshes.getJSONObject(0).getJSONArray("primitives")
        assertEquals(id, 2, parts.length())
        for (i in 0..1) {
            val attrs = parts.getJSONObject(i).getJSONObject("attributes")
            assertTrue(id, attrs.has("TEXCOORD_0") && attrs.has("NORMAL"))
        }
        return entry
    }

    @Test fun gateLineMatchesSpawnAndAimWithoutMovingTheRampart() {
        assertEquals(FieldLayout.GATE_Z, FieldLayout.localZ(BattleSimulation.SPAWN_Z), .000001f)
        assertEquals(BattleSimulation.SPAWN_Z, FieldLayout.logicalZ(FieldLayout.GATE_Z), .000001f)
        for (z in listOf(0f, BattleSimulation.WALL_Z, BattleSimulation.WALL_CONTACT_Z, .365f, .425f, .50f)) {
            assertEquals(.645f - z * .435f, FieldLayout.localZ(z), .000001f)
        }
        for (i in 0..300) {
            val z = i * .01f
            val shown = FieldLayout.localZ(z)
            assertEquals(z, FieldLayout.logicalZ(shown), .000001f)
            assertTrue(FieldLayout.localZ(z + .001f) < shown)
        }
    }

    @Test fun gatesLeaveClearanceOnBothWidths() {
        for (biome in Biome.entries) {
            val gate = geometry("portal_${biome.id}", 5000)
            val half = max(abs(gate.getJSONArray("min").getDouble(0)), gate.getJSONArray("max").getDouble(0))
            val main = half * FieldLayout.gateScale(0)
            val side = half * FieldLayout.gateScale(1)
            assertEquals(FieldLayout.gateScale(1), FieldLayout.gateScale(-1), .0001f)
            for (width in listOf(StarportSandtableScene.SOLO_WIDTH_M, StarportSandtableScene.COOP_WIDTH_M)) {
                val offset = width * FieldLayout.GATE_LANE
                assertTrue(biome.id, offset > main + side)
                assertTrue(biome.id, offset + side < width * .40)
            }
        }
    }

    @Test fun eachBiomeHasTextureMappedTerrainAndItsOwnMap() {
        val pictures = mutableSetOf<List<Byte>>()
        fun checkImage(path: String, w: Int, h: Int) {
            val data = File(assets, path).readBytes()
            val png = ByteBuffer.wrap(data)
            assertEquals(0x89504e47.toInt(), png.int)
            assertEquals(w, png.getInt(16))
            assertEquals(h, png.getInt(20))
            assertTrue(path, pictures.add(MessageDigest.getInstance("SHA-256").digest(data).toList()))
        }
        for (biome in Biome.entries) {
            val field = geometry("field_${biome.id}", 20000)
            val extent = field.getJSONArray("extent")
            assertTrue(biome.id, extent.getDouble(0) >= StarportSandtableScene.SOLO_WIDTH_M)
            assertTrue(biome.id, extent.getDouble(2) >= StarportSandtableScene.BOARD_DEPTH_M)
            checkImage(biome.mapAsset, 800, 450)
        }
        checkImage("art/deck/gate_orbit.png", 384, 384)
    }
}
