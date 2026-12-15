package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.debuffMask
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ElementType
import com.starport.defense.mr.domain.model.EnemyDebuff
import com.starport.defense.mr.scene.ContactArt
import com.starport.defense.mr.scene.RAGE_TEXTURE
import com.starport.defense.mr.scene.SkillContacts
import com.starport.defense.mr.scene.statusAccent
import com.starport.defense.mr.scene.StatusHistory
import com.starport.defense.mr.scene.statusTextures
import com.starport.defense.mr.scene.visibleStatusMask
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactFeedbackTest {
    private fun target(id: Int = 1) = LiveEnemy(
        id, StarportCatalog.enemyMap.getValue("sw_grub"), 0f, 1f, 0f,
        100_000f, 100_000f, 0f, 0f, 0,
    )

    @Test fun uniqueMobileArtForEveryContactAndState() {
        assertEquals(StarportCatalog.skillMap.keys, ContactArt.entries.map { it.glyph.id }.toSet())
        assertEquals(EnemyDebuff.entries.size, statusTextures.size)
        val paths = ContactArt.entries.map { it.texture } + statusTextures + RAGE_TEXTURE
        val hashes = mutableSetOf<List<Byte>>()
        for (path in paths) {
            val bytes = File("src/main/assets",path).readBytes()
            assertTrue(path,hashes.add(MessageDigest.getInstance("SHA-256").digest(bytes).toList()))
            val header = ByteBuffer.wrap(bytes)
            assertEquals(path,0x89504e47.toInt(),header.int)
            assertEquals(path,256,header.getInt(16))
            assertEquals(path,256,header.getInt(20))
            assertEquals(path,6,bytes[25].toInt()) // 8-bit RGBA
        }
    }

    @Test fun throttlesFieldsAndRotatesPrioritiesWithoutBacklog() {
        val batch = SkillContacts()
        val target = target()
        val seen = mutableSetOf<ContactArt>()
        repeat(5) { frame ->
            batch.begin(frame.toFloat())
            repeat(99) { for (art in ContactArt.entries) batch.contact(target,art.glyph.id,false) }
            var count = 0
            batch.drain(true) { count++; seen.add(it.art) }
            assertEquals(3,count)
        }
        assertEquals(ContactArt.entries.toSet(),seen)
        batch.begin(5f)
        batch.drain(false) { error("A hit survived its frame") }
        batch.contact(target,"napalm",false)
        batch.contact(target(5).apply { x=.33f },"napalm",true)
        var shown = 0
        batch.drain(false) { shown++; assertTrue(it.critical); assertEquals(.33f,it.x,.0001f) }
        batch.begin(5.01f)
        batch.contact(target,"napalm",false)
        batch.drain(false) { error("Repeated field hit escaped cooldown") }
        batch.clear()
        batch.contact(target,"napalm",false)
        batch.drain(false) { shown++ }
        assertEquals(2,shown)
    }

    @Test fun visualContactsSkipDodgesAndStatusTicksWithoutChangingRolls() {
        fun battle() = BattleSimulation(1957L).apply {
            start(StarportCatalog.stageMap.getValue(1),CombatBonuses(atkFlat=100,critRate=.45f),
                mapOf("gun" to 1),coop=false)
        }
        val visible = battle()
        val hidden = battle()
        var events = 0
        visible.skillContactSink = BattleSimulation.SkillContactSink { _, _, _ -> events++ }
        val a = target()
        val b = target()
        for (sim in listOf(visible,hidden)) {
            val dodge = target().copy(spec=a.spec.copy(evasionChance=1f))
            sim.applyDamage(dodge,10f,ElementType.PHYSICAL,"gun",isProjectile=true)
            sim.applyDamage(if (sim === visible) a else b,2f,ElementType.ICE,"cryo",statusTick=true)
        }
        assertEquals(0,events)
        repeat(64) {
            val hit = visible.applyDamage(a,10f,ElementType.PHYSICAL,"gun")
            assertEquals(hidden.applyDamage(b,10f,ElementType.PHYSICAL,"gun"),hit,0f)
        }
        assertEquals(64,events)
        assertEquals(b.hp,a.hp,0f)
        assertEquals(hidden.pendingVfx,visible.pendingVfx)
    }

    @Test fun stackedStatusFeedbackSharesOneBeatAndRespectsTheBattleClock() {
        val e = target()
        e.frostbiteStacks = 99
        e.frostbiteClock = 3.07
        e.burnDps = 42f
        e.burnElapsed = .28
        assertEquals(.07f,e.statusAccent(EnemyDebuff.FROSTBITE,1f),.0001f)
        assertEquals(.28f,e.statusAccent(EnemyDebuff.BURN,1f),.0001f)
        assertEquals(.01f,e.statusAccent(EnemyDebuff.BURN,.01f),.0001f)
        assertEquals(1f,e.statusAccent(EnemyDebuff.STUN,1f),.0001f)
    }

    @Test fun fearOnOrdinaryEnemiesSurvivesShieldAndRageUntilItsOwnTimerExpires() {
        val e = target().apply {
            shield = 50f
            enraged = true
            fearTimer = .25f
            stunTimer = 2f
            freezeTimer = 2f
        }
        val history = StatusHistory()
        history.update(e.visibleStatusMask(true), 1f, true)
        assertEquals(EnemyDebuff.FEAR.bit, history.mask)
        assertEquals(EnemyDebuff.FEAR, history.at(0))
        assertEquals(0, e.debuffMask())
        e.fearTimer = 0f
        history.update(e.visibleStatusMask(true), 1.25f, false)
        assertEquals(0, history.mask)
        assertEquals(0f, history.thaw, 0f)
    }

    @Test fun shieldEnrageAndRecyclingUseActualControlRules() {
        val e = target().apply {
            shield = 50f
            freezeTimer = 1f
            stunTimer = 1f
            paralyzeTimer = 1f
        }
        val electric = EnemyDebuff.PARALYZE.bit or EnemyDebuff.STUN.bit
        assertEquals(electric,e.visibleStatusMask(true))
        assertEquals(electric or EnemyDebuff.FREEZE.bit,e.visibleStatusMask(false))
        assertEquals(0,e.debuffMask()) // ordinary mob still has no overhead badges
        e.enraged = true
        assertEquals(0,e.visibleStatusMask(false))
        e.deepFreezeTimer = 1f
        e.frostbiteStacks = 99
        e.frostbiteTimer = 1f
        e.permanentBurn = true
        val history = StatusHistory()
        history.update(e.visibleStatusMask(true),2f,true)
        assertEquals(EnemyDebuff.DEEP_FREEZE,history.at(0))
        assertEquals(EnemyDebuff.FROSTBITE,history.at(1))
        assertEquals(EnemyDebuff.BURN,history.at(2))
        history.update(0,3f,false)
        assertTrue(history.thaw>3f)
        history.update(0,3.02f,true)
        assertEquals(0f,history.thaw,0f)
    }
}
