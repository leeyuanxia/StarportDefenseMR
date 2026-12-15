package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.EnemyTier
import com.starport.defense.mr.scene.LobbyRosterCache
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

class MonsterAssetsTest {
    @Test fun lobbyRetainsOnlyTwoStagesAndDoesNotDropOtherAssets() {
        val species = StarportCatalog.enemyMap.keys
        val cache = LobbyRosterCache(species)
        var previous = emptyList<String>()
        for (stage in StarportCatalog.stages) {
            assertTrue(cache.changed(stage, 7))
            assertFalse(cache.changed(stage, 7))
            assertTrue(cache.changed(stage, 8))
            val keep = (stage.fullLineup + previous).toSet()
            assertEquals(keep, species.filterNot(cache::canRelease).toSet())
            assertFalse(cache.canRelease("wall_titan"))
            assertFalse(cache.canRelease("skill_crawler"))
            previous = stage.fullLineup
        }
    }

    @Test fun everySpeciesHasItsOwnRigPortraitAndOneSecondStrike() {
        val assets = File("src/main/assets")
        val models = File(assets,"models")
        val meta = JSONObject(File(models,"model-meta.json").readText())
        val pictures = mutableSetOf<List<Byte>>()
        val roster = StarportCatalog.enemies
        assertEquals(75, roster.size)
        assertEquals(75, roster.map { it.codexId }.distinct().size)
        for (enemy in roster) {
            val id = enemy.id
            val file = File(models, "$id.glb")
            val bytes = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(id, 0x46546c67, bytes.int)
            assertEquals(id, 2, bytes.int)
            assertEquals(id, file.length(), bytes.int.toLong())
            val json = ByteArray(bytes.int)
            assertEquals(id, 0x4e4f534a, bytes.int)
            bytes.get(json)
            val gltf = JSONObject(String(json, Charsets.UTF_8))
            val extras = gltf.getJSONObject("extras")
            assertEquals(id, enemy.codexId, extras.getString("species"))
            assertEquals(id, "+Z", extras.getString("forward"))
            val entry = meta.getJSONObject(id)
            val limit = when (enemy.tier) {
                EnemyTier.NORMAL -> 3000
                EnemyTier.ELITE -> 5000
                EnemyTier.BOSS -> 9000
            }
            assertTrue(id, entry.getInt("triangles") in 1..limit)
            assertTrue(id, entry.getBoolean("hasSkin"))
            assertEquals(id, entry.getInt("joints"), gltf.getJSONArray("skins").getJSONObject(0).getJSONArray("joints").length())
            val clips = gltf.getJSONArray("animations")
            assertEquals(id, listOf("idle", "walk", "attack"), (0 until clips.length()).map { clips.getJSONObject(it).getString("name") })
            val time = clips.getJSONObject(2).getJSONArray("samplers").getJSONObject(0).getInt("input")
            val duration = gltf.getJSONArray("accessors").getJSONObject(time).getJSONArray("max").getDouble(0)
            assertEquals(id, 1.0, duration, .0001)
            val image = File(assets, enemy.assetPath).readBytes()
            assertTrue(id, pictures.add(MessageDigest.getInstance("SHA-256").digest(image).toList()))
        }
    }
}
