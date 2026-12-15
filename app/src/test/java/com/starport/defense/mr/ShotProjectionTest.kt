package com.starport.defense.mr

import com.starport.defense.mr.domain.engine.BattleSimulation.LiveBullet
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEffect
import com.starport.defense.mr.domain.engine.BattleSimulation.EffectKind
import com.starport.defense.mr.domain.engine.BattleSimulation.ShotEmitter
import com.starport.defense.mr.domain.engine.BattleSimulation.ShotLaunch
import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.scene.MercenaryTip
import com.starport.defense.mr.scene.RampartLayout
import com.starport.defense.mr.scene.ShotProjection
import java.io.File
import java.security.MessageDigest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ShotProjectionTest {
    private fun shot(emitter: ShotEmitter = ShotEmitter.PLAYER) = LiveBullet(
        id = 1, x = 0f, z = .20f, y = .30f, vx = 0f, vz = 3f, damage = 4f,
        element = ElementType.PHYSICAL, colorHex = 0L, pierceLeft = 0,
        canSplit = false, sourceSkill = "gun", life = .9f,
        launch = ShotLaunch(emitter, 0f, .1f, .68f),
    )

    @Test fun projectedShotStartsAtAnimatedTipEvenAfterPhysicsStep() {
        val projection = ShotProjection()
        val shot = shot()
        val before = shot.copy()
        projection.beginFrame()
        val tip = floatArrayOf(.1f, .25f, .4f)
        val start = projection.sample(shot) {
            assertEquals(ShotEmitter.PLAYER, it)
            ShotProjection.Offset(tip[0] - shot.x, tip[1] - shot.y, tip[2] - shot.z)
        }!!
        assertEquals(tip[0], shot.x + start.x * start.weight, .00001f)
        assertEquals(tip[1], shot.y + start.y * start.weight, .00001f)
        assertEquals(tip[2], shot.z + start.z * start.weight, .00001f)
        assertEquals(before, shot)
        assertSame(start, projection.current(shot))
        assertNull(start.trailWeight(.025f))
        // Pause and rotate the actor after launch. The projectile stays independent.
        projection.beginFrame()
        assertSame(start, projection.sample(shot) { error("recaptured on pause") })
        assertEquals(1f, start.weight, 0f)
        shot.z = .5f
        projection.beginFrame()
        assertSame(start, projection.sample(shot) { error("recaptured after release") })
        assertTrue(start.weight > 0f && start.weight < 1f)
        assertTrue(start.trailWeight(.025f)!! > start.weight)
        shot.z = .74f
        projection.beginFrame()
        assertNull(projection.sample(shot) { error("past the target") })
        start.update(.68f - shot.hitWidth, .68f - shot.hitWidth, 3f)
        assertEquals(0f, start.weight, .00001f)
        assertEquals(0f, start.slope, .00001f)
    }

    @Test fun volleyAndCoopOriginsStayIndependentAndResetBetweenBattles() {
        val projection = ShotProjection()
        val shots = listOf(shot(), shot(), shot(ShotEmitter.ALLY), shot(ShotEmitter.LEFT))
        val parts = shots.mapIndexed { index, b ->
            projection.sample(b) {
                assertEquals(b.launch!!.emitter, it)
                ShotProjection.Offset(index.toFloat(), 0f, 0f)
            }
        }
        projection.beginFrame()
        shots.forEachIndexed { index, b ->
            assertSame(parts[index], projection.sample(b) { error("lost projectile") })
        }
        projection.clear()
        assertNull(projection.sample(shots.first()) { null })
    }

    @Test fun supportArcsStayAtReleaseAndStreamingCannotRestartAnOldShot() {
        val projection = ShotProjection()
        val b = shot()
        val effect = LiveEffect(77, EffectKind.MISSILE_ARC, 0f, .1f, colorHex = 0L, life = .3f,
            maxLife = .34f, emitter = ShotEmitter.LEFT)
        val start = projection.arc(effect, .1f) {
            assertEquals(ShotEmitter.LEFT, it)
            ShotProjection.Offset(.3f, .2f, -.1f)
        }!!
        assertNull(projection.sample(b) { null })
        projection.beginFrame()
        effect.life -= .1f
        assertSame(start, projection.arc(effect, .4f) { error("arc followed moving actor") })
        assertEquals(.1f, start.start, 0f)
        assertNull(projection.sample(b) { error("recaptured an existing shot after streaming") })
    }

    @Test fun noCorrectionsAfterHitOrForSpellsAndChildren() {
        val projection = ShotProjection()
        val b = shot()
        for (sample in listOf(b.copy(launch = null), b.copy(isSplitChild = true), b.copy(hitIds = mutableSetOf(4)))) {
            assertNull(projection.sample(sample) { error("unexpected visual capture") })
        }
    }

    @Test fun supportTracksMatchAssetsAndRepeatPauseAndResetWithClip() {
        val root = File("src/main/assets/models")
        val data = JSONObject(File(root, "merc-tips.json").readText())
        val files = root.listFiles()!!.filter { it.name.startsWith("merc_") && it.extension == "glb" }
        assertEquals(7, files.size)
        assertEquals(files.size, data.length())
        for (file in files) {
            val id = file.nameWithoutExtension
            val record = data.getJSONObject(id)
            val hash = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
            assertEquals(hash, record.getString("sha256"))
            val track = MercenaryTip.load(data, id)!!
            val first = listOf(track.x, track.y, track.z)
            val points = record.getJSONArray("xyz")
            val bias = RampartLayout.mercStance(id)
            track.advance(true, .9f)
            assertEquals(first, listOf(track.x, track.y, track.z))
            track.advance(true, .5f)
            val m = 3 * (points.length() / 3 / 2)
            val expected = listOf(bias.x, bias.lift, bias.z).mapIndexed { i, offset ->
                offset + points.getDouble(m + i).toFloat() * RampartLayout.MERC_HEIGHT
            }
            assertEquals(expected, listOf(track.x, track.y, track.z))
            track.advance(true, 0f)
            assertEquals(expected, listOf(track.x, track.y, track.z))
            track.advance(true, .5f)
            assertEquals(first, listOf(track.x, track.y, track.z))
            track.advance(true, .1f)
            track.advance(false, .2f)
            track.advance(true, .5f)
            assertEquals(first, listOf(track.x, track.y, track.z))
        }
    }
}
