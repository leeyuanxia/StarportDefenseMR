package com.starport.defense.mr.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.SystemClock
import android.util.Log
import com.starport.defense.mr.R
import com.starport.defense.mr.domain.engine.BattleSimulation
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Low-latency MR Audio Engine for 《星港防线：向异星开炮》:
 * - Seamless stereo OGG Vorbis looping BGM ([MediaPlayer]) across Lobby, Battle & Boss phases
 *   with automatic pause-ducking and headset foreground/background lifecycle management.
 * - Zero-stall 12-stream [SoundPool] for 20 layered sci-fi combat & UI SFX with per-effect
 *   rate limiting and subtle natural pitch jitter to prevent clipping during 1,500-monster waves.
 */
class StarportAudioEngine(context: Context) {

    companion object {
        private const val TAG = "StarportAudio"
    }

    enum class BgmTrack(val resId: Int) {
        NONE(0),
        LOBBY(R.raw.bgm_lobby),
        BATTLE(R.raw.bgm_battle),
        BOSS(R.raw.bgm_boss),
    }

    enum class SfxId(
        val resId: Int,
        val baseGain: Float,
        val minGapMs: Long,
        val pitchJitter: Float,
    ) {
        RIFLE(R.raw.sfx_rifle, 0.52f, 55L, 0.06f),
        RELOAD(R.raw.sfx_reload, 0.78f, 350L, 0.02f),
        HIT(R.raw.sfx_hit, 0.36f, 65L, 0.09f),
        CRIT(R.raw.sfx_crit, 0.66f, 85L, 0.06f),
        EXPLOSION(R.raw.sfx_explosion, 0.80f, 95L, 0.07f),
        ICE(R.raw.sfx_ice, 0.68f, 100L, 0.06f),
        LIGHTNING(R.raw.sfx_lightning, 0.72f, 95L, 0.08f),
        LASER(R.raw.sfx_laser, 0.76f, 150L, 0.04f),
        WIND(R.raw.sfx_wind, 0.68f, 120L, 0.06f),
        CRAWLER(R.raw.sfx_crawler, 0.72f, 220L, 0.04f),
        ENEMY_DEATH(R.raw.sfx_enemy_death, 0.44f, 80L, 0.10f),
        WALL_HIT(R.raw.sfx_wall_hit, 0.78f, 160L, 0.04f),
        LEVEL_UP(R.raw.sfx_level_up, 0.88f, 250L, 0.0f),
        BOSS_WARN(R.raw.sfx_boss_warn, 0.95f, 800L, 0.0f),
        MECH_DROP(R.raw.sfx_mech_drop, 0.92f, 400L, 0.0f),
        VICTORY(R.raw.sfx_victory, 0.92f, 1000L, 0.0f),
        DEFEAT(R.raw.sfx_defeat, 0.88f, 1000L, 0.0f),
        UI_CLICK(R.raw.sfx_ui_click, 0.50f, 45L, 0.04f),
        UPGRADE(R.raw.sfx_upgrade, 0.80f, 110L, 0.02f),
        GACHA_LEGEND(R.raw.sfx_gacha_legend, 0.94f, 350L, 0.0f),
    }

    private val appContext = context.applicationContext
    private val rng = Random(20261211)
    private var soundPool: SoundPool? = null
    private val sfxSampleIds = ConcurrentHashMap<SfxId, Int>()
    private val loadedSamples = ConcurrentHashMap<Int, Boolean>()
    private val lastPlayMs = ConcurrentHashMap<SfxId, Long>()

    private var mediaPlayer: MediaPlayer? = null
    private var desiredTrack: BgmTrack = BgmTrack.NONE
    private var playingTrack: BgmTrack = BgmTrack.NONE

    @Volatile private var bgmEnabled: Boolean = true
    @Volatile private var sfxEnabled: Boolean = true
    @Volatile private var bgmVolume: Float = 0.55f
    @Volatile private var sfxVolume: Float = 0.85f
    @Volatile private var bgmDucked: Boolean = false
    @Volatile private var inForeground: Boolean = true
    @Volatile private var released: Boolean = false

    init {
        initSoundPool()
    }

    private fun initSoundPool() {
        runCatching {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val sp = SoundPool.Builder()
                .setMaxStreams(12)
                .setAudioAttributes(attrs)
                .build()
            sp.setOnLoadCompleteListener { _, sampleId, status ->
                if (status == 0) loadedSamples[sampleId] = true
            }
            SfxId.entries.forEach { sfx ->
                val sid = sp.load(appContext, sfx.resId, 1)
                if (sid > 0) sfxSampleIds[sfx] = sid
            }
            soundPool = sp
            Log.i(TAG, "SoundPool initialized with ${sfxSampleIds.size} sci-fi SFX streams")
        }.onFailure { t ->
            Log.w(TAG, "SoundPool init skipped: ${t.message}")
        }
    }

    @Synchronized
    fun syncConfig(
        bgmOn: Boolean,
        sfxOn: Boolean,
        bgmVol: Float = bgmVolume,
        sfxVol: Float = sfxVolume,
    ) {
        if (released) return
        bgmEnabled = bgmOn
        sfxEnabled = sfxOn
        bgmVolume = bgmVol.coerceIn(0f, 1f)
        sfxVolume = sfxVol.coerceIn(0f, 1f)
        applyBgmState()
    }

    @Synchronized
    fun setBgmTrack(track: BgmTrack) {
        if (released) return
        if (desiredTrack == track && (mediaPlayer != null || !bgmEnabled || track == BgmTrack.NONE)) return
        desiredTrack = track
        applyBgmState()
    }

    @Synchronized
    fun setBgmDucked(ducked: Boolean) {
        if (released || bgmDucked == ducked) return
        bgmDucked = ducked
        updateBgmVolumeOnly()
    }

    @Synchronized
    fun setAppForeground(foreground: Boolean) {
        if (released || inForeground == foreground) return
        inForeground = foreground
        applyBgmState()
    }

    private fun applyBgmState() {
        val shouldPlay = bgmEnabled && inForeground && desiredTrack != BgmTrack.NONE
        if (!shouldPlay) {
            runCatching {
                mediaPlayer?.let { mp ->
                    if (mp.isPlaying) mp.pause()
                }
            }
            if (!bgmEnabled || desiredTrack == BgmTrack.NONE) {
                stopAndReleasePlayer()
            }
            return
        }
        if (playingTrack != desiredTrack || mediaPlayer == null) {
            stopAndReleasePlayer()
            runCatching {
                val mp = MediaPlayer.create(appContext, desiredTrack.resId) ?: return
                mp.isLooping = true
                val vol = effectiveBgmVolume()
                mp.setVolume(vol, vol)
                mp.start()
                mediaPlayer = mp
                playingTrack = desiredTrack
                Log.i(TAG, "BGM_START track=$desiredTrack vol=$vol")
            }.onFailure { t ->
                Log.w(TAG, "BGM start failed for $desiredTrack: ${t.message}")
            }
        } else {
            runCatching {
                mediaPlayer?.let { mp ->
                    val vol = effectiveBgmVolume()
                    mp.setVolume(vol, vol)
                    if (!mp.isPlaying) mp.start()
                }
            }
        }
    }

    private fun updateBgmVolumeOnly() {
        val vol = effectiveBgmVolume()
        runCatching { mediaPlayer?.setVolume(vol, vol) }
    }

    private fun effectiveBgmVolume(): Float {
        val duck = if (bgmDucked) 0.36f else 1.0f
        return (bgmVolume * duck).coerceIn(0f, 1f)
    }

    private fun stopAndReleasePlayer() {
        runCatching {
            mediaPlayer?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        mediaPlayer = null
        playingTrack = BgmTrack.NONE
    }

    fun playSfx(sfx: SfxId, volumeScale: Float = 1f) {
        if (released || !sfxEnabled || !inForeground) return
        val sp = soundPool ?: return
        val sid = sfxSampleIds[sfx] ?: return
        if (loadedSamples[sid] != true) return

        val now = runCatching { SystemClock.elapsedRealtime() }.getOrElse { System.currentTimeMillis() }
        val prev = lastPlayMs[sfx] ?: 0L
        if (now - prev < sfx.minGapMs) return
        lastPlayMs[sfx] = now

        val vol = (sfx.baseGain * sfxVolume * volumeScale).coerceIn(0.02f, 1f)
        val rate = if (sfx.pitchJitter > 0f) {
            (1f + (rng.nextFloat() * 2f - 1f) * sfx.pitchJitter).coerceIn(0.75f, 1.35f)
        } else 1f
        runCatching { sp.play(sid, vol, vol, 1, 0, rate) }
    }

    /** Translates batched simulation [BattleSimulation.VfxEvent]s into throttled combat SFX with zero allocations! */
    fun playBattleVfxEvents(events: List<BattleSimulation.VfxEvent>) {
        if (released || !sfxEnabled || !inForeground || events.isEmpty()) return
        for (i in 0 until events.size) {
            val ev = events[i]
            when (ev.kind) {
                BattleSimulation.VfxKind.MUZZLE -> playSfx(SfxId.RIFLE, 1.0f)
                BattleSimulation.VfxKind.MERC_SHOT -> playSfx(SfxId.RIFLE, 0.55f)
                BattleSimulation.VfxKind.MECH_SHOT -> playSfx(SfxId.RIFLE, 0.85f)
                BattleSimulation.VfxKind.HIT, BattleSimulation.VfxKind.SHIELD_HIT -> playSfx(SfxId.HIT, 0.9f)
                BattleSimulation.VfxKind.CRIT_HIT -> playSfx(SfxId.CRIT, 1.0f)
                BattleSimulation.VfxKind.DEATH -> playSfx(SfxId.ENEMY_DEATH, if (ev.scale >= 1.5f) 1.2f else 0.9f)
                BattleSimulation.VfxKind.EXPLOSION -> playSfx(SfxId.EXPLOSION, ev.scale.coerceIn(0.65f, 1.25f))
                BattleSimulation.VfxKind.LIGHTNING -> playSfx(SfxId.LIGHTNING, ev.scale.coerceIn(0.75f, 1.15f))
                BattleSimulation.VfxKind.ICE_SHATTER -> playSfx(SfxId.ICE, ev.scale.coerceIn(0.75f, 1.15f))
                BattleSimulation.VfxKind.WALL_HIT -> playSfx(SfxId.WALL_HIT, 1.0f)
                BattleSimulation.VfxKind.LEVEL_UP -> playSfx(SfxId.LEVEL_UP, 1.0f)
                BattleSimulation.VfxKind.MECH_LAND -> playSfx(SfxId.MECH_DROP, 1.0f)
                BattleSimulation.VfxKind.RELOAD -> playSfx(SfxId.RELOAD, 1.0f)
                BattleSimulation.VfxKind.LASER -> playSfx(SfxId.LASER, 1.0f)
                BattleSimulation.VfxKind.WIND -> playSfx(SfxId.WIND, 1.0f)
                BattleSimulation.VfxKind.CRAWLER_DEPLOY -> playSfx(SfxId.CRAWLER, 1.0f)
                BattleSimulation.VfxKind.BOSS_WARN -> playSfx(SfxId.BOSS_WARN, 1.0f)
                BattleSimulation.VfxKind.GEM_EXECUTE, BattleSimulation.VfxKind.GEM_TELEPORT, BattleSimulation.VfxKind.GEM_CAPPED,
                BattleSimulation.VfxKind.PERCENT_DAMAGE,
                BattleSimulation.VfxKind.SPAWN, BattleSimulation.VfxKind.BURROW_EMERGE -> Unit
            }
        }
    }

    @Synchronized
    fun release() {
        if (released) return
        released = true
        stopAndReleasePlayer()
        runCatching { soundPool?.release() }
        soundPool = null
        sfxSampleIds.clear()
        loadedSamples.clear()
    }
}
