package com.starport.defense.mr.domain.engine

import com.starport.defense.mr.BuildConfig
import com.starport.defense.mr.domain.catalog.CampaignWaves
import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.catalog.StarportSkillData
import com.starport.defense.mr.domain.catalog.CoralMark
import com.starport.defense.mr.domain.catalog.StarportExpeditionCatalog
import com.starport.defense.mr.domain.catalog.StarportExpeditionCatalog.Pulse
import com.starport.defense.mr.domain.model.*
import com.starport.defense.mr.ui.theme.AppColors
import kotlin.math.*
import kotlin.random.Random

/**
 * Pure-Kotlin high-performance combat simulation engine for 《星港防线：向异星开炮》.
 *
 * Spatial logical coordinates (honoring the user's ~3× longer & wider battlefield + slow pace!):
 * - x in [-1.0, +1.0] (mapped in ECS to 1.10 m wide solo / 1.48 m wide 2P co-op)
 * - z in [0.0, ARENA_DEPTH = 3.0] (0.0 = front armored rampart wall, 3.0 = far rift portals; 3× deeper!)
 * - y in [0.0, 0.5] (height above deck: ground 0.0, flying 0.18, burrow -0.04)
 *
 * Wave design rules strictly enforced:
 * 1. The campaign director schedules the weighted roster and optional events of each stage.
 * 2. Enemy count per wave escalates dramatically as wave number increases (thrilling horde waves!).
 * 3. Overall enemy movement speed is deliberately slow (~22–52s traverse along z = 3.0 -> 0.0).
 * 4. Elites (1.92×) and Bosses (2.90×) are significantly larger than normal minions (1.0×).
 */
class BattleSimulation(private val seed: Long = System.currentTimeMillis()) {

    companion object {
        private const val LASER_BASE_SECONDS = .86f
        const val ARENA_DEPTH = 3.0f        // 3× original depth (1.0 -> 3.0)!
        const val WALL_Z = 0.14f            // Player and skill origin stays on the rampart.
        private const val NORMAL_RADIUS = 0.075f
        const val WALL_CONTACT_Z = WALL_Z + 2f * NORMAL_RADIUS
        private fun radiusFor(tier: EnemyTier) = when (tier) {
            EnemyTier.NORMAL -> NORMAL_RADIUS
            EnemyTier.ELITE -> 0.135f
            EnemyTier.BOSS -> 0.21f
        }
        const val SPAWN_Z = 2.86f           // Far rift portal spawn edge
        const val GUN_RANGE_Z = 2.85f       // Commander pulse rifle MAX curved-arc range (95% of full 3.0 map!)
        const val BASE_MARCH_SPEED = 0.0944f // One global 20% reduction, including children and charges.
        const val MAX_ACTIVE_SOLO = 72
        const val MAX_ACTIVE_COOP = 92
        const val MAX_PENDING_VFX = 64
        const val MAX_FROSTBITE_STACKS = 99
        private const val FROSTBITE_BASE = 0.04f
        const val MAX_ACTIVE_SKILLS = 4     // Authentic 1 Gun + 4 Active Skill slots -> pool narrows for snowball builds!
        const val MAX_RUN_LEVEL = 20
        const val BASE_GUN_MAGAZINE = 30    // Pulse rifle magazine capacity (30 rounds -> reload cycle!)
        const val BASE_GUN_RELOAD_SEC = 3.00f // Base tactical reload duration when magazine hits 0/30 (initial 3s!)
        const val GUN_IDLE_AUTO_RELOAD_SEC = 6.00f // Auto-reload partial magazine after 6s with no target in range!
        const val BASE_GUN_FIRE_RATE_PER_SEC = 1.50f // Initial pulse rifle fire rate (1.5 shots/s!)
        const val BASE_GUN_FIRE_INTERVAL_SEC = 1f / BASE_GUN_FIRE_RATE_PER_SEC // 0.6667s per shot!
        const val GUN_EXPLOSIVE_RADIUS_SCALE = 0.50f // -50% gun bullet explosion affix radius (高爆弹头 / 破片爆燃 / 烈焰爆燃)!
        const val SKILL_AREA_SCALE = 0.80f           // -20% initial explosion / damage / AOE radius (strictly NOT targeting!)
        const val SKILL_PROJECTILE_SPEED_SCALE = 0.50f // -50% non-gun skill projectile velocity
        const val CRAWLER_SIZE_SCALE = 1.50f         // +50% armored crawler size (hitbox + 3D visual!)
        // Imported dimensions are already in gameplay units. Do not scale them a second time.
        internal const val ARC_CHAIN_RADIUS = .244f
        internal const val BEAM_WIDTH = .195f
        internal const val BLADE_WIDTH = .506f
        internal const val BARRAGE_RADIUS = .30f
        internal const val EYE_CONTACT_RADIUS = .341f
        internal const val EYE_MARGIN = .10f
        internal const val CRAWLER_WIDTH = .506f
        const val CRAWLER_SPEED_SCALE = 0.36f        // Armored crawler travel speed (+20% boost over previous 0.30x -> 0.36x!)
        const val KNOCKBACK_EFFECT_SCALE = 0.50f     // -50% knockback trigger rate, stagger & recoil effect
        const val KNOCKBACK_DISTANCE_SCALE = 0.30f   // -70% knockback push-back distance!
        const val MAX_GUN_BURST = 3         // Max burst rows per round (1 base + max 2 in-run picks = 3)
        const val MAX_GUN_VOLLEY = 4        // Absolute max bullets/row (1 base + max 2 in-run picks = 3 + 1 Armor gem = 4 -> MAX 3×4!)
        const val MAX_IN_RUN_BURST_PICKS = 2
        const val MAX_IN_RUN_VOLLEY_PICKS = 2
        internal const val SKILL_TIER_DAMAGE_PERCENT = 17
        private const val SKILL_TIER_COOLDOWN_PERCENT = 5
        private const val MAX_TIER_COOLDOWN_PERCENT = 35
        const val GUN_MAIN_COEFF = 0.24f    // Rule 3 exact primary bullet coefficient
        const val GUN_SPLIT_COEFF = GUN_MAIN_COEFF * SecondaryDamage.SPLIT_RATIO
        const val GUN_BASE_FIREPOWER_MUL = 1.65f // Calibrated live rifle firepower multiplier for 1.5 shots/s pacing!
        const val FIXED_CAMPAIGN_WAVES = 20 // Authentic fixed 20-wave campaign structure!
        const val GLOBAL_RUN_MONSTERS = 1_000 // Scheduled solo campaign minions, excluding events and summons.
        const val ELITE_SPAWN_TIME_SEC = 90f        // 01:30 fixed Elite arrival!
        const val BOSS_SPAWN_TIME_SEC = 210f        // 03:30 fixed Boss arrival!
        const val DUAL_BOSS_SECOND_TIME_SEC = 330f  // 05:30 2nd Boss on Dual-Boss milestone stages
        const val BOSS_ENRAGE_TIME_SEC = 510f       // 08:30, immune to ordinary control only.
        const val SIEGE_START_SEC = 1800f
        const val SIEGE_DAMAGE_RATIO = .01f
        const val CLEAR_WAVE_DELAY_SEC = 4f
        private const val OTHER_CLEAR_WAVE_DELAY_SEC = 6f
        const val EARLY_WAVE_INTERVAL_SEC = 20.0f   // Early waves spawn every 20s
        const val LATE_WAVE_INTERVAL_SEC = 15.0f    // Late waves arrive every 15s in solo campaign.
        const val SKIN_PROC_SCALE = 0.35f           // Controlled skin proc multiplier so skins complement skills without deleting waves!

        // Solo campaigns always schedule exactly 1,000 minions. Wave 20 supplies the final 100.
        val WAVE_MONSTER_COUNTS_20 = intArrayOf(
            3, 6, 8, 10, 14, 20, 26, 34, 43, 51,
            56, 61, 66, 72, 77, 82, 87, 90, 94, 100,
        )
        private const val MINION_XP = 8f
        // One wave per bar. Spread the 60 event XP across levels 10–19. The last bar
        // fills at level 20 without another draft, even if one hit clears multiple waves.
        val LEVEL_XP_NEEDS_20 = FloatArray(MAX_RUN_LEVEL) { i ->
            WAVE_MONSTER_COUNTS_20[i] * MINION_XP + if (i + 1 in 10..19) 6f else 0f
        }

        // Co-op and side activities retain their original quotas, surge multipliers and XP costs.
        private val OTHER_WAVE_COUNTS = intArrayOf(
            3, 6, 10, 15, 22, 30, 40, 52, 65, 78,
            84, 92, 100, 108, 116, 124, 131, 136, 141, 147,
        )
        private val OTHER_LEVEL_XP_NEEDS = floatArrayOf(
            24f, 48f, 80f, 120f, 168f, 224f, 288f, 360f, 440f, 528f,
            624f, 728f, 840f, 960f, 1088f, 1224f, 1368f, 1520f, 1428f,
        )

        /** Strict 4-way bullet conversion mutex sets: picking ANY ONE permanently locks out all other 3 paths! */
        val BULLET_FIRE_BRANCH_IDS = setOf("evo_fire_gun", "evo_fire_gun_plus")
        val BULLET_ICE_BRANCH_IDS = setOf("evo_ice_gun", "evo_ice_gun_plus", "evo_ice_shards")
        val BULLET_ELEC_BRANCH_IDS = setOf("evo_elec_gun", "evo_elec_gun_plus")
        val BULLET_SPLIT_BRANCH_IDS = setOf(
            "gun_split", "gun_split_quad", "gun_split_dmg", "gun_all_dmg", "gun_explosive",
            "gun_split_explosive", "gun_explosive_dmg", "gun_explosive_area",
        )
        private val GUN_EXTENSION_IDS = listOf(
            "gun_burst_plus", "gun_volley_plus", "gun_pierce_plus", "gun_pierce_ricochet",
            "gun_explosive_dmg", "gun_explosive_area",
        )
        val BULLET_CONVERSION_ENTRY_IDS = setOf("gun_split", "evo_fire_gun", "evo_ice_gun", "evo_elec_gun")

        fun xpNeedForLevel(curLevel: Int): Float =
            LEVEL_XP_NEEDS_20[(curLevel - 1).coerceIn(0, LEVEL_XP_NEEDS_20.lastIndex)]

        /** True curved radial arc check from commander origin (originX, WALL_Z) calibrated to tabletop aspect ratio! */
        fun isWithinArcRange(x: Float, z: Float, originX: Float, maxRangeZ: Float): Boolean {
            val dz = (z - WALL_Z).coerceAtLeast(0f)
            val dx = (x - originX) * 0.78f
            val maxRadius = (maxRangeZ - WALL_Z).coerceAtLeast(0.15f)
            // Reject distant enemies before doing the exact curved range check.
            return dz <= maxRadius && abs(dx) <= maxRadius && hypot(dx, dz) <= maxRadius
        }

        /** Maximum curved-arc Z depth at lateral offset [x] for a given centerline [maxRangeZ]. */
        fun arcDepthAtX(x: Float, originX: Float, maxRangeZ: Float): Float {
            val maxR = (maxRangeZ - WALL_Z).coerceAtLeast(0.15f)
            val dx = (x - originX) * 0.78f
            val rem = (maxR * maxR - dx * dx).coerceAtLeast(0f)
            return WALL_Z + sqrt(rem)
        }

        fun formatClock(sec: Float): String {
            val total = sec.toInt().coerceAtLeast(0)
            val m = total / 60
            val s = total % 60
            return String.format("%02d:%02d", m, s)
        }

        /** Authentic 3-band ballistic distance multiplier: Near (<=30%) 1.10x, Mid (30-70%) 1.00x, Far (>70%) 0.90x! */
        fun distanceMultiplierFor(z: Float): Float = when {
            z <= ARENA_DEPTH * 0.30f -> 1.10f
            z <= ARENA_DEPTH * 0.70f -> 1.00f
            else -> 0.90f
        }

        // ── Rule 5: Five-Tier Percent Cap & Depth Damage Pure Engine (exact from final_unified.json & api_gems_raw) ──
        /** L1 primary damage uses the equipped generic or critical gem's panel-attack multiplier. */
        fun calcL1PercentDamage(
            maxHp: Float, pct: Float, atk: Float, isCritPercent: Boolean,
            critCapMul: Float = 5f, genericCapMul: Float = 3f,
        ): Float {
            if (pct <= 0f || maxHp <= 0f || atk <= 0f) return 0f
            val cap = atk * (if (isCritPercent) critCapMul else genericCapMul).coerceAtLeast(0f)
            return minOf(maxHp * pct, cap)
        }

        /** L2 Elemental % Gem ATK Ceiling: 150,000× Panel ATK (15万倍攻击力) across all elemental %HP gems! */
        const val L2_PERCENT_ATK_CAP_MUL = 150_000f
        const val AIRSTRIKE_GEM_CAP = 100_000f

        /** L2 Elemental %: strictly bounded by L2_PERCENT_ATK_CAP_MUL (default 15万倍攻击力)! */
        fun calcL2ElementPercentDamage(baseHp: Float, pct: Float, atk: Float, capMultiplier: Float = L2_PERCENT_ATK_CAP_MUL): Float {
            if (pct <= 0f || baseHp <= 0f || atk <= 0f) return 0f
            return minOf(baseHp * pct, atk * capMultiplier)
        }

        /** Final ceiling per non-gem HP component. Do not use skill, gun, or temporary attack. */
        const val NON_GEM_PERCENT_CAP = 10_000f

        fun nonGemPercent(baseHp: Float, pct: Float, panelAtk: Float): Float =
            calcL2ElementPercentDamage(baseHp, pct, panelAtk, NON_GEM_PERCENT_CAP)

        /**
         * Tiered Instant-Kill (秒杀 裤子) damage ceiling by gem rarity:
         * - 传说(黄 r5, 1%): Panel ATK × 2,500
         * - 绝世(红 r6, 2%): Panel ATK × 5,000
         * - 至尊(彩 r7, 3%): Panel ATK × 10,000
         * Prevents underpowered players from steamrolling high stages & rewards gem tier upgrades!
         * STRICTLY NEVER applies to Elites or Bosses.
         */
        const val INSTAKILL_CAP_YELLOW_MUL = 2_500f
        const val INSTAKILL_CAP_RED_MUL = 5_000f
        const val INSTAKILL_CAP_SUPREME_MUL = 10_000f
        fun calcInstakillCap(effectiveAtk: Float, capMul: Float = INSTAKILL_CAP_YELLOW_MUL): Float =
            effectiveAtk.coerceAtLeast(1f) * capMul.coerceAtLeast(INSTAKILL_CAP_YELLOW_MUL)

        // Solo campaign calibration. The last row is the anchor for the extension.
        // Each factor below multiplies the stage 100 baseline once. No new ten-stage reset.
        private const val NORMAL_GROWTH = 1.012f
        private const val MAJOR_GROWTH = 1.016f
        const val REGEN_PER_SECOND_CAP = 1_000_000f
        private const val LATE_SHIELD_PULSE_CAP = 4_200_000f
        private val OPENING_HIT = floatArrayOf(47.52f, 53f, 59f, 65f, 66f)
        internal fun openingMinionHp(stageId: Int, spec: EnemySpec, wave: Int): Float {
            val reference = OPENING_HIT[stageId - 1]
            val hits = if (spec.codexId == "N02" || spec.codexId == "N05") 4.4f else 3.6f
            // Fixed table, no runtime equipment reads. Account for physical weakness and protection.
            val mitigation = (1f - spec.immunePhysicalRatio) * (1f - spec.frontShieldRatio) *
                (1f - spec.softDrProjectile) * (if (ElementType.PHYSICAL in spec.weakElements) 1.35f else 1f)
            val waveScale = .953f + (wave - 1).coerceIn(0, 19) * .005f
            return reference * hits * mitigation * waveScale / (1f + spec.shieldRatio)
        }
        /**
         * 10-Tier Pure-HP Exponential Difficulty Ladder (ZERO artificial late-game DR hacks!):
         * - Within a tier (X1..X0): smooth +9.5%/stage HP climb (1.00x -> 2.26x) and +4%/stage ATK climb.
         * - Difficulty scales purely through authentic exponential Monster HP pools — especially massive Elite & Boss HP
         *   (requiring L2 15万× %HP + CC) and Final-20 (S81..100) 16M–110M normal mob HP pools (making Boots【传送】
         *   + Pants【秒杀: 黄2500×/红5000×/至尊10000× ATK】naturally decisive without any artificial DR!).
         * - First 30 stages (T1-T3): Normal = single digits (3..10), Elite = tens (22..90), Boss = hundreds (145..734).
         */
        private val TIER_HP_BASE = floatArrayOf(
            1.0f, 6.2f, 20.0f, 60.0f, 178.0f, 525.0f, 1_550.0f, 9_400.0f, 70_500.0f, 223_000.0f,
        )
        // T1-T3 (S1-30) strictly remain single-digit Normal / tens Elite / hundreds Boss;
        // Wall damage follows the same ten tiers and is independent of the final chapter HP adjustments.
        private val TIER_NORM_MELEE = floatArrayOf(3.5f, 5.5f, 7.6f, 50.0f, 128.0f, 176.0f, 242.0f, 700.0f, 1560.0f, 2260.0f)
        private val TIER_NORM_RANGED = floatArrayOf(2.5f, 3.8f, 5.6f, 37.0f, 95.0f, 130.0f, 180.0f, 520.0f, 1160.0f, 1680.0f)
        private val TIER_NORM_ACID = floatArrayOf(7.0f, 10.8f, 15.5f, 100.0f, 250.0f, 345.0f, 475.0f, 1350.0f, 3020.0f, 4380.0f)
        private val TIER_ELITE_ATK = floatArrayOf(22.0f, 44.0f, 68.0f, 230.0f, 480.0f, 665.0f, 920.0f, 1820.0f, 3100.0f, 4450.0f)
        private val TIER_BOSS_ATK = floatArrayOf(145.0f, 340.0f, 545.0f, 1320.0f, 2850.0f, 3920.0f, 5380.0f, 7500.0f, 11800.0f, 17000.0f)

        /**
         * Pure-HP Elite & Boss prestige HP multiplier across S1..100 (ZERO artificial DR!):
         * - Smooth monotonic progression from 1.0× (S1) -> 1.45× (S70) -> 5.0× (S80) -> 32.0× (S90) -> 62.0× (S100).
         * - Keeps pre-Supreme S70 RAPID_REGEN Boss killable under -50% Grievous Wounds (~91M HP),
         *   while S91..S100 `2% × BossHP` (28亿..109亿) strictly exceeds `150,000× ATK` (11.5亿..15.1亿)!
         */
        fun eliteBossHpBoostForStage(stageId: Int): Float = when {
            stageId <= 10 -> 1.0f
            stageId <= 30 -> 1.0f + (stageId - 10) * 0.010f   // S11..S30: 1.01× -> 1.20×
            stageId <= 60 -> 1.20f + (stageId - 30) * 0.001f  // S31..S60: 1.201× -> 1.23×
            stageId <= 70 -> 1.23f + (stageId - 60) * 0.002f  // S61..S70: 1.232× -> 1.25× (~78M at S70!)
            stageId <= 80 -> 1.25f + (stageId - 70) * 0.375f  // S71..S80: 1.625× -> 5.00× (~19.0亿 at S80!)
            stageId <= 90 -> 14.0f + (stageId - 81) * 2.00f   // S81..S90: 14.0× -> 32.0×
            stageId <= 100 -> 35.0f + (stageId - 91) * 3.00f
            else -> 62f * (MAJOR_GROWTH / NORMAL_GROWTH).pow(stageId - 100)
        }

        /** Pure-HP design: ZERO artificial Final-20 DR or DoT dampening — difficulty comes strictly from monster HP & march pressure! */
        fun final20NormalSoftDr(stageId: Int): Float = 0f
        fun final20NormalPctDotFactor(stageId: Int): Float = 1.0f
        fun final20NormalSpeedMultiplier(stageId: Int): Float = when {
            stageId <= 10 -> 1.0f
            stageId <= 80 -> 1.0f + ((stageId - 10).toFloat() / 70f) * 0.28f
            else -> 1.28f + ((stageId - 80).coerceIn(0, 20).toFloat() / 20f) * 0.22f
        }

        fun difficultyTierFor(stageId: Int): Int = ((stageId - 1).coerceAtLeast(0) / 10).coerceIn(0, 14) + 1

        fun stageScaleFor(stageId: Int): Float {
            val s = stageId.coerceAtLeast(1)
            if (s > 100) return stageScaleFor(100) * NORMAL_GROWTH.pow(s - 100)
            return TIER_HP_BASE[(s - 1) / 10] * 1.095f.pow((s - 1) % 10)
        }

        fun computeEnemyAttackDamage(tier: EnemyTier, enemyId: String, isRanged: Boolean, stageId: Int): Float {
            val curve = when (tier) {
                EnemyTier.BOSS -> TIER_BOSS_ATK
                EnemyTier.ELITE -> TIER_ELITE_ATK
                EnemyTier.NORMAL -> when {
                    enemyId == "sw_acid" -> TIER_NORM_ACID
                    isRanged -> TIER_NORM_RANGED
                    else -> TIER_NORM_MELEE
                }
            }
            val s = stageId.coerceAtLeast(1)
            if (s <= 10) return curve[0] * (1f + (s - 1) * .04f) * 1.10f
            val at100 = curve.last() * 1.36f
            if (s >= 100) return at100 * NORMAL_GROWTH.pow(s - 100)
            // Preserve the light early game through S30. Ramp from there to S41 without
            // the old multi-fold S31 increase or the premature S22..30 pressure it caused.
            if (s in 21..40) {
                val at30 = when (tier) {
                    EnemyTier.BOSS -> 745f
                    EnemyTier.ELITE -> 92f
                    EnemyTier.NORMAL -> when {
                        enemyId == "sw_acid" -> 20.5f
                        isRanged -> 7.5f
                        else -> 10f
                    }
                }
                return if (s <= 30) curve[2] + (at30 - curve[2]) * ((s - 21) / 9f)
                else at30 + (curve[4] - at30) * ((s - 30) / 11f)
            }
            val i = (s - 1) / 10
            val start = if (i == 1) maxOf(curve[1], curve[0] * 1.36f * 1.10f * 1.01f) else curve[i]
            val end = if (i == 9) at100 else curve[i + 1]
            val progress = ((s - 1) % 10) / (if (i == 9) 9f else 10f)
            return start + (end - start) * progress
        }

        /**
         * Per-weapon / per-skill curved-arc engagement radius (centerline max Z):
         * - Primary Pulse Rifle (`gun`) ALWAYS has the MAXIMUM range = 95% of battlefield (2.85f curved arc)!
         * - Every active skill & merc is proportionally tighter (< 2.85f) so rifle leads engagement first!
         */
        fun engagementRangeZ(skillId: String): Float = when (skillId) {
            // Centreline absolute Z = WALL_Z (0.14) + the editor's range from the wall.
            "napalm" -> 1.14f
            "merc_left_flame" -> 1.48f  // 49% left merc flame mortar
            "merc_left" -> 1.55f        // 52% left merc flak support
            "quantum_orb" -> 1.689f
            "vibro_blade" -> 1.786f
            "singularity" -> 1.80f      // 60% roaming gravity vortex
            "zero_field" -> 1.884f
            "thermo", "cryo" -> 2.013f
            "merc_right" -> 2.05f       // 68% right merc sniper
            "mech" -> 2.10f             // 70% forward-deployed heavy mech cannons
            "orbital_laser" -> 2.272f
            "arc" -> 2.434f
            "antimatter", "swarm_drone" -> 2.40f // 80% piercing beam & interceptor drones
            "star_barrage" -> 2.55f
            "crawler" -> 2.596f
            "gun" -> GUN_RANGE_Z        // 95% MAXIMUM CURVED-ARC RANGE (2.85f)!
            else -> 2.10f
        }
    }

    // Layers gained together share a hit clock, but expire individually in application order.
    internal class FrostbiteBatch(var nextAt: Double, var count: Int, val duration: Double, val fromTrail: Boolean)

    internal class FrostbiteSchedule {
        val byHit = ArrayDeque<FrostbiteBatch>()
        val byAge = ArrayDeque<FrostbiteBatch>()
        var expiresAt = 0.0
        var trailStacks = 0

        fun add(now: Double, count: Int, duration: Float, fromTrail: Boolean) {
            val batch = FrostbiteBatch(now + 1.0, count, duration.toDouble(), fromTrail)
            if (byAge.isEmpty()) expiresAt = now + batch.duration
            byAge.addLast(batch)
            byHit.addLast(batch)
            if (fromTrail) trailStacks += count
        }
    }

    data class LiveEnemy(
        val id: Int,
        val spec: EnemySpec,
        var x: Float,
        var z: Float,
        var y: Float,
        var hp: Float,
        var maxHp: Float,
        var shield: Float,
        val maxShield: Float,
        var blocksLeft: Int,
        var freezeTimer: Float = 0f,
        var deepFreezeTimer: Float = 0f,
        var paralyzeTimer: Float = 0f,
        var stunTimer: Float = 0f,
        var slowTimer: Float = 0f,
        var burnTimer: Float = 0f,
        var burnDps: Float = 0f,
        var elecBurnTimer: Float = 0f,
        var elecBurnSnapshotHp: Float = 0f,  // 电百 uses maximum HP at first ignition.
        var thermoBurnTimer: Float = 0f,     // Non-refreshing percentage burn based on maximum health.
        var permanentBurn: Boolean = false,  // Napalm Lv.31: burn lasts until target death!
        var bleedTimer: Float = 0f,          // Base Defense Lv.81 meat-grinder bleed (60%/s × 12s)
        var bleedDps: Float = 0f,
        var vulnerableTimer: Float = 0f,     // Lv.72 / Swarm Drone Lv.18 / Crawler damage-taken amplification
        var vulnerablePct: Float = 0f,
        var brokenTimer: Float = 0f,         // Prismatic Fortune Mech「破损」: pierces absolute elemental immunity!
        var strippableDrStacks: Int = 0,     // Rule 10: Strippable Final DR (20% per stack)
        var noSplit: Boolean = false,        // Antimatter Lv.6: prevents split-on-death!
        var frostbiteStacks: Int = 0,
        var frostbiteTimer: Float = 0f,
        var grievousTimer: Float = 0f,
        var shockTimer: Float = 0f,
        var hitFlash: Float = 0f,
        var blinkTimer: Float = 0f,
        var attackCooldown: Float = 0.8f,
        var windupTimer: Float = 0f,         // Rule 10: Real Boss attack windup telegraph (0.53s-1.86s, interruptible by hard CC!)
        var bobPhase: Float = 0f,
        var burrowed: Boolean = false,
        var spawnAge: Float = 0f,
        var attackAnim: Float = 0f,
        var knockbackAnim: Float = 0f,
        var shieldRegenTimer: Float = 8.0f,
        var enraged: Boolean = false,
        var enrageTimer: Float = BOSS_ENRAGE_TIME_SEC,
        var instakillIcd: Float = 0f,
        var teleportIcd: Float = 0f,
        var lastHitSkill: String = "gun",
        var fearTimer: Float = 0f,
    ) {
        val isBoss: Boolean get() = spec.tier == EnemyTier.BOSS
        val isElite: Boolean get() = spec.tier == EnemyTier.ELITE
        val isFlying: Boolean get() = spec.layer == MoveLayer.FLYING && (spec.codexId != "N23" || y > .10f)
        internal var netSec = 0f
        internal var absoluteLockSec = 0f
        internal var sandSec = 0f
        internal var skinMarks = 0
        internal var coralStacks = 0
        internal var coralAftershock = 0f
        val aboveGround: Boolean get() = isFlying && netSec <= 0f
        val isDeepFrozen: Boolean get() = deepFreezeTimer > 0f
        val isFrozenAny: Boolean get() = isDeepFrozen || (!isCcImmune && freezeTimer > 0f)
        val isCcImmune: Boolean get() = enraged || spec.isFullCcImmune
        val isHardControlled: Boolean get() = absoluteLockSec > 0f || fearTimer > 0f || isFrozenAny || (!isCcImmune && (paralyzeTimer > 0f || stunTimer > 0f))

        fun healingMultiplier(): Float = when {
            hp <= 0f || revivingSec > 0f || sandSec > 0f -> 0f
            grievousTimer > 0f -> .5f
            else -> 1f
        }

        // Continuous healing integrates the wounded fraction of this frame, even
        // if a medic is iterated before its patient.
        internal var healingSeconds = 0f
        internal var blockedHealingSeconds = 0f
        internal var droneThorns = 0
        internal var evasionDownUntil = 0f
        internal var evasionDown = 0f
        internal var skinSlowUntil = 0f
        internal var skinSlow = 0f
        internal var dazedUntil = 0f
        internal var goldenBlindUntil = 0f
        internal var goldenRootUntil = 0f
        internal var festivalUntil = 0f
        internal var revealUntil = 0f
        internal var windSource = -1
        internal var bleedElapsed = 0.0
        internal var burnElapsed = 0.0
        internal var elecElapsed = 0.0
        internal var thermoReadyAt = 0f
        internal var thermoElapsed = 0.0
        // The named ignition is refreshed by thermo hits only, independently of the gem clock.
        internal var thermoIgnition = 0f
        internal var thermoIgnitionElapsed = 0.0
        internal var thermoBodyDamage = 0f
        internal var killedByThermoSpark = false
        internal var oilIgnition = 0f
        internal var oilIgnitionElapsed = 0.0
        internal var oilIgnitionDps = 0f
        internal var bladeWoundStacks = 0
        internal var bladeWoundTimer = 0f
        internal var windBurnTimer = 0f
        internal var windBurnElapsed = 0.0
        internal var oilElapsed = 0.0
        internal var statusFlashCooldown = 0f
        internal var oilSlowRemaining = 0f
        internal var beamSlowRemaining = 0f
        internal var orbConductsUntil = 0f
        internal var magmaBurnRemaining = 0f
        internal var magmaBurnElapsed = 0.0

        fun purgeOneDebuff() {
            when {
                burnTimer > 0f || permanentBurn || elecBurnTimer > 0f || thermoBurnTimer > 0f || windBurnTimer > 0f -> {
                    permanentBurn = false
                    burnTimer = 0f
                    burnDps = 0f
                    elecBurnTimer = 0f
                    elecBurnSnapshotHp = 0f
                    thermoBurnTimer = 0f
                    burnElapsed = 0.0
                    elecElapsed = 0.0
                    thermoElapsed = 0.0
                    thermoIgnition = 0f
                    thermoIgnitionElapsed = 0.0
                    oilIgnition = 0f
                    oilIgnitionElapsed = 0.0
                    oilIgnitionDps = 0f
                    windBurnTimer = 0f
                    windBurnElapsed = 0.0
                    oilElapsed = 0.0
                    magmaBurnRemaining = 0f
                    magmaBurnElapsed = 0.0
                }
                bleedTimer > 0f -> {
                    bleedTimer = 0f
                    bleedDps = 0f
                    bleedElapsed = 0.0
                }
                slowTimer > 0f -> {
                    slowTimer = 0f
                    oilSlowRemaining = 0f
                    beamSlowRemaining = 0f
                }
                grievousTimer > 0f -> {
                    grievousTimer = 0f
                    bladeWoundStacks = 0
                    bladeWoundTimer = 0f
                }
                freezeTimer > 0f -> freezeTimer = 0f
            }
        }
        // State stays with the live unit, independent of the shared roster record.
        internal var channel = 0f
        internal var phaseStep = 0
        internal var phaseArmor = if (spec.codexId == "N16" || spec.codexId == "E07") 1f else 0f
        internal var revivingSec = 0f
        internal var killedByOrbField = false
        internal var abilityCd = 3.5f
        internal var dashSec = 0f
        internal var pauseSec = 0f
        internal var hasteSec = 0f
        internal var coverSec = 0f
        internal var attackCount = 0
        // Preserve the scheduled wave even after delays, control or revival.
        internal var sourceWave = 1
        internal var attackScale = 1f
        internal var rewardEligible = true
        internal var auxiliary = false
        internal var objectRole = ChildRole.MINION
        internal var lifetime = 0f
        internal var alphaSplit = false
        internal var homeX = x
        internal var markX = x
        internal var healedByMedic = false
        internal var frostExposure = 0.0
        internal var frostTrailSlow = false
        internal var frostbiteClock = 0.0
        // Retain the Float views for rendering and combat formulas. All mutations share
        // the same rounding errors, so even alternating small hits and heals accumulate.
        private var hpRemainder = 0.0
        private var shieldRemainder = 0.0
        private var maxHpRemainder = 0.0
        internal var preciseHp: Double
            get() = hp - hpRemainder
            set(value) {
                hp = value.toFloat()
                hpRemainder = hp - value
            }
        internal var preciseShield: Double
            get() = shield - shieldRemainder
            set(value) {
                shield = value.toFloat()
                shieldRemainder = shield - value
            }
        internal val preciseMaxHp: Double get() = maxHp - maxHpRemainder
        internal val missingHp: Float get() = (preciseMaxHp - preciseHp).coerceAtLeast(0.0).toFloat()

        internal fun healHp(amount: Float) {
            if (hp > 0f && amount > 0f) preciseHp = minOf(preciseMaxHp, preciseHp + amount)
        }

        internal fun restoreShield(amount: Float) {
            preciseShield = minOf(maxShield.toDouble(), preciseShield + amount)
        }

        internal fun loseShield(amount: Float) {
            preciseShield = maxOf(0.0, preciseShield - amount)
        }

        internal fun reduceMaxHp(amount: Double, subtractHp: Boolean): Double {
            val ceiling = preciseMaxHp
            val loss = minOf(amount, (ceiling - 1.0).coerceAtLeast(0.0))
            if (loss <= 0.0) return 0.0
            val remaining = ceiling - loss
            maxHp = remaining.toFloat()
            maxHpRemainder = maxHp - remaining
            preciseHp = if (subtractHp) preciseHp - loss else minOf(preciseHp, remaining)
            return loss
        }

        private var frostbiteBatches: FrostbiteSchedule? = null
        val hasNonTrailFrostbite: Boolean get() = frostbiteStacks > (frostbiteBatches?.trailStacks ?: 0)
        internal fun frostbiteSchedule(): FrostbiteSchedule {
            return frostbiteBatches ?: FrostbiteSchedule().also {
                if (frostbiteStacks > 0) it.add(frostbiteClock, frostbiteStacks, frostbiteTimer, false)
                frostbiteBatches = it
            }
        }
        val hitRadius: Float get() = radiusFor(spec.tier)
        // The forward edge touches the line. Keep the center of the body outside the wall.
        val wallStopZ: Float get() = maxOf(WALL_CONTACT_Z + hitRadius, spec.rangedStopZ)
        val attacksAtRange: Boolean get() = spec.rangedStopZ > WALL_CONTACT_Z + hitRadius
    }

    /** Rendering only. Gameplay retains its lane, collision, timing and damage coordinates. */
    enum class ShotEmitter { PLAYER, ALLY, LEFT, RIGHT }

    data class ShotLaunch(
        val emitter: ShotEmitter,
        val x: Float, val z: Float,
        val distanceToEdge: Float,
    )

    // One bracer roll per cast. A travelling effect and its children retain that roll
    // even when another cast is released before the first one reaches its target.
    open class CastEffect {
        internal var bypassReduction: Boolean? = null
    }

    private var castBypass: Boolean? = null

    private fun rollBypass() = bonuses.ignoreSoftDr > 0f && rng.nextFloat() < bonuses.ignoreSoftDr

    private inline fun <T> release(action: () -> T): T {
        val previous = castBypass
        castBypass = rollBypass()
        return try { action() } finally { castBypass = previous }
    }

    private fun <T : CastEffect> MutableList<T>.emitCast(item: T) {
        item.bypassReduction = castBypass ?: rollBypass()
        add(item)
    }

    data class LiveBullet(
        val id: Int,
        var x: Float,
        var z: Float,
        var y: Float,
        var vx: Float,
        var vz: Float,
        var vy: Float = 0f,
        val damage: Float,
        val element: ElementType,
        val colorHex: Long,
        var pierceLeft: Int,
        val canSplit: Boolean,
        val splitQuad: Boolean = false,
        val explosive: Boolean = false,
        val splitExplosive: Boolean = false,
        var wallBounceLeft: Int = 0,
        val visualScale: Float = 1f,
        val sourceSkill: String,
        var life: Float,
        val hitWidth: Float = 0.045f,
        val aoeRadius: Float = 0f,
        val isSuper: Boolean = false,
        val skillMul: Float = 1f,
        val skillMetaLv: Int = 1,
        var spawnedComboPool: Boolean = false,
        var reboundLeft: Int = 0,            // Cryo Lv.22 edge rebound (原路折返!)
        val isMagStorm: Boolean = false,     // Gun 子弹磁暴 (mutex with 子弹爆炸!)
        val isSplitChild: Boolean = false,
        val hitIds: MutableSet<Int> = mutableSetOf(),
        val launch: ShotLaunch? = null,
        val fragment: Boolean = false,
        val neutralFragment: Boolean = false,
        val cryoConeFragment: Boolean = false,
        var lastCryoX: Float = Float.NaN,
        var lastCryoZ: Float = Float.NaN,
        var scatteredOnce: Boolean = false,
        val chronoPush: Boolean = false,
        // A fragment's explosive rounds scale with the original projectile, not its split bonus.
        val primaryGunDamage: Float = damage,
        val gunIceShard: Boolean = false,
    ) : CastEffect() {
        internal var iceCircleIn = .5
        internal var sawSpin = 0f
    }

    data class WallHitFlags(
        val isRanged: Boolean = false,
        val isMelee: Boolean = true,
        val bypassImmunity: Boolean = false,
        val bypassDefense: Boolean = false,
        val bypassAllBlock: Boolean = false,
        val shieldMultiplier: Float = 1.0f,
    )

    enum class WallHitOutcome {
        REFLECTED, INVINCIBLE, ZERO_PROC, BLOCKED_IMMUNITY, ABSORBED_SHIELD, HP_DAMAGED, LETHAL_SAVED, NO_HIT, MITIGATED,
    }

    data class LiveCrawler(
        val id: Int,
        var x: Float,
        var z: Float,
        val speed: Float,
        val damagePerSec: Float,
        val leavesFire: Boolean,
        var fireTrailTick: Float = 0f,
    ) : CastEffect() {
        internal var skinVariant = 0
        internal var sprayIn = .65f
        internal var departureIn = 0f
        internal var barrageIn = .75f
        internal var hasImpacted = false
        internal var stunTrials: MutableSet<Int>? = null
        internal var contacts: MutableSet<Int>? = null
    }

    data class LivePool(
        val id: Int,
        var x: Float,
        var z: Float,
        val radius: Float,
        val kind: PoolKind,
        var life: Float,
        val maxLife: Float,
        val dps: Float,
        val hitsFlying: Boolean = false,
        var vx: Float = 0f,
        var vz: Float = 0f,
        var roamPhase: Float = 0f,
        // On-hit cryo fields are unenhanced. Flight coverage does not determine their source.
        val nativeZeroField: Boolean = false,
        var firstFieldPulse: Boolean = false,
        val nativeNapalm: Boolean = false,
        val ignitionDps: Float = 0f,
        val barrageBurn: Boolean = false,
        val thermoPool: Boolean = false,
        // Active and combo eyes use the same reduced baseline. Bonuses are relative to that baseline.
        val pullScale: Float = StarportSkillData.SINGULARITY_PULL_SCALE,
        var gemPulseIn: Float = 0f,
        var windLifeAdded: Float = 0f,
        var windRingIn: Float = 5f,
        var windSeen: MutableSet<Int>? = null,
        val nativeWind: Boolean = false,
        val frostVortex: Boolean = false,
        val finalEye: Boolean = false,
        val crawlerTar: Boolean = false,
        var thunderIn: Float = .5f,
    ) : CastEffect()

    enum class PoolKind { FIRE, ICE, VORTEX }

    enum class BulletPath(val badgeLabel: String) {
        NONE(""),
        SPLIT("✦ 破片散射"),
        FIRE("🔥 赤炎焚烧"),
        ICE("❄ 霜凝寒冰"),
        ELECTRIC("⚡ 雷弧脉冲"),
    }

    data class LiveEffect(
        val id: Int,
        val kind: EffectKind,
        var x: Float,
        var z: Float,
        var x2: Float = 0f,
        var z2: Float = 0f,
        var radius: Float = 0.18f,
        val colorHex: Long,
        var life: Float,
        val maxLife: Float,
        val emitter: ShotEmitter? = null,
        val warning: Boolean = false,
    )

    enum class EffectKind { BOOM, BEAM, LIGHTNING, SKY_LASER, WIND_BLADE, DRONE_STRIKE, METEOR, PING, MISSILE_ARC, SHOCKWAVE }

    enum class VfxKind {
        MUZZLE, HIT, CRIT_HIT, SHIELD_HIT, DEATH, SPAWN,
        EXPLOSION, LIGHTNING, ICE_SHATTER, WALL_HIT, LEVEL_UP,
        MERC_SHOT, MECH_LAND, MECH_SHOT, BURROW_EMERGE,
        RELOAD, LASER, WIND, CRAWLER_DEPLOY, BOSS_WARN, GEM_TELEPORT, GEM_EXECUTE, GEM_CAPPED,
        PERCENT_DAMAGE,
    }

    enum class DamageStyle { STANDARD, PERCENT, EXECUTION }

    data class VfxEvent(
        val kind: VfxKind,
        val x: Float,
        val z: Float,
        val y: Float = 0.05f,
        val colorHex: Long = 0xFFF2A93B,
        val scale: Float = 1f,
        val x2: Float = 0f,
        val z2: Float = 0f,
        val damage: Long = 0L,
        val emitter: ShotEmitter? = null,
        val damageStyle: DamageStyle = if (kind == VfxKind.PERCENT_DAMAGE) DamageStyle.PERCENT else DamageStyle.STANDARD,
    )

    // A cast creates one flight of drones. Only successful primary hits feed its counter.
    class DroneFlight { var hits = 0 }

    data class LiveDrone(
        val id: Int,
        var x: Float,
        var z: Float,
        var angle: Float,
        var life: Float,
        var fireCd: Float = 0.25f,
        val damageMultiplier: Float = 1f,
        val isSecondary: Boolean = false,
        val flight: DroneFlight = DroneFlight(),
        var bounceBonus: Float = 0f,
        var sawIn: Float = .3f,
        val pineapple: Boolean = false,
        val hitScale: Float = 1f,
        var target: LiveEnemy? = null,
    ) : CastEffect() {
        internal var hovering = false
        internal var searched = target != null
        internal var bladeIn = .65f
        internal var bounces = 0
    }

    data class LiveOrb(
        val id: Int,
        var x: Float,
        var z: Float,
        var targetId: Int,
        var jumpsLeft: Int,
        val damage: Float,
        var life: Float,
        var jumpsDone: Int = 0,
        val isSecondary: Boolean = false,
        val fromArc: Boolean = false,
    ) : CastEffect() {
        var lastTargetId = -1
        var pathHits: MutableSet<Int>? = null
        // Gem and skin children are plain. Perpetual copies retain the parent's bounce effects.
        var entrySplit = false
    }

    private class OrbField(val x: Float, val z: Float, var life: Float, val damagePerSecond: Float) : CastEffect() {
        var elapsed = 0f
    }

    private class LaserLock(val visual: LiveEffect, var target: LiveEnemy, val damage: Float) : CastEffect() {
        var arcDamage = 0f
        var arcIn = .25f
        var weakpoint = false
        var maxHpAtLock = target.maxHp
        var earnedSeconds = 0f
        var repeatIn = LASER_BASE_SECONDS
        var bonusHits = 0
        var bonusPaid = 0
        var bonusAge = 0f
    }

    /** Physical 3D golden supply pod dropped on the MR tabletop when an Elite or Boss dies! */
    data class LiveSupplyPod(
        val id: Int,
        val x: Float,
        val z: Float,
        var dropAge: Float = 0f,
        var autoOpenTimer: Float = 6.5f,
        val rewardCount: Int = 1,
        val sourceLabel: String = "精英空投舱",
    )

    private var rng = Random(seed)
    // Only spacing retries use this stream. Crowded bursts must not re-roll later combat procs.
    private var spacingRng = Random(seed xor 0x47415445L)
    private var draftRng = Random(seed xor 0x5A5A5A5AL)
    private var nextId = 1

    var running = false; private set
    var isCoop = false; private set
    var paused = false; private set
    var speedMultiplier = 1
    var elapsedSec = 0f; private set
    private var siegeEnabled = false
    private var siegeClock = 0.0
    private var nextSiegeAt = SIEGE_START_SEC
    val siegeSecondsLeft: Int? get() = if (!siegeEnabled) null
        else ceil(SIEGE_START_SEC - siegeClock - .0001).toInt().coerceAtLeast(0)

    var stage: StageSpec = StarportCatalog.stageMap.getValue(7); private set
    var bonuses: CombatBonuses = CombatBonuses(); private set
    var skillLevels: Map<String, Int> = emptyMap(); private set
    var commanderLevel = 1; private set
    var modeConfig: BattleModeConfig = BattleModeConfig(); private set

    private var windGemContacts = 0
    private var cmdShotCounter = 0
    internal val skinGroupA = SkinGroupA(this)
    internal fun skinEffectId(): Int = nextId++
    internal fun skinRoll(): Float = rng.nextFloat()
    internal fun emitSkinShot(shot: LiveBullet) = bullets.emitCast(shot)
    internal fun emitSkinVehicle(vehicle: LiveCrawler) = crawlers.emitCast(vehicle)
    internal fun emitSkinField(field: LivePool) = pools.emitCast(field)
    internal val fieldSkins = FieldSkinEffects(this)
    internal var percentTrial = PercentTrial.LIVE
    /** Optional headless replay counters. No allocations or saved state in normal play. */
    internal interface BossProbe {
        fun spawn(e: LiveEnemy, time: Float)
        fun burn(e: LiveEnemy, source: String, amount: Float, portion: Float)
        fun death(e: LiveEnemy, time: Float)
    }
    internal var bossProbe: BossProbe? = null
    private val skinCastCounts = mutableMapOf<String, Int>()
    private var expeditionSkins = emptyMap<String, List<StarportExpeditionCatalog.Theme>>()
    private var coral: CoralMarks? = null
    private val expeditionLastUse = mutableMapOf<String, Float>()
    private var expeditionSalvos = 0
    private val skinHitCounts = mutableMapOf<String, Int>()
    val skillEntries = mutableSetOf<String>()
    val takenEntryIds = mutableSetOf<String>()
    val grantedCoreEntries = mutableListOf<String>()
    private var wallHpLossAccCrawler = 0f
    private var wallHpLossAccCrawler20 = 0f
    private var wallHpLossAccBarrage = 0f
    private var bonusCritForNextCall = 0f
    var teleportProcs = 0; private set
    var instakillProcs = 0; private set
    var instakillFinishes = 0; private set
    private var nextTeleportNotice = 0f
    private var nextExecutionNotice = 0f
    private var nextCappedNotice = 0f
    private var nextPercentNotice = 0f
    private val coreEntrySkillDmgMul = mutableMapOf<String, Float>()
    private val coreEntrySkillCdMul = mutableMapOf<String, Float>()
    private val coreEntrySkillRadiusMul = mutableMapOf<String, Float>()
    private val coreEntrySkillExtraCount = mutableMapOf<String, Int>()
    private val coreEntrySkillExtraPierce = mutableMapOf<String, Int>()
    private val coreEntrySkillDurBonus = mutableMapOf<String, Float>()
    private val coreEntrySkillKbMul = mutableMapOf<String, Float>()
    private var repulsor60Used = false
    private var repulsor30Used = false
    private var critHealCd = 0f
    private var meatGrinderCd = 0f
    private var openingMineArmed = false
    private var phosphorusTickCd = 2.0f
    private var phosphorusBlastCd = 4.0f
    private var lastBoomX = -99f
    private var lastBoomZ = -99f
    private var lastBoomTime = -99f

    /** Panel ATK (used for general skills & non-gun formulas). */
    internal fun effectiveAtk(): Float =
        bonuses.atkFlat * (1f + bonuses.atkPct + modeConfig.mazeRelicAtkBonus)

    /** Physical attack applies only before bullet conversion. */
    fun effectiveGunAtk(): Float =
        bonuses.gunAttack(modeConfig.mazeRelicAtkBonus, gunElement)

    /** Active physical skills share the physical attack bonus with ordinary bullets. */
    fun effectiveSkillAtk(element: ElementType): Float =
        (bonuses.atkFlat + if (element == ElementType.PHYSICAL) bonuses.physicalSkillAtkFlat else 0) *
            (1f + bonuses.atkPct + modeConfig.mazeRelicAtkBonus)

    var wave = 1; private set
    var maxWaves = FIXED_CAMPAIGN_WAVES; private set
    private var waveQueue = ArrayDeque<String>()
    var waveTotalSpawn = 3; private set
    var waveSpawned = 0; private set
    var totalRunMonsters = GLOBAL_RUN_MONSTERS; private set
    var totalSpawnedMonsters = 0; private set
    private var spawnCooldown = 0f
    private var nextWaveAtSec = 0f
    private var clearFieldSec = 0f
    var eliteSpawnedThisRun = false; private set
    var bossSpawnedThisRun = false; private set
    val encounteredEnemyIds = linkedSetOf<String>()
    private var campaignHp = CampaignHp.STANDARD
    private var breachPressure = 1f
    private var sustainedFire = 1
    private var wavePlan = emptyList<List<String>>()
    // Cursor follows the FIFO plan, independently of the director's advancing wave clock.
    private var deploymentWave = 1
    private var deploymentWaveRemaining = 0
    private var eventPlan = emptyList<CampaignWaves.Event>()
    private var nextEventIndex = 0
    private var lastAcidX = Float.NaN
    private val mainRoute get() = modeConfig.mode == SortieMode.CAMPAIGN || modeConfig.mode == SortieMode.ELITE
    private val soloCampaign get() = !isCoop && modeConfig.mode == SortieMode.CAMPAIGN
    private val clearWaveDelay get() = if (soloCampaign) CLEAR_WAVE_DELAY_SEC else OTHER_CLEAR_WAVE_DELAY_SEC
    private val teachingRoute get() = soloCampaign && stage.id == 5
    private val activeLimit get() = when {
        // Portal cadence controls solo campaign spawns, including reinforcements and stage 5.
        // The scene reduces visual work independently of the simulation.
        soloCampaign -> Int.MAX_VALUE
        isCoop -> MAX_ACTIVE_COOP
        else -> MAX_ACTIVE_SOLO
    }
    private var nextEndlessEliteSec = ELITE_SPAWN_TIME_SEC
    private var nextEndlessBossSec = BOSS_SPAWN_TIME_SEC

    var hp = 5200f; private set
    var maxHp = 5200f; private set
    var shieldHp = 0f; private set
    var guaranteedShieldHp = 0f; private set  // Rule 11: 保底护盾 (absorbed strictly AFTER normal shieldHp!)
    var wallInvincibleTimer = 0f; private set // Step 2: whole-wall invincibility window
    var wallBlockStacks = 0; private set      // Step 4: extra block stacks (e.g. 桂月垂光)
    var wallBlocksLeft = 0; private set
    var wallBlocks70Left = 0; private set     // 5 non-boots slots (70% ATK counter!)
    var wallBlocks60Left = 0; private set     // Boots slot (60% ATK counter!)
    private var wallLethalSaveUsed = false
    private var wallLowHpInvulnUsed = false
    private var blockCounterRates = FloatArray(0)
    var infiniteFirepowerTimer = 0f; private set // Rule 6: Pants 无限火力 (120 shots -> 7s 2× fire rate & zero ammo drain!)
    var allyHp = 5200f; private set
    var allyMaxHp = 5200f; private set
    var allyAiTakeover = false
    var allyReconnectSec = 54f

    var level = 1; private set
    var xp = 0f; private set
    var xpNeed = 54f; private set
    var kills = 0; private set
    var mechCharge = if (BuildConfig.OFFLINE_ONLY) 0f else 45f; private set
    var mechActiveSec = 0f; private set
    private var mechFireCd = 0f
    private val mechEnabled: Boolean get() = !BuildConfig.OFFLINE_ONLY

    // Commander Hero holding Sci-Fi Pulse Railgun Rifle + Mercs + Mech animation state (read by 3D ECS every frame!)
    var commanderAimYaw = 0f; private set     // Radians, 0 = straight downrange (+z)
    var commanderRecoil = 0f; private set     // 0..1 kickback impulse
    var muzzleFlash = 0f; private set         // 0..1 glowing barrel flash
    var allyAimYaw = 0f; private set
    var allyRecoil = 0f; private set
    var mercLeftAimYaw = 0f; private set
    var mercLeftRecoil = 0f; private set
    var mercRightAimYaw = 0f; private set
    var mercRightRecoil = 0f; private set
    var mechAimYaw = 0f; private set
    var mechRecoil = 0f; private set
    var mechDropAge = 1f; private set
    var wallHitFlash = 0f; private set
    var wallHitX = 0f; private set
    private var wallImpactStart = Float.NEGATIVE_INFINITY
    private var wallImpactTime = Float.NEGATIVE_INFINITY
    private var impactHpLoss = 0f
    private var impactShieldLoss = 0f
    private var impactBlocks = 0
    private var impactProtection = ""
    private val remainingImmunities get() = wallBlocksLeft + wallBlockStacks
    var commanderPulse = 0f; private set
    var tableShake = 0f; private set
    private var mercLeftAttackCd = 1.1f

    // In-run upgrades (Authentic BangBang Survivor: 1 Gun [30-rd mag + reload + max 3×3 in-run / 3×4 w/ gem] + 4 Active Slots!)
    var gunVolley = 1; private set
    var gunBurst = 1; private set
    var gunBurstDraftPicks = 0; private set
    var gunVolleyDraftPicks = 0; private set
    var gunPierce = 1; private set
    var gunMagCapacity = BASE_GUN_MAGAZINE; private set
    var gunAmmo = BASE_GUN_MAGAZINE; private set
    var gunReloadLeft = 0f; private set
    var gunIdleNoTargetSec = 0f; private set
    var gunReloadDuration = BASE_GUN_RELOAD_SEC; private set
    var gunDmgTier = 0; private set
    var gunRapidFireTier = 0; private set
    var gunSplit = false; private set
    var gunSplitQuad = false; private set
    var gunExplosive = false; private set
    internal val gunExplosionDamageMul: Float
        get() = if ("gun_explosive_dmg" in takenEntryIds) 1f + StarportSkillData.entryById.getValue("gun_explosive_dmg").dmgAdd else 1f
    internal val gunExplosionRadiusMul: Float
        get() = ((coreEntrySkillRadiusMul["gun"] ?: 1f) +
            if ("gun_explosive_area" in takenEntryIds) StarportSkillData.entryById.getValue("gun_explosive_area").radiusAdd else 0f
        ).coerceIn(1f, 2f)
    var gunMagStorm = false; private set       // 子弹磁暴 (MUTEX with 子弹爆炸!)
    var gunSplitExplosive = false; private set
    var gunSplitDmgBoost = false; private set  // 分裂子弹增伤 (+100% split child)
    var gunAllDmgBoost = false; private set    // 全子弹增幅 (+100% main + split)
    var evoIceShards = false; private set      // 分裂冰片 (ice gun vs frozen -> 4 ice shards!)
    var gunRicochet = 0; private set
    var gunElement = ElementType.PHYSICAL; private set
    var gunBulletPath = BulletPath.NONE; private set
    var gunElementTier = 0; private set
    var gunDmgMul = 1.0f; private set          // In-run Zone B additive gun bonus (starts at 1.0 -> delta = gunDmgMul - 1.0!)
    var thermoBurst = false; private set
    var crawlerCombo = false; private set
    private var oilSlowBonus = 0f
    private var crawlerKillReduction = 0f
    // Hold the second wave outside the live projectile list until battle time reaches it.
    private data class CryoRepeat(val due: Float, val shot: LiveBullet)
    // Several cones and a bonus cast can have the same deadline. A single FIFO
    // per projectile would block other cones behind the first cone's last echo.
    private val skillAim = SkillTargeting(this)
    private val rainAim = SkillTargeting(this)
    private val bombardments = mutableListOf<BarrageRain>()
    private val droneAim = SkillTargeting(this)
    private var droneRecheckIn = 0f
    private var bladeWaveContacts = 0
    private val cryoRepeats = java.util.PriorityQueue(compareBy<CryoRepeat>({ it.due }, { it.shot.id }))
    private var burstShotsLeft = 0
    private var burstShotTimer = 0f
    // Keep the first shot's line even after the target moves, dies or is teleported.
    private class VolleyLine(
        val launch: ShotLaunch, val vx: Float, val vy: Float, val vz: Float,
        val aimX: Float, val aimZ: Float, val yaw: Float,
    )
    private lateinit var burstLine: VolleyLine
    val activeSkills = mutableListOf<String>()
    val skillRunTier = mutableMapOf<String, Int>()
    val cardStacks = mutableMapOf<String, Int>()
    val selectedAffixes = mutableListOf<String>()
    val dpsMap = linkedMapOf<String, Float>()
    // Retain the sub-Float part when a long battle reaches quadrillions of total damage.
    private class DamageRemainder(var value: Double = 0.0)
    private val damageRemainders = mutableMapOf<String, DamageRemainder>()

    private fun recordDamage(source: String, amount: Double) {
        val remainder = damageRemainders.getOrPut(source) { DamageRemainder() }
        val total = (dpsMap[source] ?: 0f) + (amount + remainder.value)
        val displayed = total.toFloat()
        remainder.value = total - displayed
        dpsMap[source] = displayed
    }
    val cooldowns = mutableMapOf<String, Float>()
    private var allyGunCd = 0f
    internal val classicWalls = ClassicWalls(this)
    internal val advancedWalls = AdvancedWalls(this)
    internal val prismWalls = PrismaticWalls(this)
    internal val engineer = EngineerRepair(this)
    internal val chronoMercenary = ChronoMercenary(this)

    // Only the generic gem affixes affect walls. Gear, skill tiers and specific skill gems don't.
    internal fun wallCooldown(baseSeconds: Double) =
        baseSeconds * (1.0 - bonuses.wallGemCdReduction.coerceIn(0f, .50f))

    fun wallCooldownHud(): List<WallCooldownHud> {
        val slots = bonuses.activeWallStars?.keys ?: listOf(bonuses.wallSkinId)
        return slots.mapNotNull { id ->
            classicWalls.cooldownHud(id) ?: advancedWalls.cooldownHud(id) ?: prismWalls.cooldownHud(id)
        }
    }
    private var mercRightCd = 2.5f
    private var wallRepairCd = 5f

    // Priority target reticle on tabletop (optional tap-to-aim in real MR)
    var aimBeaconX: Float? = null; private set
    var aimBeaconZ: Float? = null; private set
    private var aimBeaconLife = 0f

    // Overlays
    var overlay = BattleOverlay.NONE; private set
    var draftOptions = listOf<DraftOption>(); private set
    var draftPicksLeft = 0; private set
    var hoverDraftIndex = 1
    var freeRefreshLeft = 2; private set
    private var draftOpenedCount = 0
    var coopDraftTimer = 10f; private set
    var airdropRewards = listOf<DraftOption>(); private set
    var airdropPodActive = false; private set
    var activeSupplyPod: LiveSupplyPod? = null; private set
    var lastResult: BattleResultSummary? = null; private set
    var trainingSettlement = false; private set

    // Live ECS-readable entity collections
    val enemies = mutableListOf<LiveEnemy>()
    val bullets = mutableListOf<LiveBullet>()
    val crawlers = mutableListOf<LiveCrawler>()
    val pools = mutableListOf<LivePool>()
    internal val frostTrails = mutableListOf<FrostTrail>()
    val effects = mutableListOf<LiveEffect>()
    val drones = mutableListOf<LiveDrone>()
    val orbs = mutableListOf<LiveOrb>()
    private val orbFields = mutableListOf<OrbField>()
    private val laserLocks = mutableListOf<LaserLock>()
    private class ArcGrid(val x: Float, val z: Float, val radius: Float, val damage: Float, var ticks: Int) : CastEffect() {
        var untilTick = .5f
    }
    private class BeamFlash(val origin: Float, val range: Float, val damage: Float) : CastEffect() {
        var untilShot = .2f
        var remaining = 3
    }
    private val arcGrids = mutableListOf<ArcGrid>()
    private val beamFlashes = mutableListOf<BeamFlash>()
    private var resolvingOrbSpark = false
    val pendingVfx = mutableListOf<VfxEvent>()

    // The table binds this only for its own step. Offline simulations do no rendering work.
    internal fun interface SkillContactSink {
        fun contact(enemy: LiveEnemy, sourceSkill: String, critical: Boolean)
    }
    internal var skillContactSink: SkillContactSink? = null

    private fun emitVfx(ev: VfxEvent) {
        if (pendingVfx.size < MAX_PENDING_VFX) {
            pendingVfx.add(ev)
            return
        }
        // If an area hit fills the frame, displace one ordinary spark, never a gem/major notice.
        when (ev.kind) {
            VfxKind.GEM_TELEPORT, VfxKind.GEM_EXECUTE, VfxKind.GEM_CAPPED, VfxKind.PERCENT_DAMAGE,
            VfxKind.LEVEL_UP, VfxKind.BOSS_WARN -> Unit
            else -> return
        }
        val i = pendingVfx.indexOfLast {
            it.damageStyle == DamageStyle.STANDARD && when (it.kind) {
                VfxKind.HIT, VfxKind.CRIT_HIT, VfxKind.SHIELD_HIT -> true
                VfxKind.SPAWN, VfxKind.DEATH -> it.scale <= 1f
                else -> false
            }
        }
        if (i >= 0) pendingVfx[i] = ev
    }

    // Continuous fields can affect dozens of targets on each frame. Sample the actual
    // resolved amount for display only, without adding another impact or sound.
    private fun showPercentDamage(e: LiveEnemy, amount: Double) {
        if (amount < .5 || elapsedSec < nextPercentNotice) return
        nextPercentNotice = elapsedSec + .12f
        emitVfx(VfxEvent(VfxKind.PERCENT_DAMAGE, e.x, e.z, y = e.y + .08f, damage = amount.roundToLong()))
    }

    /** Rule 12 MR 90Hz: Coalesce dense explosion VFX within 0.10s & 0.18 logical units while keeping 100% damage math! */
    internal fun emitCoalescedBoom(x: Float, z: Float, radius: Float, colorHex: Long, life: Float, vfxScale: Float = 1.25f) {
        if (elapsedSec - lastBoomTime >= 0.10f || hypot(x - lastBoomX, z - lastBoomZ) >= 0.18f) {
            lastBoomX = x
            lastBoomZ = z
            lastBoomTime = elapsedSec
            effects.add(LiveEffect(nextId++, EffectKind.BOOM, x, z, radius = radius, colorHex = colorHex, life = life, maxLife = life))
            emitVfx(VfxEvent(VfxKind.EXPLOSION, x, z, colorHex = colorHex, scale = vfxScale))
        }
    }

    /** Public helper for wall invincibility windows (Step 2 of 7-step wall resolution). */
    fun grantWallInvincibility(seconds: Float) {
        wallInvincibleTimer = maxOf(wallInvincibleTimer, seconds.coerceAtLeast(0f))
    }

    /** Public helper for extra wall block stacks (Step 4 of 7-step wall resolution). */
    fun grantWallBlockStacks(stacks: Int) {
        wallBlockStacks = (wallBlockStacks + stacks).coerceAtLeast(0)
    }

    /**
     * Rule 3 exact Gun Base Direct Damage (before distance 1.1/1.0/0.9, monster DR, and crit):
     * BaseATK = PanelATK + GunATK + physical attack for physical bullets only
     * Coeff   = 0.24 (primary) / 40% of primary before fragment upgrades
     * Zone A  = 1 + gunResearchBonus + gunCollectionDmgBonus
     * Zone B  = 1 + (ordinary gun + physical, or converted element) + coreStarDmgBonus + inRunGunBonus
     */
    fun computeGunShotBaseDamage(isSplitChild: Boolean = false): Float {
        return bonuses.gunShotBase(
            effectiveGunAtk(), skillLevels["gun"] ?: 0, gunElement, isSplitChild,
            gunSplitDmgBoost, gunDmgMul, gunAllDmgBoost,
        )
    }

    /** Rule 9 exact Mech Chip Set multiplier (ALL 16 standard Mech Chip Sets from final_unified.json -> chips!). */
    fun computeMechChipMultiplier(e: LiveEnemy): Float {
        val missingRatio = (1f - e.hp / e.maxHp.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val lowHpBonus = floor(missingRatio / 0.05f) * 0.01f // +1% per 5% missing HP!
        val wallLostRatio = (1f - hp / maxHp.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val mechElapsed = (20f - mechActiveSec).coerceIn(0f, 20f)
        var statusCount = 0
        if (e.isFrozenAny) statusCount++
        if (e.paralyzeTimer > 0f) statusCount++
        if (e.stunTimer > 0f) statusCount++
        if (e.fearTimer > 0f) statusCount++
        if (e.slowTimer > 0f || e.frostTrailSlow) statusCount++
        if (e.burnTimer > 0f || e.elecBurnTimer > 0f || e.thermoBurnTimer > 0f || e.windBurnTimer > 0f) statusCount++
        if (e.shockTimer > 0f) statusCount++
        if (e.frostbiteStacks > 0) statusCount++
        if (e.grievousTimer > 0f) statusCount++
        if (e.bleedTimer > 0f) statusCount++
        if (e.vulnerableTimer > 0f || e.coralStacks > 0 || e.coralAftershock > 0f) statusCount++
        return when (bonuses.equippedChipSet) {
            "chip_status" -> 1f + minOf(statusCount * 0.03f, 0.12f) + lowHpBonus
            "chip_momentum" -> 1f + (if (e.hp > e.maxHp * 0.70f) 0.20f else 0f) + lowHpBonus
            "chip_nirvana" -> 1f + (if (level >= 12) 0.40f else 0f)
            "chip_pyro" -> 1f + ((skillRunTier["thermo"] ?: 0) / 2) * 0.08f
            "chip_frost" -> 1f + floor(wallLostRatio / 0.10f) * 0.02f + ((skillRunTier["cryo"] ?: 0) / 2) * 0.08f
            "chip_lightning" -> 1f + ((skillRunTier["arc"] ?: 0) / 2) * 0.08f
            "chip_armor" -> 1f + minOf(skinCastCounts.values.sum() * 0.05f, 1.00f) + ((skillRunTier["crawler"] ?: 0) / 2) * 0.08f
            "chip_focus" -> 1f + minOf(floor(mechElapsed / 3f) * 0.03f, 0.20f) + ((skillRunTier["antimatter"] ?: 0) / 2) * 0.08f
            "chip_converge" -> 1f + minOf((kills / 15) * 0.01f, 0.60f) + (skillRunTier["orbital_laser"] ?: 0) * 0.05f
            "chip_bombard" -> 1f + lowHpBonus + (skillRunTier["star_barrage"] ?: 0) * 0.05f
            "chip_blizzard" -> 1f + minOf(e.frostbiteStacks * 0.01f, 0.20f) + (skillRunTier["zero_field"] ?: 0) * 0.05f
            "chip_windpress" -> 1f + (skillRunTier["singularity"] ?: 0) * 0.05f
            "chip_windblade" -> 1f + ((skillRunTier["vibro_blade"] ?: 0) / 2) * 0.08f
            "chip_blade" -> 1f + minOf(floor(mechElapsed) * 0.01f, 0.20f) + (skillRunTier["swarm_drone"] ?: 0) * 0.05f
            "chip_inferno" -> 1f + (skillRunTier["napalm"] ?: 0) * 0.05f
            "chip_current" -> 1f + (skillRunTier["quantum_orb"] ?: 0) * 0.05f
            else -> 1f
        }
    }

    var onBattleFinished: ((BattleResultSummary) -> Unit)? = null
    var onFeedbackEvent: ((String) -> Unit)? = null

    private fun currentXpNeed(): Float = if (soloCampaign) xpNeedForLevel(level)
        else OTHER_LEVEL_XP_NEEDS[(level - 1).coerceAtMost(OTHER_LEVEL_XP_NEEDS.lastIndex)]

    fun waveMinionCount(w: Int, coop: Boolean): Int {
        if (w <= 1) return if (coop) 4 else 3
        if (!coop && modeConfig.mode == SortieMode.CAMPAIGN && w <= WAVE_MONSTER_COUNTS_20.size) {
            return WAVE_MONSTER_COUNTS_20[w - 1]
        }
        val base = if (w <= OTHER_WAVE_COUNTS.size) OTHER_WAVE_COUNTS[w - 1]
            else OTHER_WAVE_COUNTS.last() + (w - OTHER_WAVE_COUNTS.size) * 14
        val surgeMul = if (StageMutator.SWARM_SURGE in stage.mutators) 1.15f else 1.0f
        return (base * surgeMul * if (coop) 1.35f else 1f).toInt().coerceAtLeast(3)
    }

    /** Interval (seconds) between Wave [w] and Wave [w + 1]: 20s early, tightening to 15s while enemies remain. */
    fun waveIntervalAfter(w: Int): Float {
        // Wave 1 starts at zero. Waves 2–10 arrive 20s apart, waves 11–20 15s apart.
        if (soloCampaign) return if (w < 10) EARLY_WAVE_INTERVAL_SEC else LATE_WAVE_INTERVAL_SEC
        if (modeConfig.mode == SortieMode.ENDLESS) {
            val frac = ((w - 1).coerceIn(0, 15)) / 15f
            return EARLY_WAVE_INTERVAL_SEC - (EARLY_WAVE_INTERVAL_SEC - LATE_WAVE_INTERVAL_SEC) * frac
        }
        val span = (maxWaves - 2).coerceAtLeast(1).toFloat()
        val frac = ((w - 1).toFloat() / span).coerceIn(0f, 1f)
        return EARLY_WAVE_INTERVAL_SEC - (EARLY_WAVE_INTERVAL_SEC - LATE_WAVE_INTERVAL_SEC) * frac
    }

    /** Nominal start time without field clears, used for schedule previews and milestone estimates. */
    fun waveStartTimeSec(w: Int): Float {
        if (w <= 1) return 0f
        var t = 0f
        for (i in 1 until w) t += waveIntervalAfter(i)
        return t
    }

    /** Fixed timestamp for the single Elite spawn (01:30 = 90s in Campaign / Co-op / Trial). */
    fun eliteSpawnTimeSec(): Float = when (modeConfig.mode) {
        SortieMode.FOG_MAZE, SortieMode.RESCUE -> 60f
        SortieMode.ELITE -> 60f
        else -> ELITE_SPAWN_TIME_SEC // 90s (01:30)
    }

    /** Fixed timestamp for the Stage Boss spawn (03:30 = 210s in Campaign / Co-op / Trial). */
    fun bossSpawnTimeSec(): Float = when (modeConfig.mode) {
        SortieMode.FOG_MAZE, SortieMode.RESCUE -> 120f
        SortieMode.ELITE -> 150f
        else -> BOSS_SPAWN_TIME_SEC // 210s (03:30)
    }

    /** Designated wave index closest to the 01:30 fixed Elite arrival timestamp. */
    fun eliteWaveForRun(): Int {
        val t = eliteSpawnTimeSec()
        return (1..maxWaves).minByOrNull { abs(waveStartTimeSec(it) - t) } ?: 2
    }

    /** The campaign can have zero, one or two elite events. */
    fun waveEliteCount(w: Int): Int = when (modeConfig.mode) {
        SortieMode.ENDLESS -> if (w >= 7 && w % 8 == 0) 1 else 0
        else -> eventPlan.count { event ->
            StarportCatalog.enemyMap[event.enemyId]?.tier == EnemyTier.ELITE &&
                w == (1..maxWaves).minByOrNull { abs(waveStartTimeSec(it) - event.atSec) }
        }
    }

    /** Deep freeze and fear bypass ordinary immunities, including enrage and shields. */
    fun canApplyControl(e: LiveEnemy, type: ControlType): Boolean {
        if (e.hp <= 0f || e.revivingSec > 0f) return false
        if (type.isDeep) return true
        if ((type == ControlType.PULL || type == ControlType.KNOCKBACK) && advancedWalls.rooted(e)) return false
        if (e.isCcImmune || e.spec.isImmuneTo(type)) return false
        if (type == ControlType.FREEZE && e.spec.codexId == "E07" && e.phaseArmor > 0f) return false
        if (type == ControlType.KNOCKBACK && e.spec.codexId == "E24" && e.phaseStep >= 3 && e.dashSec > 0f) return false
        if (type != ControlType.PARALYZE && type != ControlType.STUN) {
            val shieldBlocksCc = e.shield > 0f && !e.isBoss && !e.isElite &&
                (e.spec.id == "ae_shield" || StageMutator.REGEN_SHIELD in stage.mutators)
            if (shieldBlocksCc) return false
        }
        return true
    }

    fun applyControl(e: LiveEnemy, type: ControlType, amount: Float): Boolean {
        if (!canApplyControl(e, type) || amount <= 0f) return false
        if (!type.isDeep && e.spec.codexId == "N16" && e.phaseArmor > 0f) {
            e.phaseArmor = 0f
            return false
        }
        if (type.isDeep || type == ControlType.FREEZE ||
            type == ControlType.PARALYZE || type == ControlType.STUN
        ) {
            e.channel = 0f
            if (e.windupTimer > 0f || (type == ControlType.FEAR && tactics.followUpPending(e))) {
                e.windupTimer = 0f
                if (e.attackCount % 2 == 1) e.attackCount++
                e.attackCooldown = e.spec.attackIntervalSec
            }
        }
        // Rule 4.1 exact status duration formula: T = T_base × (1 + player_ext) × (1 - monster_reduce)
        val ccMul = negativeDuration(e, 1f)
        when (type) {
            ControlType.FREEZE -> {
                val dur = amount * ccMul
                e.freezeTimer = maxOf(e.freezeTimer, dur)
            }
            ControlType.DEEP_FREEZE -> {
                val dur = amount * ccMul
                e.deepFreezeTimer = maxOf(e.deepFreezeTimer, dur)
            }
            ControlType.PARALYZE -> {
                val dur = amount * ccMul
                e.paralyzeTimer = maxOf(e.paralyzeTimer, dur)
                e.shockTimer = maxOf(e.shockTimer, dur + 1.4f * ccMul)
            }
            ControlType.STUN -> {
                val dur = amount * ccMul
                e.stunTimer = maxOf(e.stunTimer, dur)
            }
            ControlType.FEAR -> {
                // Separate from stun and ice. Repeated trails refresh, never add, their duration.
                e.fearTimer = maxOf(e.fearTimer, amount * ccMul)
                e.dashSec = 0f
                e.attackAnim = 0f
                e.attackScale = 1f
            }
            ControlType.SLOW -> {
                e.slowTimer = maxOf(e.slowTimer, amount * ccMul)
            }
            ControlType.KNOCKBACK -> {
                val distance = amount * KNOCKBACK_DISTANCE_SCALE * (if (e.spec.codexId == "N05") .55f else 1f)
                e.z = minOf(SPAWN_Z, e.z + distance)
                e.knockbackAnim = maxOf(e.knockbackAnim, KNOCKBACK_EFFECT_SCALE)
                // Knockback pushes back (-70% distance) and interrupts immediate melee windup (-50% effect)!
                e.attackCooldown = maxOf(e.attackCooldown, 0.75f * KNOCKBACK_EFFECT_SCALE)
            }
            ControlType.PULL -> {
                e.z = minOf(SPAWN_Z, e.z + amount)
            }
        }
        return true
    }

    /** Combat knockback proc: -50% knockback effect frequency & stagger, and -70% knockback push distance! */
    private fun tryCombatKnockback(e: LiveEnemy, baseDistance: Float): Boolean {
        if (rng.nextFloat() >= KNOCKBACK_EFFECT_SCALE) return false
        return applyControl(e, ControlType.KNOCKBACK, baseDistance)
    }

    /** Skill-specific deep freeze is independent of the Zero Field damage gem. */
    fun applyIceFreeze(e: LiveEnemy, duration: Float, bonusDeepChance: Float = 0f): Boolean {
        val totalDeepChance = bonusDeepChance.coerceIn(0f, 1f)
        return if (totalDeepChance > 0f && rng.nextFloat() < totalDeepChance) {
            applyControl(e, ControlType.DEEP_FREEZE, duration)
        } else {
            applyControl(e, ControlType.FREEZE, duration)
        }
    }

    internal fun negativeDuration(e: LiveEnemy, seconds: Float): Float =
        seconds * (1f + bonuses.ccDurationBonus) * (1f - e.spec.negativeDurReduce).coerceIn(.01f, 1f)

    @JvmOverloads
    fun applyFrostbite(e: LiveEnemy, stacks: Int = 1, duration: Float = 5.5f, fromTrail: Boolean = false) {
        if (e.hp <= 0f || e.spec.immuneIceRatio >= 0.99f || stacks <= 0) return
        val added = minOf(stacks, MAX_FROSTBITE_STACKS - e.frostbiteStacks)
        if (added <= 0) return
        val lifetime = negativeDuration(e, duration)
        if (lifetime <= 0f) return
        e.frostbiteSchedule().add(e.frostbiteClock, added, lifetime, fromTrail)
        if (e.frostbiteStacks == 0) e.frostbiteTimer = lifetime
        e.frostbiteStacks += added
    }

    private fun frostbiteHits(e: LiveEnemy, count: Int, portion: Float) {
        val base = effectiveAtk() * FROSTBITE_BASE * maxOf(1f, bonuses.iceGemFrostbiteDmgMul) * portion *
            (if (hasSkin("skin_zero_g1") && skinStar("skin_zero_g1") >= 5) 2f else 1f)
        repeat(count) {
            if (e.hp <= 0f) return
            applyDamage(e, base, ElementType.ICE, "cryo", allowProc = false,
                gemProcRate = portion, frostbiteTick = true)
        }
    }

    private fun tickFrostbite(e: LiveEnemy, dt: Float) {
        val schedule = e.frostbiteSchedule()
        e.frostbiteClock += dt.toDouble()
        while (e.frostbiteStacks > 0) {
            // Resolve every layer's due hits, including hits exactly on this expiry boundary.
            val until = minOf(e.frostbiteClock, schedule.expiresAt)
            while (schedule.byHit.first().nextAt <= until + .0001) {
                val batch = schedule.byHit.removeFirst()
                batch.nextAt += 1.0
                schedule.byHit.addLast(batch)
                frostbiteHits(e, batch.count, 1f)
                if (e.hp <= 0f) return
            }
            val remaining = schedule.expiresAt - e.frostbiteClock
            if (remaining > .0001) {
                e.frostbiteTimer = remaining.toFloat()
                return
            }
            // Only the outgoing layer earns a fractional last hit. All others keep their phase.
            val oldest = schedule.byAge.first()
            val fraction = schedule.expiresAt - oldest.nextAt + 1.0
            if (fraction > .0001) frostbiteHits(e, 1, fraction.toFloat())
            if (oldest.fromTrail) schedule.trailStacks--
            e.frostbiteStacks--
            if (--oldest.count == 0) {
                schedule.byAge.removeFirst()
                schedule.byHit.remove(oldest)
            }
            if (schedule.byAge.isEmpty()) break
            schedule.expiresAt += schedule.byAge.first().duration
        }
        e.frostbiteClock = 0.0
        e.frostbiteTimer = 0f
    }

    internal fun thermoTrialHit(e: LiveEnemy) {
        if (!percentTrial.hitOnly || bonuses.pctHpThermo <= 0f || e.hp <= 0f ||
            e.revivingSec > 0f || elapsedSec + .0001f < e.thermoReadyAt) return
        e.thermoReadyAt = elapsedSec + percentTrial.thermoInterval
        applyDirectPercentDamage(e, e.maxHp * bonuses.pctHpThermo, ElementType.FIRE, "thermo", 1f)
    }

    /** A refresh extends the status timer but never resets its fractional second. */
    private inline fun tickStatus(
        elapsed: Double, duration: Float, dt: Float, interval: Float = 1f, hit: (Float) -> Unit,
    ): Double {
        var clock = elapsed + minOf(dt, duration).toDouble() / interval
        while (clock >= .9999) {
            hit(1f)
            clock = maxOf(0.0, clock - 1.0)
        }
        if (duration - dt > .0001f) return clock
        if (clock > .0001) hit(clock.toFloat())
        return 0.0
    }

    /** Status ticks use their own clocks, crit and execution rolls. No nested hit effects. */
    internal fun tickNegativeDamage(e: LiveEnemy, dt: Float) {
        if (dt <= 0f || e.hp <= 0f || e.revivingSec > 0f) return
        if (e.bleedTimer > 0f) {
            e.bleedElapsed = tickStatus(e.bleedElapsed, e.bleedTimer, dt) { fraction ->
                applyDamage(e, e.bleedDps * fraction, ElementType.PHYSICAL, "wall_bleed",
                    allowProc = false, gemProcRate = fraction, statusTick = true)
            }
            e.bleedTimer = (e.bleedTimer - dt).takeIf { it > .0001f } ?: 0f
            if (e.bleedTimer == 0f) e.bleedDps = 0f
        }
        if (e.hp > 0f && e.elecBurnTimer > 0f) {
            e.elecElapsed = tickStatus(e.elecElapsed, e.elecBurnTimer, dt, percentTrial.otherInterval) { fraction ->
                applyDirectPercentDamage(e, e.elecBurnSnapshotHp * (bonuses.pctHpElecBurn / 5f),
                    ElementType.FIRE, "arc", fraction)
            }
            e.elecBurnTimer = (e.elecBurnTimer - dt).takeIf { it > .0001f } ?: 0f
        }
        if (e.hp > 0f && e.thermoBurnTimer > 0f) {
            e.thermoElapsed = tickStatus(e.thermoElapsed, e.thermoBurnTimer, dt, percentTrial.thermoInterval) { fraction ->
                applyDirectPercentDamage(e, e.maxHp * bonuses.pctHpThermo, ElementType.FIRE, "thermo", fraction)
            }
            e.thermoBurnTimer = (e.thermoBurnTimer - dt).takeIf { it > .0001f } ?: 0f
        }
        if (e.hp > 0f && e.windBurnTimer > 0f) {
            e.windBurnElapsed = tickStatus(e.windBurnElapsed, e.windBurnTimer, dt, percentTrial.otherInterval) { fraction ->
                applyDirectPercentDamage(e, e.maxHp * (bonuses.pctHpWind / 3f), ElementType.WIND, "singularity", fraction)
            }
            e.windBurnTimer = (e.windBurnTimer - dt).takeIf { it > .0001f } ?: 0f
        }
        if (e.permanentBurn) e.burnTimer = maxOf(e.burnTimer, 1f + dt)
        // Oil, the thermal card and the gem all refresh independently, even on the same target.
        if (e.hp > 0f && e.thermoIgnition > 0f && "thermo_hp_burn" in takenEntryIds) {
            e.thermoIgnitionElapsed = tickStatus(e.thermoIgnitionElapsed, e.thermoIgnition, dt) { fraction ->
                applyDirectPercentDamage(e, e.maxHp * .03f, ElementType.FIRE, "thermo", fraction, skillBurn = true)
            }
        }
        if (e.hp > 0f && e.oilIgnition > 0f) {
            if (e.permanentBurn) e.oilIgnition = maxOf(e.oilIgnition, 1f + dt)
            e.oilIgnitionElapsed = tickStatus(e.oilIgnitionElapsed, e.oilIgnition, dt) { fraction ->
                applyDamage(e, e.oilIgnitionDps * fraction, ElementType.FIRE, "napalm",
                    allowProc = false, gemProcRate = fraction, statusTick = true)
            }
            e.oilIgnition = (e.oilIgnition - dt).takeIf { it > .0001f } ?: 0f
            if (e.oilIgnition == 0f) e.oilIgnitionDps = 0f
        }
        if (e.hp > 0f && e.burnTimer > 0f) {
            if (e.burnDps > 0f) {
                e.burnElapsed = tickStatus(e.burnElapsed, e.burnTimer, dt) { fraction ->
                    applyDamage(e, e.burnDps * fraction, ElementType.FIRE, "thermo",
                        allowProc = false, gemProcRate = fraction, statusTick = true)
                }
            }
            if (bonuses.pctHpBurn > 0f && e.hp > 0f) {
                e.oilElapsed = tickStatus(e.oilElapsed, e.burnTimer, dt) { fraction ->
                    applyDirectPercentDamage(e, e.hp * bonuses.pctHpBurn, ElementType.FIRE, "napalm", fraction)
                }
            }
            if (e.hp > 0f) e.burnTimer = (e.burnTimer - dt).takeIf { it > .0001f } ?: 0f
            if (e.burnTimer == 0f) e.burnDps = 0f
        }
        if (e.hp > 0f && e.thermoIgnition > 0f)
            e.thermoIgnition = (e.thermoIgnition - dt).takeIf { it > .0001f } ?: 0f
        if (e.elecBurnTimer <= 0f && e.burnTimer <= 0f) e.elecBurnSnapshotHp = 0f
        if (e.hp > 0f && e.magmaBurnRemaining > 0f) {
            e.magmaBurnElapsed = tickStatus(e.magmaBurnElapsed, e.magmaBurnRemaining, dt) { fraction ->
                val damage = minOf(e.maxHp * .01f, bonuses.panelAttack() * NON_GEM_PERCENT_CAP)
                applyNonGemPercent(e, damage * fraction, ElementType.FIRE, "wall_magma")
            }
            e.magmaBurnRemaining = (e.magmaBurnRemaining - dt).coerceAtLeast(0f)
        }
        if (e.hp > 0f && e.frostbiteStacks > 0) tickFrostbite(e, dt)
    }

    /** Grievous wounds halve healing and prevent shield regeneration. */
    fun applyGrievous(e: LiveEnemy, duration: Float = 5.0f) {
        if (e.hp <= 0f || e.revivingSec > 0f) return
        e.grievousTimer = maxOf(e.grievousTimer, negativeDuration(e, duration))
    }

    fun start(
        stageSpec: StageSpec,
        combatBonuses: CombatBonuses,
        levels: Map<String, Int>,
        coop: Boolean,
        customSeed: Long? = null,
        commanderLv: Int = 32,
        battleMode: BattleModeConfig = BattleModeConfig(),
        soloCampaignHp: CampaignHp = CampaignHp.forStage(stageSpec.id),
    ) {
        if (customSeed != null) {
            rng = Random(customSeed)
            spacingRng = Random(customSeed xor 0x47415445L)
            draftRng = Random(customSeed xor 0x5A5A5A5AL)
        } else {
            draftRng = Random(seed xor 0x5A5A5A5AL)
        }
        stage = stageSpec
        bonuses = combatBonuses
        expeditionSalvos = 0
        expeditionLastUse.clear()
        expeditionSkins = StarportExpeditionCatalog.scheduledThemes.filter { hasSkin(it.skinId) }.groupBy { it.skill }
        coral = if (hasSkin(CoralMark.ID)) CoralMarks(this, skinStar(CoralMark.ID)) else null
        skillLevels = levels
        commanderLevel = commanderLv.coerceAtLeast(1)
        modeConfig = battleMode
        campaignHp = if (!coop && battleMode.mode == SortieMode.CAMPAIGN)
            soloCampaignHp else CampaignHp.STANDARD
        breachPressure = if (!coop && battleMode.mode == SortieMode.CAMPAIGN)
            CampaignHp.breachPressure(stage.id) else 1f
        sustainedFire = 1
        isCoop = coop
        running = true
        paused = false
        speedMultiplier = 1
        elapsedSec = 0f
        siegeEnabled = !coop && modeConfig.mode == SortieMode.CAMPAIGN && stage.id in 146..150
        siegeClock = 0.0
        nextSiegeAt = SIEGE_START_SEC
        wave = 1
        maxWaves = when {
            coop -> FIXED_CAMPAIGN_WAVES
            battleMode.mode == SortieMode.ELITE -> RewardRules.ELITE_WAVES
            battleMode.mode == SortieMode.RESCUE -> GlobalRescue.WAVES
            battleMode.mode == SortieMode.FOG_MAZE -> RewardRules.MAZE_WAVES
            battleMode.mode == SortieMode.TRIAL -> FIXED_CAMPAIGN_WAVES
            battleMode.mode == SortieMode.ENDLESS -> 999
            else -> FIXED_CAMPAIGN_WAVES
        }
        totalRunMonsters = if (battleMode.mode == SortieMode.ENDLESS) 9999 else {
            (1..maxWaves).sumOf { w -> waveMinionCount(w, coop) }
        }
        totalSpawnedMonsters = 0

        maxHp = combatBonuses.wallMaxHp.toFloat()
        hp = (maxHp * battleMode.startingHpRatio.coerceIn(0.15f, 1f))
        shieldHp = if (combatBonuses.wallShieldLv > 0) {
            maxHp * (0.12f + combatBonuses.wallShieldLv * 0.02f)
        } else if (combatBonuses.hasShieldGrid) {
            maxHp * 0.15f
        } else 0f
        guaranteedShieldHp = 0f
        // 金顶凝光 converts current durability. Its normal shield is an active effect.
        val sun = combatBonuses.wallStar("wall_sunmountain")
        if (sun > 0) {
            val sacrificed = hp * ((sun * 20 - 10) / 100f)
            hp -= sacrificed
            guaranteedShieldHp = sacrificed * 2f
        }
        if (combatBonuses.wallStar("wall_frost") >= 3) shieldHp += maxHp * .10f
        wallInvincibleTimer = 0f
        wallBlockStacks = 0
        wallImpactStart = Float.NEGATIVE_INFINITY
        wallImpactTime = Float.NEGATIVE_INFINITY
        wallRepairCd = 5f
        wallBlocks70Left = if (combatBonuses.wallBlocks70 > 0 || combatBonuses.wallBlocks60 > 0) combatBonuses.wallBlocks70 else combatBonuses.wallBlocks
        wallBlocks60Left = combatBonuses.wallBlocks60
        wallBlocksLeft = wallBlocks70Left + wallBlocks60Left
        // Preserve each slot's listed rarity multiplier. Shield technology and legacy
        // presets without individual gem records keep their existing default rates.
        blockCounterRates = FloatArray(wallBlocksLeft) { if (it < wallBlocks70Left) .70f else .60f }
        if (wallBlocksLeft > 0) {
            var offset = 0
            for (key in listOf("wall_imm_h", "wall_imm_a", "wall_imm", "wall_imm_g", "wall_imm_p", "wall_imm_b")) {
                val rate = combatBonuses.gemSecondary(key)
                if (key == "wall_imm_b") offset = wallBlocks70Left
                val end = minOf(if (key == "wall_imm_b") wallBlocksLeft else wallBlocks70Left,
                    offset + combatBonuses.gemValue(key).toInt())
                if (rate > 0f) blockCounterRates.fill(rate, offset, end)
                offset = end
            }
        }
        wallLethalSaveUsed = false
        wallLowHpInvulnUsed = false
        infiniteFirepowerTimer = 0f
        meatGrinderCd = 0f
        openingMineArmed = combatBonuses.defenseSkillLevel >= 9
        phosphorusTickCd = 2.0f
        phosphorusBlastCd = 4.0f
        lastBoomX = -99f; lastBoomZ = -99f; lastBoomTime = -99f
        allyMaxHp = maxHp
        allyHp = maxHp
        allyAiTakeover = false
        allyReconnectSec = 54f

        castBypass = null
        windGemContacts = 0
        cmdShotCounter = 0
        skinGroupA.reset()
        fieldSkins.reset()
        percentTrial = PercentTrial.LIVE
        bossProbe = null
        skinCastCounts.clear()
        skinHitCounts.clear()
        droneRecheckIn = 0f
        bladeWaveContacts = 0
        skillEntries.clear()
        takenEntryIds.clear()
        grantedCoreEntries.clear()
        wallHpLossAccCrawler = 0f
        wallHpLossAccCrawler20 = 0f
        wallHpLossAccBarrage = 0f
        bonusCritForNextCall = 0f
        teleportProcs = 0
        instakillProcs = 0
        instakillFinishes = 0
        nextTeleportNotice = 0f
        nextExecutionNotice = 0f
        nextCappedNotice = 0f
        nextPercentNotice = 0f
        coreEntrySkillDmgMul.clear()
        coreEntrySkillCdMul.clear()
        coreEntrySkillRadiusMul.clear()
        coreEntrySkillExtraCount.clear()
        coreEntrySkillExtraPierce.clear()
        coreEntrySkillDurBonus.clear()
        coreEntrySkillKbMul.clear()
        repulsor60Used = false
        repulsor30Used = false
        critHealCd = 0f

        level = 1
        xp = 0f
        xpNeed = currentXpNeed()
        kills = 0
        eliteSpawnedThisRun = false
        bossSpawnedThisRun = false
        encounteredEnemyIds.clear()
        spawnedChildren.clear()
        tactics.reset()
        lastAcidX = Float.NaN
        nextEventIndex = 0
        wavePlan = if (battleMode.mode == SortieMode.ENDLESS) emptyList() else
            CampaignWaves.plan(stage, (1..maxWaves).map { waveMinionCount(it, coop) })
        eventPlan = when {
            mainRoute -> CampaignWaves.events(stage, battleMode.mode == SortieMode.ELITE)
            battleMode.mode == SortieMode.ENDLESS -> emptyList()
            else -> listOf(
                CampaignWaves.Event(stage.eliteId.ifEmpty { "sw_brood" }, eliteSpawnTimeSec()),
                CampaignWaves.Event(stage.bossId.ifEmpty { "sw_boss_queen" }, bossSpawnTimeSec())
            )
        }
        nextEndlessEliteSec = ELITE_SPAWN_TIME_SEC
        nextEndlessBossSec = BOSS_SPAWN_TIME_SEC
        mechCharge = if (mechEnabled) 25f else 0f
        mechActiveSec = 0f
        freeRefreshLeft = 2 + combatBonuses.extraFreeRefresh
        draftOpenedCount = 0

        val gunMetaLv = levels["gun"] ?: 0
        val gemVolley = combatBonuses.extraVolley.coerceIn(0, 1) // Strictly at most +1 from Armor 齐射+1 gem (max 3×4!)
        gunVolley = 1 + gemVolley
        gunVolleyDraftPicks = 0
        gunBurst = 1
        gunBurstDraftPicks = 0
        // Gun is a finite-pierce projectile: starts at STRICTLY 1 target unless Pierce gem(s) are socketed!
        gunPierce = 1 + combatBonuses.extraPierce
        gunMagCapacity = BASE_GUN_MAGAZINE
        gunReloadDuration = (BASE_GUN_RELOAD_SEC * (if (gunMetaLv >= 6) 0.85f else 1f) * (1f - combatBonuses.cdReduction * 0.35f)).coerceIn(1.20f, BASE_GUN_RELOAD_SEC)
        gunAmmo = gunMagCapacity
        gunReloadLeft = 0f
        gunIdleNoTargetSec = 0f
        gunDmgTier = 0
        gunRapidFireTier = 0
        gunSplit = false
        gunSplitQuad = false
        gunExplosive = false
        gunMagStorm = false
        gunSplitExplosive = false
        gunSplitDmgBoost = false
        gunAllDmgBoost = false
        evoIceShards = false
        gunRicochet = 0
        gunElement = ElementType.PHYSICAL
        gunBulletPath = BulletPath.NONE
        gunElementTier = 0
        gunDmgMul = 1.0f
        thermoBurst = false
        crawlerCombo = false
        oilSlowBonus = combatBonuses.gemSecondary("napalm_dmg_ag") +
            combatBonuses.gemSecondary("napalm_dmg_g") + combatBonuses.gemSecondary("napalm_dmg_p")
        crawlerKillReduction = 0f
        burstShotsLeft = 0
        burstShotTimer = 0f

        // Authentic BangBang Survivor progression:
        // - Without Gen-1 Initial Cores equipped: ZERO active skills at 0:00 (must learn via 3-choose-1, max 4 slots)!
        // - With Gen-1 Initial Core(s) equipped: IMMEDIATELY auto-learn bound skill(s) at 0:00 (capped at MAX_ACTIVE_SKILLS = 4)!
        // - With Gen 2/3/4 Core(s) equipped: IMMEDIATELY grant 1 upgrade entry from grantedEntryPool upon skill activation!
        activeSkills.clear()
        skillRunTier.clear()
        cardStacks.clear()

        selectedAffixes.clear()
        selectedAffixes.add("主武器：脉冲磁轨枪（升级学习主动技能，最多 4 槽）")
        if (combatBonuses.extraVolley > 0) selectedAffixes.add("宝石：齐射 +${combatBonuses.extraVolley}")
        if (combatBonuses.extraPierce > 0) selectedAffixes.add("宝石：穿透 +${combatBonuses.extraPierce}")
        if (wallBlocksLeft > 0) selectedAffixes.add("防线免疫：前 $wallBlocksLeft 次反击")

        dpsMap.clear()
        damageRemainders.clear()
        dpsMap["gun"] = 0f
        cooldowns.clear()
        cooldowns["gun"] = 0.14f

        // Grant Gun Gen-1 Core instant entry (e.g. 绯红御冠 -> 伤害增幅) at battle start!
        grantCoreBonusEntriesForSkill("gun")
        // Auto-learn Gen-1 Initial Core skills immediately at 0:00 (and trigger their paired Gen 2–7 entries!)
        combatBonuses.initialLearnedSkillsFromCores.forEach { initSid ->
            if (initSid != "gun" && initSid !in activeSkills && activeSkills.size < MAX_ACTIVE_SKILLS && StarportCatalog.skillMap.containsKey(initSid)) {
                activeSkills.add(initSid)
                skillRunTier[initSid] = 1
                cooldowns[initSid] = 0.35f
                val skName = StarportCatalog.skillMap[initSid]?.name ?: initSid
                selectedAffixes.add("★ 一代核心初始习得：$skName")
                grantCoreBonusEntriesForSkill(initSid)
            }
        }
        engineer.reset()
        chronoMercenary.reset()
        mercLeftAttackCd = 1.6f
        mercRightCd = 2.4f

        cryoRepeats.clear()
        skillAim.reset(); droneAim.reset()
        rainAim.reset()
        bombardments.clear()
        frostTrails.clear()
        enemies.clear(); bullets.clear(); crawlers.clear(); pools.clear()
        effects.clear(); drones.clear(); orbs.clear(); pendingVfx.clear()
        classicWalls.reset()
        advancedWalls.reset()
        prismWalls.reset()
        orbFields.clear(); laserLocks.clear()
        arcGrids.clear(); beamFlashes.clear()
        aimBeaconX = null; aimBeaconZ = null; aimBeaconLife = 0f
        overlay = BattleOverlay.NONE
        clearBattlePrompts()
        lastResult = null
        trainingSettlement = false
        commanderAimYaw = 0f; commanderRecoil = 0f; muzzleFlash = 0f
        allyAimYaw = 0f; allyRecoil = 0f
        mercLeftAimYaw = 0f; mercLeftRecoil = 0f
        mercRightAimYaw = 0f; mercRightRecoil = 0f
        mechAimYaw = 0f; mechRecoil = 0f; mechDropAge = 1f
        wallHitX = 0f
        wallHitFlash = 0f; commanderPulse = 0.8f; tableShake = 0f

        waveQueue.clear()
        deploymentWave = 1
        deploymentWaveRemaining = wavePlan.firstOrNull()?.size ?: 0
        enqueueTimedWave(1, 0f)
        repeat(minOf(3, waveQueue.size)) {
            deployMinion(waveQueue.removeFirst())
        }
        spawnCooldown = 0.55f

        // Helmet Core Gem: 开局选技 (Opening Draft immediately at 0:00!)
        if (combatBonuses.openingDraft) {
            openDraft(forceShowcase = true)
            onFeedbackEvent?.invoke("★ 头盔宝石「开局选技」触发：立即三选一！")
        }
    }

    fun stopToLobby() {
        running = false
        paused = false
        overlay = BattleOverlay.NONE
        clearBattlePrompts()
        burstShotsLeft = 0
        cryoRepeats.clear()
        skillAim.reset(); droneAim.reset()
        rainAim.reset()
        bombardments.clear()
        frostTrails.clear()
        enemies.clear(); bullets.clear(); crawlers.clear(); pools.clear()
        effects.clear(); drones.clear(); orbs.clear(); pendingVfx.clear()
        orbFields.clear(); laserLocks.clear()
        arcGrids.clear(); beamFlashes.clear()
    }

    // A momentary gap between portal bursts is still part of the current wave.
    private fun fieldEmpty() = waveQueue.isEmpty() && spawnedChildren.isEmpty() && enemies.isEmpty()
    private fun betweenWaves() = fieldEmpty() &&
        (wave < maxWaves || (mainRoute && nextEventIndex < eventPlan.size))

    private fun advanceWaveClock(sdt: Float) {
        val cleared = betweenWaves()
        if (wave >= maxWaves) {
            clearFieldSec = if (cleared) clearFieldSec + sdt else 0f
            return
        }
        if (cleared) {
            clearFieldSec += sdt
            // Allow for accumulated float error at common display refresh rates.
            if (clearFieldSec + 0.0001f < clearWaveDelay) return
        } else {
            clearFieldSec = 0f
            if (elapsedSec < nextWaveAtSec) return
        }

        // Anchor later intervals to the new start. A timed wave retains its original deadline
        // to avoid accumulating a frame of drift per wave when the field remains occupied.
        enqueueTimedWave(wave + 1, if (cleared) elapsedSec else nextWaveAtSec)
        if (cleared) spawnCooldown = 0f
        onFeedbackEvent?.invoke("⚠ ${formatClock(elapsedSec)} 第 $wave / $maxWaves 波来袭（+${waveMinionCount(wave, isCoop)} 只）！")
    }

    /** Append to the live queue without losing unspawned minions from earlier waves. */
    private fun enqueueTimedWave(w: Int, startSec: Float) {
        val startNewBatch = soloCampaign && waveQueue.isEmpty()
        wave = w
        nextWaveAtSec = startSec + waveIntervalAfter(w)
        clearFieldSec = 0f
        val minionCount = waveMinionCount(w, isCoop)
        if (modeConfig.mode == SortieMode.ENDLESS) {
            repeat(minionCount) { waveQueue.addLast(stage.minions[rng.nextInt(stage.minions.size)]) }
        } else {
            waveQueue.addAll(wavePlan[w - 1])
        }
        if (mainRoute) {
            val xpAdvance = when {
                stage.id <= 2 && stage.eliteIds.isEmpty() && modeConfig.mode == SortieMode.CAMPAIGN && (w == 12 || w == 18) -> 30f
                stage.id == 88 && w == 18 -> 60f
                else -> 0f
            }
            xp += xpAdvance * (1f + bonuses.xpBonus)
        }
        waveTotalSpawn = minionCount
        waveSpawned = 0
        spawnCooldown = if (startNewBatch) 0f else minOf(spawnCooldown, 0.25f)
    }

    // Keep one slot free for a scheduled event even during late-wave congestion.
    private fun nextEventDue(): Boolean {
        val event = eventPlan.getOrNull(nextEventIndex) ?: return false
        if (event.afterPreviousBoss && enemies.any { it.isBoss }) return false
        if (mainRoute && wave == maxWaves && fieldEmpty()) {
            return clearFieldSec + .0001f >= clearWaveDelay
        }
        return elapsedSec >= event.atSec
    }

    private fun spawnMilestone() {
        if (!nextEventDue() || enemies.size >= activeLimit) return
        val event = eventPlan[nextEventIndex++]
        val spec = StarportCatalog.enemyMap.getValue(event.enemyId)
        val isBoss = spec.tier == EnemyTier.BOSS
        val pays = if (isBoss) {
            eventPlan.drop(nextEventIndex).none { StarportCatalog.enemyMap.getValue(it.enemyId).tier == EnemyTier.BOSS }
        } else !eliteSpawnedThisRun
        val unit = spawnUnit(event.enemyId, hpShare = event.hpShare, rewardEligible = pays)
        val color = if (isBoss) 0xFFF72585L else 0xFFFB923CL
        if (isBoss) {
            bossSpawnedThisRun = true
            emitVfx(VfxEvent(VfxKind.BOSS_WARN, unit.x, unit.z, colorHex = color, scale = 1.8f))
            tableShake = maxOf(tableShake, .7f)
        } else {
            eliteSpawnedThisRun = true
        }
        effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, unit.x, unit.z, radius = if (isBoss) .98f else .78f,
            colorHex = color, life = .7f, maxLife = .7f, warning = true))
        onFeedbackEvent?.invoke("${formatClock(elapsedSec)} ${spec.tier.label}降临 【${spec.name}】 · ${spec.ccTierTag}")
    }

    private fun milestoneLabel(): String? {
        val event = eventPlan.getOrNull(nextEventIndex) ?: return null
        if (event.afterPreviousBoss && enemies.any { it.isBoss }) return "击破首领先遣体"
        val wait = if (mainRoute && wave == maxWaves && fieldEmpty()) clearWaveDelay - clearFieldSec
            else event.atSec - elapsedSec
        val tier = StarportCatalog.enemyMap.getValue(event.enemyId).tier
        return "${tier.label} ${formatClock(wait.coerceAtLeast(0f))}"
    }

    // A quota blocked by a concurrent medic, crystal family or attack telegraph
    // is replaced with a regular horde unit. Never save the quota for a burst later.
    private fun deployMinion(id: String) {
        var next = id
        val code = StarportCatalog.enemyMap.getValue(id).codexId
        val blocked = when (code) {
            "N37" -> enemies.any { it.spec.codexId == "N37" || (it.isBoss && it.spec.codexId == "B05" && it.phaseArmor > 0f) }
            "N36" -> enemies.any { it.spec.codexId == "N36" || it.alphaSplit } || spawnedChildren.any { it.fromCrystal }
            else -> false
        }
        if (blocked) {
            var best = -1
            for ((index, candidate) in stage.minions.withIndex()) {
                if (candidate == id || candidate == "si_splitter" || candidate == "ae_medic" || candidate == "sw_acid") continue
                val weight = stage.minionWeights.getOrNull(index) ?: 1
                if (weight > best) {
                    best = weight
                    next = candidate
                }
            }
        }
        val sourceWave = if (isCoop || modeConfig.mode != SortieMode.CAMPAIGN) wave else {
            while (deploymentWaveRemaining == 0 && deploymentWave < wavePlan.size) {
                deploymentWaveRemaining = wavePlan[deploymentWave++].size
            }
            if (deploymentWaveRemaining > 0) deploymentWaveRemaining--
            deploymentWave
        }
        spawnUnit(next, sourceWave = sourceWave)
        // A late deployment from a queued wave counts toward the run, not the current wave.
        if (sourceWave == wave) waveSpawned++
        totalSpawnedMonsters++
    }

    private fun spawnIntervalForWave(w: Int): Float {
        // Time between successive bursts along the gate line.
        val raw = when {
            w <= 4 -> 0.56f - (w - 1) * 0.06f
            w <= 10 -> 0.34f - (w - 5) * 0.032f
            else -> 0.16f - (w - 11) * 0.008f
        }
        val coopFactor = if (isCoop) 0.72f else 1.0f
        return (raw * coopFactor).coerceIn(0.075f, 0.58f)
    }

    // Non-campaign modes, co-op and explicit comparison runs retain their wave scaling.
    private fun scaledSpawnHp(spec: EnemySpec, sourceWave: Int, hpShare: Float): Float {
        val stageScale = stageScaleFor(stage.id)
        // Normalize wave progress onto calibrated 12/16/18-wave reference curve so higher wave count (15s->10s) NEVER inflates HP!
        val refMaxW = when {
            stage.id <= 5 -> 12f
            stage.id <= 10 -> 16f
            else -> 18f
        }
        val normWaveIdx = if (modeConfig.mode == SortieMode.ENDLESS) {
            (wave - 1).toFloat() * 0.55f
        } else {
            ((sourceWave - 1).toFloat() / (maxWaves - 1).coerceAtLeast(1)) * (refMaxW - 1f)
        }
        // Calibrated for 20-wave / 1,500-monster pacing: smooth 1.0x -> ~3.49x (S1-5) / ~5.20x (S11+) intra-stage rise
        // so early stages (S1-S3) are genuinely winnable on rookie builds while Stage 8-15+ demands real upgrades!
        val waveScale = 1f + normWaveIdx * 0.14f + normWaveIdx.pow(1.50f) * 0.026f
        val bossWaveScale = 1f + (refMaxW - 1f) * 0.14f + (refMaxW - 1f).pow(1.50f) * 0.026f
        val bossSpec = StarportCatalog.enemyMap[stage.bossId]
        // Single Elite matches Stage Boss HP (both require focus & CC without becoming unkillable early walls!)
        val effectiveWaveScale = if ((spec.tier == EnemyTier.ELITE || spec.tier == EnemyTier.BOSS) && modeConfig.mode != SortieMode.ENDLESS) {
            bossWaveScale
        } else waveScale
        val effectiveHpFactor = if (spec.tier == EnemyTier.ELITE) {
            (bossSpec?.hpFactor ?: 22f) * if (StageMutator.ELITE_PRESSURE in stage.mutators) 1.15f else 1.0f
        } else if (spec.tier == EnemyTier.BOSS && mainRoute && stage.bossIds.size > 1) {
            // Both sections consume a single HP budget, even if their base archetypes differ.
            bossSpec?.hpFactor ?: spec.hpFactor
        } else spec.hpFactor
        val tierHpBoost = when (spec.tier) {
            EnemyTier.BOSS, EnemyTier.ELITE -> 1.25f * eliteBossHpBoostForStage(stage.id)
            // Progressive horde trim so 78-147 monster late waves stay thrilling and clearable with AoE skills!
            EnemyTier.NORMAL -> when {
                sourceWave >= 10 -> 0.72f
                sourceWave >= 6 -> 0.85f
                else -> 1.0f
            }
        }
        val airLayer = if (spec.tier == EnemyTier.BOSS && mainRoute && stage.bossIds.size > 1)
            bossSpec?.layer else spec.layer
        val airBoost = if (airLayer == MoveLayer.FLYING && StageMutator.AIR_SUPERIORITY in stage.mutators) 1.35f else 1.0f
        val modeHpMul = when (modeConfig.mode) {
            SortieMode.ELITE -> 1.32f
            SortieMode.FOG_MAZE -> 1.18f
            SortieMode.ENDLESS -> 1f + (wave / 5) * 0.25f
            else -> 1f
        }
        val baseUnit = 110f * stageScale * modeHpMul
        val hpFactor = effectiveHpFactor * campaignHp.forTier(spec.tier)
        return (if (stage.id in 1..5 && mainRoute && spec.tier == EnemyTier.NORMAL) {
            openingMinionHp(stage.id, spec, sourceWave) * modeHpMul
        } else {
            baseUnit * effectiveWaveScale * hpFactor * tierHpBoost * airBoost
        }) * hpShare
    }

    /** Sample the whole gate line. Keep simultaneous arrivals apart without delaying a burst. */
    private fun gateSpawnX(spec: EnemySpec, firstRoll: Float): Float {
        val radius = radiusFor(spec.tier)
        val edge = minOf(.88f, 1f - radius)
        val acid = spec.codexId == "N17"
        val avoidCast = acid || spec.codexId == "N22" || spec.codexId == "N32" || spec.codexId == "N23"
        var bestX = 0f
        var bestGap = Float.NEGATIVE_INFINITY
        // New arrivals are appended before movement. Only check the tail for ordinary bursts.
        repeat(16) { attempt ->
            val roll = if (attempt == 0) firstRoll else spacingRng.nextFloat()
            val x = (roll * 2f - 1f) * edge
            var gap = if (acid && lastAcidX.isFinite()) abs(x - lastAcidX) - .30f else Float.POSITIVE_INFINITY
            for (i in enemies.lastIndex downTo 0) {
                val other = enemies[i]
                if (other.spawnAge > 0f) break
                if (!other.auxiliary && other.z == SPAWN_Z) {
                    gap = minOf(gap, abs(x - other.x) - radius - other.hitRadius)
                }
            }
            if (avoidCast) {
                for (other in enemies) {
                    if (other.isBoss && (other.windupTimer > 0f || other.channel > 0f)) {
                        gap = minOf(gap, abs(x - other.x) - .30f)
                    }
                }
            }
            if (gap > bestGap) {
                bestGap = gap
                bestX = x
            }
            if (gap >= 0f) return x
        }
        return bestX
    }

    private fun spawnUnit(
        enemyId: String,
        zOverride: Float = SPAWN_Z,
        xOverride: Float? = null,
        initialAge: Float = 0f,
        hpShare: Float = 1f,
        rewardEligible: Boolean = true,
        child: Reinforcement? = null,
        sourceWave: Int = wave,
    ): LiveEnemy {
        val spec = StarportCatalog.enemyMap.getValue(enemyId)
        encounteredEnemyIds += enemyId
        // A timed elite, boss or split child interrupts the clear even if defeated this frame.
        clearFieldSec = 0f
        val baseHp = if (campaignHp.fixed) {
            val hp = campaignHp.spawnHp(spec.tier, sourceWave)
            when (child?.role) {
                // A falling crate has just 2.6 seconds of counterplay, even in the last wave.
                ChildRole.CRATE -> minOf(hp * hpShare, 800_000f)
                ChildRole.COVER -> hp * hpShare
                else -> hp
            }
        } else {
            scaledSpawnHp(spec, sourceWave, hpShare)
        }
        val hasRegenShield = StageMutator.REGEN_SHIELD in stage.mutators
        val shieldRatio = if (hasRegenShield) maxOf(spec.shieldRatio, 0.35f) else spec.shieldRatio
        val shield = baseHp * shieldRatio
        // Keep one position draw per unit, including children whose coordinates are fixed.
        val positionRoll = rng.nextFloat()
        val x = xOverride?.coerceIn(-.88f, .88f) ?: gateSpawnX(spec, positionRoll)
        if (child == null && spec.codexId == "N17") lastAcidX = x
        val isBurrow = spec.layer == MoveLayer.BURROW
        val y = when (spec.layer) {
            MoveLayer.FLYING -> 0.20f
            MoveLayer.BURROW -> -0.02f
            MoveLayer.GROUND -> 0f
        }
        val spawnZ = zOverride.coerceIn(WALL_CONTACT_Z + radiusFor(spec.tier), SPAWN_Z + 0.06f)
        enemies.add(
            LiveEnemy(
                id = nextId++,
                spec = spec,
                x = x,
                z = spawnZ,
                y = y,
                hp = baseHp,
                maxHp = baseHp,
                shield = shield,
                maxShield = shield,
                blocksLeft = spec.blockCount,
                // A delayed second boss must never demand more armor breaks than there are
                // horde kills left. Without this cap the final five plates could be permanent.
                strippableDrStacks = if (mainRoute && spec.strippableFinalDrStacks > 0) {
                    val available = totalRunMonsters - totalSpawnedMonsters +
                        enemies.count { !it.isBoss && it.hp > 0f } + spawnedChildren.size
                    minOf(spec.strippableFinalDrStacks, available.coerceAtLeast(0))
                } else spec.strippableFinalDrStacks,
                blinkTimer = if (spec.blinkCooldown > 0f) spec.blinkCooldown else 0f,
                attackCooldown = if (spec.tier == EnemyTier.BOSS) spec.attackIntervalSec * 0.35f else 0.8f,
                bobPhase = rng.nextFloat() * (PI.toFloat() * 2f),
                burrowed = isBurrow,
                spawnAge = initialAge,
                enraged = spec.tier == EnemyTier.BOSS && modeConfig.mode != SortieMode.ENDLESS && elapsedSec >= BOSS_ENRAGE_TIME_SEC,
                enrageTimer = maxOf(0f, BOSS_ENRAGE_TIME_SEC - elapsedSec),
            ).also { unit ->
                unit.sourceWave = sourceWave
                unit.rewardEligible = rewardEligible
                if (child != null) {
                    unit.auxiliary = true
                    unit.alphaSplit = child.fromCrystal
                    unit.objectRole = child.role
                    unit.lifetime = child.lifetime
                    if (child.role == ChildRole.CRATE) unit.y = .36f
                    if (child.role == ChildRole.COVER) unit.abilityCd = 0f
                }
            }
        )
        val spawned = enemies.last()
        if (spec.tier == EnemyTier.BOSS && child == null) bossProbe?.spawn(spawned, elapsedSec)
        val tierScale = when (spec.tier) {
            EnemyTier.BOSS -> 2.4f
            EnemyTier.ELITE -> 1.6f
            EnemyTier.NORMAL -> 0.9f
        }
        emitVfx(VfxEvent(VfxKind.SPAWN, x, spawnZ, y = 0.02f, colorHex = factionColorHex(spec.faction), scale = tierScale))
        return spawned
    }

    private fun factionColorHex(f: Faction): Long = when (f) {
        Faction.SWARM -> 0xFF8CE02C
        Faction.SILICA -> 0xFF7B5CFF
        Faction.AEGIS -> 0xFF60A5FA
        Faction.VOID -> 0xFFF72585
    }

    fun setPriorityAim(x: Float, z: Float) {
        if (!running) return
        aimBeaconX = x.coerceIn(-0.92f, 0.92f)
        aimBeaconZ = z.coerceIn(WALL_Z + 0.08f, SPAWN_Z)
        aimBeaconLife = 9f
    }

    fun toggleSpeed() {
        speedMultiplier = if (speedMultiplier == 1) 2 else 1
    }

    fun summonMech(): Boolean {
        if (!mechEnabled || !running || mechCharge < 100f || mechActiveSec > 0f) return false
        mechCharge = 0f
        mechActiveSec = 20f
        mechFireCd = 0.25f
        mechDropAge = 0f
        tableShake = 1.0f
        // Shockwave pushback on landing!
        val mx = if (isCoop) -0.35f else 0f
        val mz = 0.68f
        val mech = StarportCatalog.cosmetics.firstOrNull { it.id == bonuses.mechId }
        val mechCol = mech?.bulletColorHex ?: 0xFFFF6B35
        effects.add(LiveEffect(nextId++, EffectKind.BOOM, mx, mz, radius = 0.72f, colorHex = mechCol, life = 0.70f, maxLife = 0.70f))
        effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, mx, mz, radius = 0.95f, colorHex = 0xFFFDE047, life = 0.55f, maxLife = 0.55f))
        emitVfx(VfxEvent(VfxKind.MECH_LAND, mx, mz, colorHex = mechCol, scale = 2.4f))
        enemies.forEach { e ->
            if (hypot(e.x - mx, e.z - mz) < 1.1f) {
                applyControl(e, ControlType.KNOCKBACK, 0.34f)
                applyControl(e, ControlType.STUN, if (bonuses.mechId == "mech_frost") 5.0f else 1.5f)
            }
            if (bonuses.mechId == "mech_helios" && applyControl(e, ControlType.PULL, .35f)) {
                e.x = (e.x * 0.35f).coerceIn(-0.6f, 0.6f)
                e.z = minOf(SPAWN_Z - 0.1f, e.z)
            }
            if (bonuses.mechId == "mech_fortune") {
                e.brokenTimer = maxOf(e.brokenTimer, negativeDuration(e, 6.0f)) // 破损: pierces absolute elemental immunity!
            }
            applyDamage(e, bonuses.atkFlat * 2.2f * computeMechChipMultiplier(e), ElementType.FIRE, "mech", allowProc = false)
            applyNonGemPercent(e, e.maxHp * (if (mech?.isPrismatic == true) .04f else .02f), ElementType.FIRE, "mech")
        }
        onFeedbackEvent?.invoke("★ ${mech?.name ?: "重型机甲"} 已空降战场（20s）！")
        return true
    }

    fun chargeMechFull() {
        mechCharge = 100f
    }

    fun sendCoopSignal(sigId: String) {
        if (!running || !isCoop) return
        val (x, z, text) = when (sigId) {
            "help_left" -> Triple(-0.48f, 1.35f, "◀ 支援左线")
            "help_right" -> Triple(0.48f, 1.35f, "支援右线 ▶")
            "focus_boss" -> {
                val boss = enemies.firstOrNull { it.isBoss }
                Triple(boss?.x ?: 0f, boss?.z ?: 2.0f, "◎ 集火首领")
            }
            else -> Triple(0.32f, 0.75f, "★ 配合漂亮!")
        }
        effects.add(LiveEffect(nextId++, EffectKind.PING, x, z, colorHex = 0xFFFACC15, life = 3.2f, maxLife = 3.2f))
        onFeedbackEvent?.invoke(text)
    }

    private fun clearBattlePrompts() {
        draftOptions = emptyList()
        draftPicksLeft = 0
        airdropRewards = emptyList()
        airdropPodActive = false
        activeSupplyPod = null
    }

    fun pauseBattle() {
        if (!running || overlay != BattleOverlay.NONE) return
        paused = true
        overlay = BattleOverlay.PAUSED
    }

    fun resumeBattle() {
        if (!running || overlay != BattleOverlay.PAUSED) return
        paused = false
        overlay = BattleOverlay.NONE
    }

    fun requestRetreatConfirm() {
        if (!running || (overlay != BattleOverlay.NONE && overlay != BattleOverlay.PAUSED)) return
        paused = true
        overlay = BattleOverlay.RETREAT_CONFIRM
    }

    fun cancelRetreatConfirm() {
        if (!running || overlay != BattleOverlay.RETREAT_CONFIRM) return
        overlay = BattleOverlay.PAUSED
    }

    fun openDraft(forceShowcase: Boolean = false) {
        val dMode = modeConfig.draftMode
        // Simulations can redeal an untouched hand. Never overwrite another prompt
        // or restore the first pick of a partially completed 4-pick-2 hand.
        if (!running || (overlay != BattleOverlay.NONE &&
            !(overlay == BattleOverlay.DRAFT && draftPicksLeft == dMode.pickCount))) return
        overlay = BattleOverlay.DRAFT
        paused = !isCoop
        coopDraftTimer = 10f
        draftPicksLeft = dMode.pickCount
        draftOptions = buildDraftChoices(forceShowcase || draftOpenedCount == 0, offerCount = dMode.offerCount)
        draftOpenedCount++
        hoverDraftIndex = 1.coerceAtMost(draftOptions.lastIndex)
    }

    // The HUD snapshot passes the actual list. A refresh or the first pick creates
    // a new one, even if the cards happen to be identical to those shown before.
    private fun currentHand(shown: List<DraftOption>) =
        running && overlay == BattleOverlay.DRAFT && draftPicksLeft > 0 && shown === draftOptions

    fun refreshDraft(): Boolean = refreshDraft(draftOptions)

    fun refreshDraft(shown: List<DraftOption>): Boolean {
        if (!currentHand(shown) || freeRefreshLeft <= 0) return false
        freeRefreshLeft--
        draftOptions = buildDraftChoices(false, offerCount = modeConfig.draftMode.offerCount)
        hoverDraftIndex = 1.coerceAtMost(draftOptions.lastIndex)
        return true
    }

    fun pickDraft(index: Int) {
        pickDraft(index, draftOptions)
    }

    fun pickDraft(index: Int, shown: List<DraftOption>): Boolean {
        if (!currentHand(shown)) return false
        val opt = shown.getOrNull(index) ?: return false
        // Retire this hand before applying effects, which may call feedback listeners.
        val remaining = draftPicksLeft - 1
        draftPicksLeft = 0
        draftOptions = emptyList()
        applyDraftOption(opt, allowSpecial42Overflow = modeConfig.draftMode == DraftMode.SPECIAL_4_2)
        selectedAffixes.add(opt.title)
        if (remaining > 0) {
            // The first pick can close branches or exhaust a shared quantity cap.
            draftOptions = shown.filterIndexed { i, card -> i != index && stillEligible(card) }
                .ifEmpty { buildDraftChoices(false, modeConfig.draftMode.offerCount - 1) }
        }
        if (draftOptions.isNotEmpty()) {
            draftPicksLeft = remaining
            hoverDraftIndex = 0
            onFeedbackEvent?.invoke("⚡ 已装配：${opt.title}（还可再选 $draftPicksLeft 项）")
        } else {
            overlay = BattleOverlay.NONE
            paused = false
            onFeedbackEvent?.invoke("⚡ 已装配：${opt.title}")
        }
        return true
    }

    fun openAirdrop(count: Int = 3) {
        if (!running || overlay != BattleOverlay.NONE) return
        activeSupplyPod = null
        overlay = BattleOverlay.AIRDROP
        airdropPodActive = true
        paused = !isCoop
        // Roll 1..5 distinct instant upgrades (Elite 1-3x roulette, Boss 3-5x super roulette jackpot!)
        val picks = mutableListOf<DraftOption>()
        repeat(count.coerceIn(1, 5)) {
            val next = buildDraftChoices(false).firstOrNull { cand -> picks.none { it.id == cand.id } }
            if (next != null) {
                picks.add(next)
                applyDraftOption(next)
                selectedAffixes.add("空投：${next.title}")
            }
        }
        airdropRewards = picks
    }

    /** Tap/pinch directly on a landed 3D Elite/Boss supply pod on the MR tabletop to open its roulette! */
    fun tryOpenSupplyPodAt(x: Float, z: Float): Boolean {
        val pod = activeSupplyPod ?: return false
        if (overlay != BattleOverlay.NONE) return false
        if (hypot(pod.x - x, pod.z - z) <= 0.44f) {
            openAirdrop(pod.rewardCount)
            return true
        }
        return false
    }

    /** Opens a landed 3D supply pod from the HUD quick button. */
    fun openPendingSupplyPod(): Boolean {
        val pod = activeSupplyPod ?: return false
        if (overlay != BattleOverlay.NONE) return false
        openAirdrop(pod.rewardCount)
        return true
    }

    fun claimAirdrop() {
        if (!running || overlay != BattleOverlay.AIRDROP) return
        overlay = BattleOverlay.NONE
        airdropPodActive = false
        airdropRewards = emptyList()
        paused = false
        onFeedbackEvent?.invoke("★ 空投强化已全部生效！")
    }

    /** Strict 4-way bullet conversion mutex gatekeeper (Physical Split ⊥ Fire ⊥ Ice ⊥ Electric). */
    fun isAllowedByBulletMutex(cardId: String): Boolean = when (gunBulletPath) {
        BulletPath.NONE -> cardId !in setOf("evo_fire_gun_plus", "evo_ice_gun_plus", "evo_ice_shards", "evo_elec_gun_plus")
        BulletPath.SPLIT -> cardId !in (BULLET_FIRE_BRANCH_IDS + BULLET_ICE_BRANCH_IDS + BULLET_ELEC_BRANCH_IDS) && cardId != "gun_split"
        BulletPath.FIRE -> cardId !in (BULLET_SPLIT_BRANCH_IDS + BULLET_ICE_BRANCH_IDS + BULLET_ELEC_BRANCH_IDS) && cardId != "evo_fire_gun"
        BulletPath.ICE -> cardId !in (BULLET_SPLIT_BRANCH_IDS + BULLET_FIRE_BRANCH_IDS + BULLET_ELEC_BRANCH_IDS) && cardId != "evo_ice_gun"
        BulletPath.ELECTRIC -> cardId !in (BULLET_SPLIT_BRANCH_IDS + BULLET_FIRE_BRANCH_IDS + BULLET_ICE_BRANCH_IDS) && cardId != "evo_elec_gun"
    }

    private fun eligibleEntry(entry: StarportSkillData.SkillUpgradeEntryDef): Boolean =
        StarportSkillData.isEntryEligible(
            entry, activeSkills, takenEntryIds, cardStacks, skillLevels, bonuses.gunResearchLevel,
        )

    private fun gunCapacityAvailable(id: String): Boolean = when (id) {
        "gun_burst", "gun_burst_plus" -> gunBurstDraftPicks < MAX_IN_RUN_BURST_PICKS && gunBurst < MAX_GUN_BURST
        "gun_volley", "gun_volley_plus" -> gunVolleyDraftPicks < MAX_IN_RUN_VOLLEY_PICKS && gunVolley < MAX_GUN_VOLLEY
        "gun_pierce", "gun_pierce_plus" -> gunPierce < 6
        "gun_ricochet" -> gunRicochet < 3
        "gun_pierce_ricochet" -> gunPierce < 6 && gunRicochet < 3
        "gun_explosive" -> !gunMagStorm
        "gun_magstorm" -> !gunExplosive
        else -> true
    }

    private fun canOfferGun(id: String): Boolean {
        val def = StarportSkillData.entryById[id]
        if (def != null && (!def.enabled || (cardStacks[id] ?: 0) >= def.maxStacks)) return false
        return isAllowedByBulletMutex(id) && gunCapacityAvailable(id)
    }

    private fun stillEligible(card: DraftOption): Boolean = when {
        card.id.startsWith("entry_") -> StarportSkillData.entryByName[card.title]?.let(::eligibleEntry) == true
        card.skillId == "gun" -> canOfferGun(card.id)
        else -> true
    }

    private fun buildDraftChoices(showcase: Boolean, offerCount: Int = 3): List<DraftOption> {
        val pool = mutableListOf<DraftOption>()
        val highTierCards = mutableListOf<DraftOption>()

        // ── 1. Gun Upgrade Tree (Max 3×3 in-run / 3×4 with Armor 齐射+1 gem; 4-Way Bullet Mutex + Explosive⊥MagStorm Mutex!) ──
        if (canOfferGun("gun_burst")) {
            pool.add(DraftOption("gun_burst", "gun", "双联点射 +1", "★ 磁轨质变", AppColors.rarityColor(7), 0xFFFACC15, "每发连射排数 +1（当前 ${gunBurst}→${gunBurst + 1}，局内上限 3 连发，乘法爆发）！", PreviewKind.SPLIT_CONE, "多排连发火力"))
        }
        if (gunCapacityAvailable("gun_volley")) {
            pool.add(DraftOption("gun_volley", "gun", "并行齐射 +1", "磁轨强化", AppColors.keplerAmber, 0xFFF2A93B, "同向齐射数量 +1（当前 ${gunVolley}→${gunVolley + 1}，局内最多+2，配齐射宝石满配 3×4）。", PreviewKind.SPLIT_CONE, "同向齐射"))
        }
        if (gunRapidFireTier < 1) {
            pool.add(DraftOption("gun_rapid", "gun", "高频速射 +10%", "磁轨射速", AppColors.amberBright, 0xFFFDE047, "脉冲磁轨枪射击频率提升 +10%（限 1 次，与冷却缩减叠乘）。", PreviewKind.SPLIT_CONE, "高频连射节奏"))
        }
        if (gunDmgTier < 3) {
            val hint = if (gunDmgTier == 0) "（解锁破片散射弹前置）" else ""
            pool.add(DraftOption("gun_dmg", "gun", "枪膛过载 +60%", "磁轨核心", AppColors.amberBright, 0xFFFFD166, "脉冲磁轨枪乘区B伤害 +60% 且弹道加粗$hint。", PreviewKind.SPLIT_CONE, "高能加粗弹道"))
        }
        // Physical Split branch (requires gunDmgTier >= 1, STRICTLY MUTUALLY EXCLUSIVE with Fire/Ice/Electric bullets!)
        if (gunBulletPath == BulletPath.NONE && gunDmgTier >= 1 && !gunSplit && gunElement == ElementType.PHYSICAL) {
            pool.add(DraftOption("gun_split", "gun", "破片散射弹", "★ 四选一·物理", AppColors.rarityColor(6), 0xFFFACC15, "命中散射 2 枚次级弹，每枚基础伤害为主弹的 40%，与属性弹互斥。", PreviewKind.SPLIT_CONE, "物理破片弹道", true))
        }
        if (gunBulletPath == BulletPath.SPLIT && gunSplit && !gunSplitQuad) {
            pool.add(DraftOption("gun_split_quad", "gun", "四向散射弹", "★ 物理质变", AppColors.rarityColor(7), 0xFFFDE047, "次级破片弹数量翻倍至 4 向散射，清屏怪海核心！", PreviewKind.SPLIT_CONE, "四向散射弹幕", true))
        }
        if (gunBulletPath == BulletPath.SPLIT && gunSplit && !gunSplitDmgBoost) {
            pool.add(DraftOption("gun_split_dmg", "gun", "破片强袭", "物理强化", AppColors.amberBright, 0xFFFACC15, "次级弹伤害 +100%，基础比例由主弹的 40% 提升至 80%。", PreviewKind.SPLIT_CONE, "破片倍伤"))
        }
        if (gunBulletPath == BulletPath.SPLIT && gunSplit && !gunAllDmgBoost) {
            pool.add(DraftOption("gun_all_dmg", "gun", "全弹增压", "★ 物理核心", AppColors.rarityColor(6), 0xFFFDE047, "主子弹与次级破片弹伤害同时 +100%！", PreviewKind.SPLIT_CONE, "全弹倍伤"))
        }
        // Fire Core (core_thermo 1★+) unlocks High-Explosive Rounds WITHOUT waiting for thermo to be learned! (MUTEX with gun_magstorm!)
        val hasFireCoreGate = coreEffectStar("core_thermo") >= 1
        if (gunBulletPath == BulletPath.SPLIT && gunSplit && !gunExplosive && !gunMagStorm && ("thermo" in activeSkills || hasFireCoreGate)) {
            val srcNote = if (hasFireCoreGate && "thermo" !in activeSkills) "火核专属前置激活" else "前置：破片散射+星火熔爆弹"
            pool.add(DraftOption("gun_explosive", "gun", "高爆弹头", "★ 磁轨进阶", AppColors.elemFire, 0xFFFF6B35, "每次命中爆炸 4 次，每次造成主弹 5% 的范围伤害（$srcNote，与磁涌冲击弹互斥）。", PreviewKind.FIRE_ARC, "枪弹高爆溅射", true))
        }
        // 磁涌冲击弹 (from final_unified.json: MUTEX with 高爆弹头!)
        if (!gunMagStorm && !gunExplosive && "arc" in activeSkills) {
            pool.add(DraftOption("gun_magstorm", "gun", "磁涌冲击弹", "★ 电系磁轨", AppColors.elemElectric, 0xFFA78BFA, "命中产生磁暴，造成攻击力 2% 的范围电伤并感电（前置：天穹雷矛，与高爆弹头互斥）。", PreviewKind.SKY_LOCK, "电磁磁暴溅射", true))
        }
        // Iconic "破片爆燃弹": split child bullets ALSO explode -> overlapping AOE boss-melt!
        if (gunBulletPath == BulletPath.SPLIT && gunSplit && gunExplosive && !gunSplitExplosive) {
            highTierCards.add(DraftOption("gun_split_explosive", "gun", "破片爆燃弹", "★ 物理终极", AppColors.rarityColor(7), 0xFFFF6B35, "次级弹命中也爆炸 4 次，每次按主弹伤害的 5% 结算。", PreviewKind.FIRE_ARC, "多重破片爆破", true))
        }
        if ("cryo" in activeSkills && gunPierce < 6) {
            pool.add(DraftOption("gun_pierce", "gun", "穿甲弹芯 +1", "磁轨词条", AppColors.keplerAmber, 0xFFCBD5E1, "磁轨枪穿透 +1 且伤害 +30%（前置：霜陨液氮锥，不改变子弹属性）。", PreviewKind.SPLIT_CONE, "贯穿弹道"))
        }
        if ("swarm_drone" in activeSkills && gunRicochet < 3) {
            pool.add(DraftOption("gun_ricochet", "gun", "壁面跳弹 +1", "磁轨词条", AppColors.factionAegis, 0xFF60A5FA, "子弹碰到场地任意一面墙时反弹，弹射次数 +1（前置：蜂巢巡航机）。", PreviewKind.WIDE_BLADE, "四壁反弹"))
        }
        for (id in GUN_EXTENSION_IDS) {
            val entry = StarportSkillData.entryById.getValue(id)
            if (!eligibleEntry(entry) || !gunCapacityAvailable(id)) continue
            pool.add(DraftOption(
                id, "gun", entry.name, "枪械 · 进阶", AppColors.keplerAmber, 0xFFFACC15,
                entry.description, entry.previewKind, entry.name, isEvolution = entry.isEvolution,
            ))
        }
        // Elemental Gun conversions: STRICT 4-way mutex (Fire ⊥ Ice ⊥ Electric ⊥ Physical Split — pick 1, other 3 NEVER appear again!)
        if (gunBulletPath == BulletPath.NONE && !gunSplit && gunElement == ElementType.PHYSICAL) {
            if ("thermo" in activeSkills) {
                highTierCards.add(DraftOption("evo_fire_gun", "gun", "赤炎焚烧弹", "★ 枪械·转火", AppColors.elemFire, 0xFFFF6B35, "磁轨枪转火系附带灼烧爆燃（保留枪攻，改用火系增伤，失去物理加成，锁定该弹道）。", PreviewKind.FIRE_ARC, "火系焚烧弹道", true))
            }
            if ("cryo" in activeSkills || "zero_field" in activeSkills) {
                highTierCards.add(DraftOption("evo_ice_gun", "gun", "霜凝寒冰弹", "★ 枪械·转冰", AppColors.elemIce, 0xFF4CC9F0, "磁轨枪转冰系附带冻伤与冻结（保留枪攻，改用冰系增伤，失去物理加成，锁定该弹道）。", PreviewKind.ICE_DOME, "冰系寒霜弹道", true))
            }
            if ("arc" in activeSkills) {
                highTierCards.add(DraftOption("evo_elec_gun", "gun", "雷弧脉冲弹", "★ 枪械·转电", AppColors.elemElectric, 0xFFA78BFA, "磁轨枪转电系附带麻痹破盾（保留枪攻，改用电系增伤，失去物理加成，锁定该弹道）。", PreviewKind.SKY_LOCK, "电系雷弧弹道", true))
            }
        }
        // Exclusive follow-ups ONLY for the already-locked Elemental Bullet path!
        if (gunBulletPath == BulletPath.ICE && !evoIceShards) {
            highTierCards.add(DraftOption("evo_ice_shards", "gun", "碎霜飞棱", "★ 枪械·冰弹", AppColors.elemIce, 0xFF7DD3FC, "命中冻结目标散发 4 枚小冰片，每枚按攻击力 10% 计算，受冰伤加成。", PreviewKind.ICE_DOME, "冻结碎霜散射", true))
        }
        if (gunElementTier < 1) {
            when (gunBulletPath) {
                BulletPath.FIRE -> if ("thermo" in activeSkills) {
                    highTierCards.add(DraftOption("evo_fire_gun_plus", "gun", "炽焰爆燃弹", "★ 枪械·火进阶", AppColors.elemFire, 0xFFFF6B35, "赤炎焚烧弹专属强化：枪伤 +45%，命中爆炸 4 次，每次造成主弹 5% 的范围伤害并延长灼烧。", PreviewKind.FIRE_ARC, "爆燃火弹溅射", true))
                }
                BulletPath.ICE -> if ("cryo" in activeSkills || "zero_field" in activeSkills) {
                    highTierCards.add(DraftOption("evo_ice_gun_plus", "gun", "绝寒冰陨弹", "★ 枪械·冰进阶", AppColors.elemIce, 0xFF4CC9F0, "霜凝寒冰弹专属强化：枪伤 +45%，冻结概率翻倍并叠加双层冻伤！", PreviewKind.ICE_DOME, "绝寒冰弹深冻", true))
                }
                BulletPath.ELECTRIC -> if ("arc" in activeSkills) {
                    highTierCards.add(DraftOption("evo_elec_gun_plus", "gun", "超载雷弧弹", "★ 枪械·电进阶", AppColors.elemElectric, 0xFFA78BFA, "雷弧脉冲弹专属强化：枪伤 +45%，命中触发连锁电弧，提升麻痹概率，破盾加成从 +55% 升至 +110%！", PreviewKind.SKY_LOCK, "超载电弧弹道", true))
                }
                else -> Unit
            }
        }

        // ── 2. Active Skills Pool: 100% Data-Driven from StarportSkillData (final_unified.json -> in_run_upgrades, NO Super-Weapon / Skill Fusion system!) ──
        val allSkills = listOf(
            DraftOption("thermo", "thermo", "星火熔爆弹", "全空 · 火系爆破", AppColors.elemFire, 0xFFFF6B35, "【全空】直接命中造成冲击，另按主体基础伤害的 10% 范围爆炸。", PreviewKind.FIRE_ARC, "星火熔爆落区"),
            DraftOption("cryo", "cryo", "霜陨液氮锥", "全空 · 冰系控场", AppColors.elemIce, 0xFF4CC9F0, "【全空】穿透直线敌军并冻结精英/首领，解锁磁轨枪穿甲弹芯。", PreviewKind.ICE_DOME, "液氮贯穿路径"),
            DraftOption("zero_field", "zero_field", "极寒霜域", "地面 · 寒霜控场", AppColors.elemIce, 0xFF4CC9F0, "【仅限地面】在战场展开六边形极寒霜域，持续减速并深度冻结地面怪潮。", PreviewKind.ICE_DOME, "六边形霜冻领域"),
            DraftOption("napalm", "napalm", "赤焰火油瓶", "地面 · 火海灼烧", AppColors.elemFire, 0xFFFF6B35, "【仅限地面】投掷火油瓶制造持久灼烧火海，附带重伤与百分比燃伤。", PreviewKind.FIRE_ARC, "火海抛物落区"),
            DraftOption("arc", "arc", "天穹雷矛", "全空 · 破盾落雷", AppColors.elemElectric, 0xFFA78BFA, "【全空】召唤天穹雷矛直劈破盾并连锁感电，解锁核电裂矛分支。", PreviewKind.SKY_LOCK, "天降穿刺雷矛"),
            DraftOption("crawler", "crawler", "铁壁碾压车", "地面 · 碾压击退", AppColors.elemPhysical, 0xFFCBD5E1, "【仅限地面】重装碾压战车沿超长主道冲锋击退，按独立词条树解锁焦土与重装升级。", PreviewKind.CRAWLER_LANE, "中路碾压通道"),
            DraftOption("orbital_laser", "orbital_laser", "天眼追踪束", "全空 · 天基聚焦", AppColors.elemEnergy, 0xFFFDE047, "【全空】从轨道垂降高能聚焦光束，持续锁杀精英、Boss与空中目标。", PreviewKind.SKY_LOCK, "天基聚焦光柱"),
            DraftOption("singularity", "singularity", "引力飓风眼", "全空 · 巡航牵引", AppColors.elemWind, 0xFF2DD4BF, "风眼缓慢巡航，持续伤害、减速并牵引地面和空中目标，6 级后牵引增强。", PreviewKind.VORTEX_PULL, "全图巡航拉后风涡"),
            DraftOption("quantum_orb", "quantum_orb", "雷霆弹跳球", "全空 · 连锁电球", AppColors.elemElectric, 0xFFA78BFA, "【全空】在地面与飞行敌群之间高速弹射 5+ 次造成连锁感电伤害。", PreviewKind.ICE_DOME, "链式弹跳电域"),
            DraftOption("swarm_drone", "swarm_drone", "蜂巢巡航机", "全空 · 专克空军", AppColors.factionAegis, 0xFF60A5FA, "【全空】派出多架蜂巢巡航机高速扫荡，对飞行怪额外 +50% 伤害。", PreviewKind.WIDE_BLADE, "低空巡航拦截"),
            DraftOption("vibro_blade", "vibro_blade", "疾风月牙斩", "全空 · 宽幅击退", AppColors.elemWind, 0xFF2DD4BF, "【全空】发射宽幅月牙风刃成排穿透并击退地面与低空怪潮。", PreviewKind.WIDE_BLADE, "宽幅击退月牙刃"),
            DraftOption("antimatter", "antimatter", "裂星光刃束", "全空 · 贯穿激光", AppColors.elemEnergy, 0xFFFDE047, "【全空】释放贯穿全图纵深的宽幅光刃激光，6级杀怪禁止分裂。", PreviewKind.CRAWLER_LANE, "贯穿能量光刃"),
            DraftOption("star_barrage", "star_barrage", "星舰天火雨", "全空 · 轨道重炮", AppColors.elemPhysical, 0xFFFF6B35, "【全空】轨道连续投射重型高爆弹幕，按独立词条树解锁精准轰炸与高爆压制。", PreviewKind.FIRE_ARC, "三连天火落区"),
        )

        val slotsFull = activeSkills.size >= MAX_ACTIVE_SKILLS
        val learnableCards = mutableListOf<DraftOption>()
        val upgradeCards = mutableListOf<DraftOption>()

        allSkills.forEach { sk ->
            // STRICT meta-level unlock gate: locked skills NEVER appear in-battle!
            if (!StarportCatalog.isSkillUnlocked(commanderLevel, sk.skillId)) return@forEach
            val owned = sk.skillId in activeSkills
            if (owned) {
                // STRICT learn-before-upgrade + 100% Data-Driven DAG from StarportSkillData (exact pre/mut/Lv.2..31 gates!)
                // Apply all gates before drawing, without privileging configuration order.
                StarportSkillData.entriesBySkill[sk.skillId].orEmpty().filter(::eligibleEntry).forEach { entry ->
                    val card = sk.copy(
                        id = "entry_${sk.skillId}::${entry.name}",
                        title = entry.name,
                        tag = if (entry.isEvolution) "★ ${sk.title} · 高阶" else "${sk.title} · 词条",
                        description = entry.description,
                        isEvolution = entry.isEvolution,
                        isNewLearn = false,
                    )
                    if (entry.isEvolution) highTierCards.add(card) else upgradeCards.add(card)
                }
                val curTier = skillRunTier[sk.skillId] ?: 1
                upgradeCards.add(
                    sk.copy(
                        id = "${sk.id}_up",
                        title = "${sk.title} · 增幅",
                        tag = "强化 Lv.${curTier}→${curTier + 1}",
                        description = "【已学习技能增幅】伤害加成 +${SKILL_TIER_DAMAGE_PERCENT}%，冷却 -${SKILL_TIER_COOLDOWN_PERCENT}%（阶数减冷却上限 ${MAX_TIER_COOLDOWN_PERCENT}%）。",
                        isNewLearn = false,
                    )
                )
            } else if (!slotsFull) {
                // STRICT 4-slot cap: unlearned skills only appear while slots < 4, explicitly titled "学习 · XXX"!
                learnableCards.add(
                    sk.copy(
                        id = "learn_${sk.id}",
                        title = "学习 · ${sk.title}",
                        tag = "★ 学习新技能 (${activeSkills.size}/$MAX_ACTIVE_SKILLS 槽)",
                        description = "【学习新技能】习得后立即激活自动释放，并解锁其后续词条与高阶分支。",
                        isNewLearn = true,
                    )
                )
            }
        }

        // Rule 4: Prismatic Core weight multiplier (+10%..+50%) + Meta-guided preference!
        val preferredSkillId = StarportCatalog.cosmetics.firstOrNull { it.id == bonuses.coreSkinId }?.coreSkillId
        val preferredElem = listOf(
            ElementType.FIRE to bonuses.fireDmgBonus,
            ElementType.ICE to bonuses.iceDmgBonus,
            ElementType.ELECTRIC to bonuses.electricDmgBonus,
            ElementType.WIND to bonuses.windDmgBonus,
            ElementType.ENERGY to bonuses.energyDmgBonus,
        ).maxByOrNull { it.second }?.takeIf { it.second >= 0.12f }?.first

        fun List<DraftOption>.weightedShuffle(): List<DraftOption> =
            // Exponential race: sample without replacement in proportion to weight.
            // A 1% entry has one hundredth the weight of a 100% card in the same group.
            this.map { opt ->
                val skElem = StarportCatalog.skillMap[opt.skillId]?.element
                val coreBoost = if (opt.skillId == preferredSkillId || bonuses.perSkillCoreDmgBonus.containsKey(opt.skillId)) 0.35f else 0f
                val gemBoost = if (skElem != null && skElem == preferredElem) 0.24f else 0f
                val prismWeight = bonuses.prismaticCoreWeights[opt.skillId]
                    ?: if (opt.skillId == bonuses.prismaticCoreSkillId) bonuses.prismaticDraftWeightBonus else 0f
                val prismMul = 1f + prismWeight
                val entryId = if (opt.id.startsWith("entry_")) {
                    StarportSkillData.entryByName.getValue(opt.title).id
                } else opt.id
                val weight = StarportSkillData.draftWeight(entryId) * (1.0 + coreBoost + gemBoost) * prismMul
                opt to (ln1p(-draftRng.nextDouble()) / weight)
            }.sortedByDescending { it.second }.map { it.first }

        val filteredPool = pool.filter { canOfferGun(it.id) }
        val filteredHighTier = highTierCards.filter { it.skillId != "gun" || canOfferGun(it.id) }

        val result = mutableListOf<DraftOption>()
        // Share the limited opening hand between cores before assigning second/third cards.
        // An unlearned skill only has a learn card. Its upgrades still require activation.
        if (draftOpenedCount == 0) {
            val guaranteeSkills = bonuses.prismaticCoreGuarantees.ifEmpty {
                if (bonuses.coreTier == CoreTier.PRISMATIC && bonuses.coreStar >= 5 && bonuses.prismaticCoreSkillId != null) {
                    setOf(bonuses.prismaticCoreSkillId)
                } else emptySet()
            }
            val skills = guaranteeSkills + bonuses.prismaticCoreWeights.keys
            val available = learnableCards + filteredHighTier + upgradeCards
            for (round in 1..3) {
                for (gSkill in skills) {
                    if (result.size >= offerCount) break
                    if (round == 3 && gSkill !in guaranteeSkills) continue
                    available.filter { it.skillId == gSkill && result.none { r -> r.id == it.id } }
                        .weightedShuffle().firstOrNull()
                        ?.let { result.add(it) }
                }
            }
        }
        // First draft (0 skills learned): guarantee 2 fresh "学习 · XXX" choices + 1 Gun core upgrade!
        // 5★ Fire Core guarantees "学习 · 星火熔爆弹" appears on first draft!
        if (activeSkills.isEmpty() && learnableCards.isNotEmpty()) {
            if (result.size < offerCount && coreEffectStar("core_thermo") >= 5) {
                learnableCards.firstOrNull { it.skillId == "thermo" && result.none { r -> r.id == it.id } }?.let { result.add(it) }
            }
            learnableCards.filter { c -> result.none { it.id == c.id } }.weightedShuffle()
                .take((2 - result.size).coerceAtLeast(0))
                .forEach { result.add(it) }
            val gunPick = filteredPool.firstOrNull { it.id == "gun_dmg" }
                ?: filteredPool.weightedShuffle().firstOrNull()
            if (gunPick != null && result.size < offerCount) result.add(gunPick)
        }

        // Rule 1: Special 4-Pick-2 mode while holding 3 active skills (< 4 not locked!) can offer 2 initial learn cards in one hand!
        if (offerCount >= 4 && !slotsFull && activeSkills.size == MAX_ACTIVE_SKILLS - 1 && learnableCards.size >= 2) {
            learnableCards.filter { c -> result.none { it.id == c.id } }.weightedShuffle()
                .take(2)
                .forEach { if (result.size < offerCount) result.add(it) }
        }

        // Guarantee at least 1 unlocked High-Tier DAG / Elemental bullet card whenever prerequisites are met!
        if (result.size < offerCount && filteredHighTier.isNotEmpty()) {
            filteredHighTier.weightedShuffle().firstOrNull { c -> result.none { it.id == c.id } }?.let { result.add(it) }
        }
        // When slots are not full yet, gently ensure at least 1 learnable skill card appears so players can build their 4-skill kit
        if (result.size < offerCount && !slotsFull && learnableCards.isNotEmpty() && result.none { it.isNewLearn }) {
            learnableCards.weightedShuffle().firstOrNull { c -> result.none { it.id == c.id } }?.let { result.add(it) }
        }
        val combined = (filteredPool + filteredHighTier + upgradeCards + learnableCards)
            .filter { cand -> isAllowedByBulletMutex(cand.id) && result.none { it.id == cand.id } }
            .weightedShuffle()
        for (opt in combined) {
            if (result.size >= offerCount) break
            result.add(opt)
        }
        @Suppress("UNUSED_EXPRESSION") showcase
        return result.filter { isAllowedByBulletMutex(it.id) }
    }

    private fun applyDraftOption(opt: DraftOption, allowSpecial42Overflow: Boolean = false) {
        if (!isAllowedByBulletMutex(opt.id)) return
        cardStacks[opt.id] = (cardStacks[opt.id] ?: 0) + 1
        takenEntryIds.add(opt.id)
        when (opt.id) {
            "gun_burst", "gun_burst_plus" -> if (gunCapacityAvailable(opt.id)) {
                gunBurstDraftPicks++
                gunBurst = (gunBurst + 1).coerceAtMost(MAX_GUN_BURST)
            }
            "gun_volley", "gun_volley_plus" -> if (gunCapacityAvailable(opt.id)) {
                gunVolleyDraftPicks++
                gunVolley = (gunVolley + 1).coerceAtMost(MAX_GUN_VOLLEY)
            }
            "gun_rapid" -> gunRapidFireTier = (gunRapidFireTier + 1).coerceAtMost(1)
            "gun_dmg" -> { gunDmgTier = (gunDmgTier + 1).coerceAtMost(3); gunDmgMul += 0.60f }
            "gun_split" -> if (gunBulletPath == BulletPath.NONE) {
                gunSplit = true
                gunBulletPath = BulletPath.SPLIT
                onFeedbackEvent?.invoke("✦ 已锁定【破片散射弹】（火/冰/电元素弹道本局不再出现）")
            }
            "gun_split_quad" -> if (gunBulletPath == BulletPath.SPLIT) gunSplitQuad = true
            "gun_split_dmg" -> if (gunBulletPath == BulletPath.SPLIT) gunSplitDmgBoost = true
            // computeGunShotBaseDamage reads this flag once for both the primary shot and fragments.
            "gun_all_dmg" -> if (gunBulletPath == BulletPath.SPLIT) gunAllDmgBoost = true
            "gun_explosive" -> if (gunBulletPath == BulletPath.SPLIT && !gunMagStorm) gunExplosive = true
            "gun_magstorm" -> if (!gunExplosive) gunMagStorm = true
            "gun_split_explosive" -> if (gunBulletPath == BulletPath.SPLIT) gunSplitExplosive = true
            "gun_explosive_dmg", "gun_explosive_area" -> Unit // Applied on splash, not to direct damage.
            "gun_pierce_ricochet" -> {
                gunPierce = (gunPierce + 1).coerceAtMost(6)
                gunRicochet = (gunRicochet + 1).coerceAtMost(3)
            }
            "gun_pierce", "gun_pierce_plus" -> { gunPierce = (gunPierce + 1).coerceAtMost(6); gunDmgMul += 0.30f }
            "gun_ricochet" -> gunRicochet = (gunRicochet + 1).coerceAtMost(3)
            "thermo_burst" -> thermoBurst = true
            "crawler_combo" -> crawlerCombo = true
            "evo_fire_gun" -> if (gunBulletPath == BulletPath.NONE) {
                gunElement = ElementType.FIRE
                gunBulletPath = BulletPath.FIRE
                gunDmgMul += 0.25f
                onFeedbackEvent?.invoke("🔥 已锁定【赤炎焚烧弹】（寒冰/雷弧/破片散射弹道本局不再出现）")
            }
            "evo_ice_gun" -> if (gunBulletPath == BulletPath.NONE) {
                gunElement = ElementType.ICE
                gunBulletPath = BulletPath.ICE
                gunDmgMul += 0.25f
                onFeedbackEvent?.invoke("❄ 已锁定【霜凝寒冰弹】（焚烧/雷弧/破片散射弹道本局不再出现）")
            }
            "evo_elec_gun" -> if (gunBulletPath == BulletPath.NONE) {
                gunElement = ElementType.ELECTRIC
                gunBulletPath = BulletPath.ELECTRIC
                gunDmgMul += 0.25f
                onFeedbackEvent?.invoke("⚡ 已锁定【雷弧脉冲弹】（焚烧/寒冰/破片散射弹道本局不再出现）")
            }
            "evo_ice_shards" -> if (gunBulletPath == BulletPath.ICE) evoIceShards = true
            "evo_fire_gun_plus" -> if (gunBulletPath == BulletPath.FIRE) {
                gunElementTier = 1
                gunDmgMul += 0.45f
            }
            "evo_ice_gun_plus" -> if (gunBulletPath == BulletPath.ICE) {
                gunElementTier = 1
                gunDmgMul += 0.45f
            }
            "evo_elec_gun_plus" -> if (gunBulletPath == BulletPath.ELECTRIC) {
                gunElementTier = 1
                gunDmgMul += 0.45f
            }
            else -> {
                if (opt.id.startsWith("entry_") && "::" in opt.id) {
                    val parts = opt.id.removePrefix("entry_").split("::", limit = 2)
                    if (parts.size == 2) {
                        applyNamedSkillEntry(parts[0], parts[1])
                        skillRunTier[parts[0]] = (skillRunTier[parts[0]] ?: 1) + 1
                    }
                } else {
                    val maxAllowed = if (allowSpecial42Overflow) MAX_ACTIVE_SKILLS + 1 else MAX_ACTIVE_SKILLS
                    if (opt.skillId !in activeSkills && activeSkills.size < maxAllowed) {
                        activeSkills.add(opt.skillId)
                        cooldowns[opt.skillId] = 0.25f
                        skillRunTier[opt.skillId] = 1
                        // Immediately activate any equipped Gen 2–7 Core instant entry grants for this newly learned skill!
                        grantCoreBonusEntriesForSkill(opt.skillId)
                    } else if (opt.skillId in activeSkills) {
                        skillRunTier[opt.skillId] = (skillRunTier[opt.skillId] ?: 1) + 1
                    }
                }
            }
        }
    }

    /** Executes Gen 2–7 Core instant entry grants the moment [skillId] activates (at 0:00 or upon drafting!). */
    private fun grantCoreBonusEntriesForSkill(skillId: String) {
        val poolsForSkill = bonuses.coreGrantedEntriesBySkill[skillId].orEmpty()
        if (poolsForSkill.isEmpty()) return
        poolsForSkill.forEach { entryPool ->
            // Core gifts ignore draft prerequisites but share retirement and stack limits.
            val valid = entryPool.filter { name ->
                val def = StarportSkillData.entryByName[name] ?: StarportSkillData.entryById[name]
                def == null || (def.enabled && (cardStacks[def.id] ?: 0) < def.maxStacks)
            }
            if (valid.isEmpty()) return@forEach
            val chosen = valid.filter { it !in skillEntries }.ifEmpty { valid }.random(draftRng)
            applyNamedSkillEntry(skillId, chosen)
            grantedCoreEntries.add("$skillId:$chosen")
            selectedAffixes.add("★ 核心赐予：[$chosen]")
        }
    }

    /** Data-driven gameplay execution for ALL 160 original renamed StarportSkillData entries & Gen 2–7 Core grants! */
    private fun applyNamedSkillEntry(skillId: String, entryName: String) {
        skillEntries.add(entryName)
        fun addDmg(v: Float, id: String = skillId) {
            if (v != 0f) coreEntrySkillDmgMul[id] = (coreEntrySkillDmgMul[id] ?: 1f) + v
        }
        fun mulCd(v: Float, id: String = skillId) {
            if (v != 1f) coreEntrySkillCdMul[id] = (coreEntrySkillCdMul[id] ?: 1f) * v
        }
        fun addRad(v: Float) { if (v != 0f) coreEntrySkillRadiusMul[skillId] = (coreEntrySkillRadiusMul[skillId] ?: 1f) + v }
        fun addCnt(v: Int) { if (v != 0) coreEntrySkillExtraCount[skillId] = (coreEntrySkillExtraCount[skillId] ?: 0) + v }
        fun addPierce(v: Int) { if (v != 0) coreEntrySkillExtraPierce[skillId] = (coreEntrySkillExtraPierce[skillId] ?: 0) + v }
        fun addDur(v: Float) { if (v != 0f) coreEntrySkillDurBonus[skillId] = (coreEntrySkillDurBonus[skillId] ?: 0f) + v }
        fun addKb(v: Float) { if (v != 0f) coreEntrySkillKbMul[skillId] = (coreEntrySkillKbMul[skillId] ?: 1f) + v }

        val def = StarportSkillData.entryByName[entryName] ?: StarportSkillData.entryById[entryName]
        if (def != null) {
            takenEntryIds.add(def.id)
            cardStacks[def.id] = (cardStacks[def.id] ?: 0) + 1
            when (def.id) {
                "gun_dmg" -> { gunDmgTier = (gunDmgTier + 1).coerceAtMost(3); gunDmgMul += 0.60f; return }
                "gun_explosive" -> if (!gunMagStorm) gunExplosive = true
                "gun_split_explosive" -> gunSplitExplosive = true
                "thermo_burst" -> thermoBurst = true
                "crawler_combo" -> crawlerCombo = true
            }
            if (def.isEvolution) {
                cooldowns[skillId] = minOf(cooldowns[skillId] ?: 0.5f, 0.35f)
            }
            val meta = skillLevels[skillId] ?: 0
            val skipPenalty = when (def.id) {
                "thermo_burst", "arc_split", "orb_double" -> meta >= 10
                "cryo_burst" -> true // A per-cone multiplier, never an additive damage bonus.
                "crawler_combo", "blade_combo" -> meta >= 6
                "zero_dur" -> meta >= 31
                "blade_volley" -> meta >= 18
                else -> false
            }
            // Bonuses scoped to a particular hit, fragment or field are paid by that effect only.
            val conditional = when (def.id) {
                "barrage_center", "barrage_nuke_dmg", "zero_core", "laser_focus", "crawler_vuln",
                "arc_chase", "arc_particle", "arc_boom_dmg", "arc_matrix_dmg", "arc_matrix_dur",
                "orb_boom_para", "thermo_impact", "thermo_dmg", "napalm_burn_dmg", "napalm_pool_dmg",
                "napalm_sulfur", "napalm_double", "cryo_mini_dmg", "blade_frost_wave" -> true
                else -> false
            }
            if (!skipPenalty && !conditional) addDmg(def.dmgAdd)
            mulCd(def.cdMul)
            when (def.id) {
                "arc_cd_pair" -> mulCd(def.cdMul, "quantum_orb")
                "zero_cd_pair" -> mulCd(def.cdMul, "cryo")
                "beam_energy_pair" -> addDmg(def.dmgAdd, "orbital_laser")
                "laser_elec_pair", "orb_elec_pair" -> addDmg(def.dmgAdd, "arc")
            }
            if (def.id != "arc_boom_area") addRad(def.radiusAdd)
            if (def.id != "cryo_burst") addCnt(def.extraCount)
            addPierce(def.extraPierce)
            when (def.id) {
                "drone_stun", "drone_dur", "drone_hover", "wind_dur", "arc_matrix_dur", "orb_para",
                "cryo_freeze", "crawler_slow", "thermo_burn", "barrage_nuke_dur" -> Unit
                else -> addDur(def.durAdd)
            }
            addKb(def.kbAdd)
            return
        }
        // Fallback for any custom alias
        if (entryName == "枪膛过载") {
            gunDmgTier = (gunDmgTier + 1).coerceAtMost(3)
            gunDmgMul += 0.60f
        } else {
            addDmg(0.35f)
        }
    }

    // CombatBonuses carries effect sources only. Single-source inputs support scripted battles.
    private fun coreEffectStar(id: String): Int = bonuses.equippedCoreStars[id]
        ?: if (bonuses.coreSkinId == id) bonuses.coreStar else 0

    internal fun hasSkin(id: String): Boolean =
        id == bonuses.commanderSkinId || id in bonuses.equippedRegularSkinIds || id in bonuses.equippedPrismaticSkinIds

    internal fun skinStar(id: String): Int =
        (bonuses.equippedSkinStars[id] ?: if (id == bonuses.commanderSkinId) bonuses.commanderSkinStar else 1).coerceIn(1, 5)

    /** Advance combat simulation by real frame delta [rawDt] seconds. */
    fun step(rawDt: Float) {
        val dt = rawDt.coerceIn(0f, 0.05f)
        commanderRecoil = maxOf(0f, commanderRecoil - dt * 5.8f)
        muzzleFlash = maxOf(0f, muzzleFlash - dt * 10.5f)
        allyRecoil = maxOf(0f, allyRecoil - dt * 5.8f)
        mercLeftRecoil = maxOf(0f, mercLeftRecoil - dt * 5.2f)
        mercRightRecoil = maxOf(0f, mercRightRecoil - dt * 5.2f)
        mechRecoil = maxOf(0f, mechRecoil - dt * 5.0f)
        wallHitFlash = maxOf(0f, wallHitFlash - dt * 3.8f)
        commanderPulse = maxOf(0f, commanderPulse - dt * 1.4f)
        tableShake = maxOf(0f, tableShake - dt * 3.6f)
        if (mechActiveSec > 0f && mechDropAge < 1f) {
            mechDropAge = minOf(1f, mechDropAge + dt * 2.8f)
        }

        if (!running) {
            elapsedSec += dt
            return
        }

        // Non-blocking 10s co-op auto-draft countdown
        if (isCoop && overlay == BattleOverlay.DRAFT) {
            coopDraftTimer -= dt
            if (coopDraftTimer <= 0f) pickDraft(hoverDraftIndex)
        }
        if (paused) return

        val sdt = dt * speedMultiplier
        elapsedSec += sdt
        if (isCoop && allyAiTakeover) {
            allyReconnectSec = maxOf(0f, allyReconnectSec - dt)
        }
        if (aimBeaconLife > 0f) {
            aimBeaconLife -= dt
            if (aimBeaconLife <= 0f) { aimBeaconX = null; aimBeaconZ = null }
        }

        // 1. Regular waves use battle time. Elites and bosses retain their own match clock.
        advanceWaveClock(sdt)
        if (modeConfig.mode == SortieMode.ENDLESS) {
            if (elapsedSec >= nextEndlessEliteSec) {
                nextEndlessEliteSec += ELITE_SPAWN_TIME_SEC
                spawnUnit(stage.eliteId.ifEmpty { "sw_brood" })
                onFeedbackEvent?.invoke("⚠ ${formatClock(elapsedSec)} 精英降临！")
            }
            if (elapsedSec >= nextEndlessBossSec) {
                nextEndlessBossSec += BOSS_SPAWN_TIME_SEC
                val boss = spawnUnit(stage.bossId.ifEmpty { "sw_boss_queen" })
                emitVfx(VfxEvent(VfxKind.BOSS_WARN, boss.x, boss.z, colorHex = 0xFFF72585, scale = 1.6f))
                onFeedbackEvent?.invoke("♛ ${formatClock(elapsedSec)} 无尽首领降临！")
            }
        } else {
            spawnMilestone()
        }

        if (wave == maxWaves && !isCoop && modeConfig.mode == SortieMode.CAMPAIGN && elapsedSec >= 900f) {
            val boosted = CampaignHp.sustainedFire(elapsedSec)
            if (boosted > sustainedFire) {
                sustainedFire = boosted
                onFeedbackEvent?.invoke("终波集火 · 常规伤害 ×$boosted，百分比伤害不变")
            }
        }
        val maxActive = if (nextEventIndex < eventPlan.size) activeLimit - 1 else activeLimit
        if (waveQueue.isNotEmpty()) {
            spawnCooldown -= sdt
            if (spawnCooldown <= 0f && enemies.size < maxActive) {
                val burst = when {
                    // Spread the tutorial horde over more portal cycles. Preserve every spawn and XP.
                    teachingRoute && wave >= 7 -> minOf(2, waveQueue.size)
                    wave >= 15 && waveQueue.size >= 4 -> 4
                    wave >= 11 && waveQueue.size >= 3 -> 3
                    wave >= 7 && waveQueue.size >= 2 -> 2
                    else -> 1
                }
                repeat(burst) {
                    if (waveQueue.isNotEmpty() && enemies.size < maxActive) {
                        deployMinion(waveQueue.removeFirst())
                    }
                }
                spawnCooldown = spawnIntervalForWave(wave)
            }
        } else if (fieldEmpty() && modeConfig.mode != SortieMode.ENDLESS &&
            wave >= maxWaves && nextEventIndex == eventPlan.size &&
            (level >= MAX_RUN_LEVEL || xp < xpNeed)) {
            finish(victory = true)
            return
        }

        // 2. Wall auto-repair + Invincibility/Infinite-Firepower timers + Base Defense Lv.9/27 Mine & Lv.99/108 White Phosphorus!
        if (critHealCd > 0f) critHealCd = maxOf(0f, critHealCd - sdt)
        if (wallInvincibleTimer > 0f) wallInvincibleTimer = maxOf(0f, wallInvincibleTimer - sdt)
        if (infiniteFirepowerTimer > 0f) infiniteFirepowerTimer = maxOf(0f, infiniteFirepowerTimer - sdt)
        if (meatGrinderCd > 0f) meatGrinderCd = maxOf(0f, meatGrinderCd - sdt)
        if (openingMineArmed && enemies.any { it.hp > 0f && !it.burrowed && !it.isFlying && it.z <= 0.62f }) {
            openingMineArmed = false
            val trig = enemies.first { it.hp > 0f && !it.burrowed && !it.isFlying && it.z <= 0.62f }
            emitCoalescedBoom(trig.x, trig.z, radius = 0.72f, colorHex = 0xFFFF6B35, life = 0.58f, vfxScale = 2.0f)
            enemies.forEach { e ->
                if (!e.isFlying && e.z <= 0.96f) {
                    applyDamage(e, effectiveAtk() * 9.0f, ElementType.FIRE, "wall_mine", allowProc = false)
                    applyControl(e, ControlType.KNOCKBACK, 0.28f)
                }
            }
            if (bonuses.defenseSkillLevel >= 27) {
                pools.emitCast(LivePool(nextId++, trig.x, WALL_Z + 0.28f, radius = 0.56f, kind = PoolKind.FIRE, life = 5.0f, maxLife = 5.0f, dps = effectiveAtk() * 3.50f, hitsFlying = false))
            }
            onFeedbackEvent?.invoke("💣 基地防线 Lv.9 爆破地雷触发（900% 范围爆破${if (bonuses.defenseSkillLevel >= 27) " + 5s 燃区" else ""}）！")
        }
        if (bonuses.defenseSkillLevel >= 99) {
            phosphorusTickCd -= sdt
            if (phosphorusTickCd <= 0f) {
                phosphorusTickCd = 2.0f
                enemies.forEach { e ->
                    if (!e.isFlying && !e.burrowed && e.z <= 0.78f) {
                        applyDamage(e, effectiveAtk() * 0.35f, ElementType.FIRE, "napalm", allowProc = false)
                    }
                }
            }
            if (bonuses.defenseSkillLevel >= 108) {
                phosphorusBlastCd -= sdt
                if (phosphorusBlastCd <= 0f) {
                    phosphorusBlastCd = 4.0f
                    val front = enemies.filter { !it.isFlying && !it.burrowed && it.z <= 0.86f }
                    if (front.isNotEmpty()) {
                        emitCoalescedBoom(0f, WALL_Z + 0.36f, radius = 0.65f, colorHex = 0xFFFF6B35, life = 0.36f, vfxScale = 1.4f)
                        front.forEach { e ->
                            applyDamage(e, effectiveAtk() * 0.55f, ElementType.FIRE, "napalm", allowProc = false)
                        }
                    }
                }
            }
        }
        if (bonuses.wallRepairLv > 0 || bonuses.hasAutoRepair) {
            wallRepairCd -= sdt
            if (wallRepairCd <= 0f) {
                val healRatio = if (bonuses.wallRepairLv > 0) 0.010f + bonuses.wallRepairLv * 0.0035f else 0.012f
                hp = minOf(maxHp, hp + maxHp * healRatio)
                wallRepairCd = 5f
            }
        }
        skinGroupA.step(sdt)
        fieldSkins.step(sdt)
        classicWalls.step(sdt)
        advancedWalls.step(sdt)
        prismWalls.step(sdt)
        tickMercenaries(sdt)

        // 3. Deployed Heavy Mech firing
        if (mechEnabled && mechActiveSec > 0f) {
            mechActiveSec = maxOf(0f, mechActiveSec - sdt)
            if (mechActiveSec <= 0f && bonuses.equippedChipSet == "chip_nirvana" && hp < maxHp * 0.50f) {
                hp = minOf(maxHp, hp + maxHp * 0.15f)
                onFeedbackEvent?.invoke("✦ 涅槃芯片 2 件触发：机甲退场回复防线 15% 最大耐久！")
            }
            mechFireCd -= sdt
            if (mechFireCd <= 0f && enemies.isNotEmpty()) {
                val tgt = pickTarget(0, engagementRangeZ("mech"))
                if (tgt != null) {
                    val elem = when (bonuses.mechId) {
                        "mech_frost" -> ElementType.ICE
                        "mech_valk" -> ElementType.ELECTRIC
                        else -> ElementType.FIRE
                    }
                    val col = when (elem) {
                        ElementType.ICE -> 0xFF4CC9F0
                        ElementType.ELECTRIC -> 0xFFA78BFA
                        else -> 0xFFFF6B35
                    }
                    val mx = if (isCoop) -0.34f else 0f
                    val mz = 0.68f
                    mechAimYaw = atan2(tgt.x - mx, maxOf(0.12f, tgt.z - mz))
                    mechRecoil = 1f
                    tableShake = maxOf(tableShake, 0.25f)
                    if (elem == ElementType.ELECTRIC) {
                        effects.add(LiveEffect(nextId++, EffectKind.LIGHTNING, tgt.x, tgt.z, radius = 0.28f, colorHex = col, life = 0.38f, maxLife = 0.38f))
                        emitVfx(VfxEvent(VfxKind.LIGHTNING, tgt.x, tgt.z, colorHex = col, scale = 1.25f))
                    } else {
                        emitCoalescedBoom(tgt.x, tgt.z, radius = 0.28f, colorHex = col, life = 0.38f, vfxScale = 1.25f)
                    }
                    effects.add(LiveEffect(nextId++, EffectKind.BEAM, mx, mz + 0.06f, tgt.x, tgt.z, radius = 0.09f, colorHex = col, life = 0.20f, maxLife = 0.20f))
                    emitVfx(VfxEvent(VfxKind.MECH_SHOT, mx, mz, y = 0.24f, colorHex = col, scale = 1.4f, x2 = tgt.x, z2 = tgt.z))
                    enemies.forEach { e ->
                        if (hypot(e.x - tgt.x, e.z - tgt.z) < 0.38f) {
                            if (bonuses.mechId == "mech_fortune") e.brokenTimer = maxOf(e.brokenTimer, negativeDuration(e, 5.0f))
                            when (bonuses.equippedChipSet) {
                                "chip_pyro" -> applyGrievous(e, 4.0f)
                                "chip_lightning" -> {
                                    e.vulnerableTimer = maxOf(e.vulnerableTimer, negativeDuration(e, 4.0f))
                                    e.vulnerablePct = maxOf(e.vulnerablePct, 0.15f)
                                }
                                "chip_current" -> applyControl(e, ControlType.PARALYZE, 1.0f)
                            }
                            val chipMul = computeMechChipMultiplier(e)
                            val chip4PcPct = when (bonuses.equippedChipSet) {
                                "chip_converge", "chip_bombard", "chip_blizzard", "chip_windpress", "chip_blade", "chip_inferno", "chip_current" ->
                                    .01f
                                else -> 0f
                            }
                            val wasAlive = e.hp > 0f
                            applyDamage(e, bonuses.atkFlat * 0.95f * chipMul, elem, "mech", allowProc = false)
                            applyNonGemPercent(e, e.maxHp * (.025f + chip4PcPct), elem, "mech")
                            if (bonuses.equippedChipSet == "chip_windblade" && !e.isElite && !e.isBoss && e.hp > 0f && e.hp < e.maxHp * 0.10f) {
                                applyNonGemPercent(e, e.hp + e.shield + 1f, ElementType.WIND, "mech")
                            }
                            if (wasAlive && e.hp <= 0f) {
                                when (bonuses.equippedChipSet) {
                                    "chip_windpress" -> cooldowns.keys.forEach { k -> cooldowns[k] = (cooldowns[k] ?: 0f) * 0.95f }
                                    "chip_inferno" -> replenishWallShield(0.01f, 0.30f)
                                }
                            }
                            when (elem) {
                                ElementType.ICE -> applyControl(e, ControlType.FREEZE, 1.0f)
                                ElementType.ELECTRIC -> applyControl(e, ControlType.PARALYZE, 0.75f)
                                else -> tryCombatKnockback(e, 0.12f)
                            }
                        }
                    }
                    mechFireCd = 0.38f
                }
            }
        }

        // 4. Commander Hero Sci-Fi Pulse Railgun Rifle: 30-Round Magazine + Reload + 无限火力 (120 shots -> 7s 2× speed & 0 ammo drain) + Max 3×4!
        val originX = if (isCoop) -0.44f else 0f
        val p1Target = if (burstShotsLeft > 0) null else pickTarget(if (isCoop) -1 else 0, engagementRangeZ("gun"))
        val infFire = infiniteFirepowerTimer > 0f
        if (infFire && gunReloadLeft > 0f) {
            gunReloadLeft = 0f
            gunIdleNoTargetSec = 0f
            gunAmmo = gunMagCapacity
        }
        if (gunReloadLeft > 0f) {
            // Active tactical reload: hold fire until magazine refills to 30/30!
            burstShotsLeft = 0
            gunIdleNoTargetSec = 0f
            gunReloadLeft = maxOf(0f, gunReloadLeft - sdt)
            if (p1Target != null) {
                val desiredYaw = atan2(p1Target.x - originX, maxOf(0.12f, p1Target.z - WALL_Z))
                commanderAimYaw += (desiredYaw - commanderAimYaw) * minOf(1f, sdt * 6f)
            }
            if (gunReloadLeft <= 0f) {
                gunAmmo = gunMagCapacity
                cooldowns["gun"] = 0.06f
            }
        } else {
            if (burstShotsLeft > 0) {
                commanderAimYaw += (burstLine.yaw - commanderAimYaw) * minOf(1f, sdt * 14f)
            } else if (p1Target != null) {
                gunIdleNoTargetSec = 0f
                val desiredYaw = atan2(p1Target.x - originX, maxOf(0.12f, p1Target.z - WALL_Z))
                commanderAimYaw += (desiredYaw - commanderAimYaw) * minOf(1f, sdt * 14f)
                cooldowns["gun"] = (cooldowns["gun"] ?: 0f) - sdt
                if ((cooldowns["gun"] ?: 0f) <= 0f && (infFire || gunAmmo > 0)) {
                    // Consume 1 round from 30-round magazine (skipped during 无限火力 or Helmet 省弹宝石 proc!) -> fires full gunBurst × gunVolley salvo (max 3×4)!
                    if (!infFire && (bonuses.ammoSaveChance <= 0f || rng.nextFloat() >= bonuses.ammoSaveChance)) {
                        gunAmmo = (gunAmmo - 1).coerceAtLeast(0)
                    }
                    skinGroupA.aim(originX, p1Target)
                    burstLine = commanderVolleyLine(originX, p1Target, desiredYaw)
                    fireCommanderRifle(burstLine)
                    if ("gun" in expeditionSkins) {
                        expeditionSalvos++
                        // This proc uses raw gun attack and bypasses gunShotBase.
                        triggerExpedition("gun", expeditionSalvos, p1Target,
                            effectiveGunAtk() * (1f + bonuses.elementDamageBonus(gunElement)) * SKIN_PROC_SCALE)
                    }
                    val infNow = infiniteFirepowerTimer > 0f
                    if (gunBurst > 1) {
                        burstShotsLeft = gunBurst - 1
                        burstShotTimer = if (infNow) 0.040f else 0.068f
                    } else if (!infNow && gunAmmo <= 0) {
                        gunReloadLeft = gunReloadDuration
                        emitVfx(VfxEvent(VfxKind.RELOAD, originX, WALL_Z, colorHex = 0xFF38BDF8, scale = 1.0f))
                    }
                    val dawnRateMul = if (hasSkin("cmd_dawn") && skinStar("cmd_dawn") >= 5) 0.90f else 1f
                    val rapidMul = 1f / (1f + gunRapidFireTier * 0.10f)
                    val infMul = if (infNow) 0.50f else 1.0f
                    val cd = (BASE_GUN_FIRE_INTERVAL_SEC * dawnRateMul * rapidMul * infMul * (1f - bonuses.cdReduction * 0.5f)).coerceAtLeast(if (infNow) 0.14f else 0.25f)
                    cooldowns["gun"] = cd
                }
            } else {
                // Auto-reload partial magazine if no valid target enters rifle range for 6.0s continuously!
                if (!infFire && burstShotsLeft <= 0 && gunAmmo < gunMagCapacity) {
                    gunIdleNoTargetSec += sdt
                    if (gunIdleNoTargetSec >= GUN_IDLE_AUTO_RELOAD_SEC) {
                        gunIdleNoTargetSec = 0f
                        gunReloadLeft = gunReloadDuration
                        emitVfx(VfxEvent(VfxKind.RELOAD, originX, WALL_Z, colorHex = 0xFF38BDF8, scale = 1.0f))
                    }
                } else {
                    gunIdleNoTargetSec = 0f
                }
                // Track approaching vanguard smoothly even before entering rifle range
                pickTarget(if (isCoop) -1 else 0, SPAWN_Z)?.let { far ->
                    val desiredYaw = atan2(far.x - originX, maxOf(0.12f, far.z - WALL_Z))
                    commanderAimYaw += (desiredYaw - commanderAimYaw) * minOf(1f, sdt * 6f)
                }
            }
            // Staggered follow-up burst rows belonging to the SAME magazine round (2..3连发 × 1..4齐射)
            if (burstShotsLeft > 0) {
                burstShotTimer -= sdt
                if (burstShotTimer <= 0f) {
                    fireCommanderRifle(burstLine)
                    burstShotsLeft--
                    burstShotTimer = if (infiniteFirepowerTimer > 0f) 0.040f else 0.068f
                    if (burstShotsLeft <= 0 && infiniteFirepowerTimer <= 0f && gunAmmo <= 0) {
                        gunReloadLeft = gunReloadDuration
                        emitVfx(VfxEvent(VfxKind.RELOAD, originX, WALL_Z, colorHex = 0xFF38BDF8, scale = 1.0f))
                    }
                }
            }
        }

        // Co-op P2 ally rifle (within GUN_RANGE_Z)
        if (isCoop) {
            val p2Target = pickTarget(1, engagementRangeZ("gun"))
            if (p2Target != null) {
                val desired = atan2(p2Target.x - 0.44f, maxOf(0.12f, p2Target.z - WALL_Z))
                allyAimYaw += (desired - allyAimYaw) * minOf(1f, sdt * 12f)
                allyGunCd -= sdt
                if (allyGunCd <= 0f) {
                    val mZ = 0.118f
                    val mY = 0.357f
                    val tY = if (p2Target.isFlying) 0.28f else 0.085f
                    val dx = p2Target.x - 0.44f
                    val dz = maxOf(0.1f, p2Target.z - mZ)
                    val len = hypot(dx, dz).coerceAtLeast(0.01f)
                    val vy = (tY - mY) / (len / 2.5f).coerceIn(0.06f, 0.95f)
                    bullets.emitCast(
                        LiveBullet(
                            id = nextId++, x = 0.44f, z = mZ, y = mY,
                            vx = (dx / len) * 2.5f, vz = (dz / len) * 2.5f, vy = vy,
                            damage = bonuses.atkFlat * 0.44f, element = ElementType.ICE,
                            colorHex = 0xFF4CC9F0, pierceLeft = 2, canSplit = false,
                            sourceSkill = "cryo", life = 0.96f,
                            launch = ShotLaunch(ShotEmitter.ALLY, .44f, mZ, len - p2Target.hitRadius),
                        )
                    )
                    allyRecoil = 0.85f
                    emitVfx(VfxEvent(VfxKind.MUZZLE, 0.44f, mZ, y = mY, colorHex = 0xFF4CC9F0, scale = 0.85f, x2 = dx / len, z2 = dz / len, emitter = ShotEmitter.ALLY))
                    allyGunCd = if (allyAiTakeover) 0.75f else BASE_GUN_FIRE_INTERVAL_SEC
                }
            }
        }

        while (true) {
            val next = cryoRepeats.peek() ?: break
            if (next.due > elapsedSec + 0.00001f) break
            bullets.add(cryoRepeats.remove().shot)
        }

        // 5. All 14 active skills cooldown dispatch (with 3★ Core CD synergy!)
        activeSkills.forEach { sid ->
            val rem = (cooldowns[sid] ?: 1.5f) - sdt
            cooldowns[sid] = rem
            if (rem <= 0f) {
                val fired = triggerActiveSkill(sid, originX)
                if (fired) {
                    // Authentic Pants gem: chance to immediately cast the active skill a second time!
                    if (bonuses.extraCastChance > 0f && rng.nextFloat() < bonuses.extraCastChance) {
                        triggerActiveSkill(sid, originX, continuation = true)
                    }
                    var nextCd = skillCooldown(sid)
                    // 蜜糖蜂后 (skin_laser_g4): every 4th Orbital Laser cast resets CD immediately + summons twin honeybee lasers!
                    if (sid == "orbital_laser" && hasSkin("skin_laser_g4") && (skinCastCounts["orbital_laser"] ?: 0) % 4 == 0) {
                        nextCd = 0.45f
                    }
                    cooldowns[sid] = nextCd
                }
            }
        }

        // 6. Update bullets
        updateBullets(sdt)
        for (i in frostTrails.indices) frostTrails[i].advance(sdt)
        updateCrawlers(sdt)
        updatePools(sdt)
        updateDrones(sdt)
        updateOrbs(sdt)
        updateOrbFields(sdt)
        updateLaserLocks(sdt)
        updateEnergyEntries(sdt)
        if (bombardments.isNotEmpty()) {
            for (rain in bombardments) {
                castBypass = rain.bypassReduction
                rain.step(this, rainAim)
            }
            bombardments.removeAll { it.finished }
        }
        castBypass = null

        // 7. Update enemies (slow tactical march along z = 3.0 -> WALL_Z!)
        updateEnemies(sdt)
        if (frostTrails.isNotEmpty()) frostTrails.removeAll { it.life <= 0f }
        if (siegeEnabled) advanceSiege(sdt)

        // 8. Decay effects
        effects.forEach { it.life -= sdt }
        effects.removeAll { it.life <= 0f }

        // 8b. Update landed physical 3D Elite/Boss supply pod (tap on deck or auto-open after 6.5s!)
        activeSupplyPod?.let { pod ->
            pod.dropAge = minOf(1f, pod.dropAge + dt * 2.4f)
            pod.autoOpenTimer -= dt
            if (pod.autoOpenTimer <= 0f && overlay == BattleOverlay.NONE) {
                openAirdrop(pod.rewardCount)
            }
        }

        // Only entering a new level grants a draft and level-up effects.
        if (level < MAX_RUN_LEVEL && xp >= xpNeed && overlay == BattleOverlay.NONE) {
            xp -= xpNeed
            level++
            xpNeed = currentXpNeed()
            if (level == MAX_RUN_LEVEL) xp = if (soloCampaign) minOf(xp, xpNeed) else xpNeed
            if (bonuses.levelUpHealWallPct > 0f) {
                hp = minOf(maxHp, hp + maxHp * bonuses.levelUpHealWallPct)
            }
            commanderPulse = 1f
            emitVfx(VfxEvent(VfxKind.LEVEL_UP, originX, WALL_Z, colorHex = 0xFFFACC15, scale = 1.6f))
            openDraft()
        } else if (level >= MAX_RUN_LEVEL) {
            xp = minOf(xp, xpNeed)
        }

        if (hp <= 0f && overlay != BattleOverlay.RESULT) {
            finish(victory = false)
        }
    }

    private fun commanderVolleyLine(originX: Float, target: LiveEnemy, yaw: Float): VolleyLine {
        // Stable combat coordinates. The scene maps this launch to the animated prop socket.
        val muzzleZ = 0.118f
        val muzzleY = 0.357f
        val dx0 = target.x - originX
        val dz0 = maxOf(0.12f, target.z - muzzleZ)
        val len0 = hypot(dx0, dz0).coerceAtLeast(0.01f)
        val dirX = dx0 / len0
        val dirZ = dz0 / len0
        // Slight lateral rifle bore offset rotated cleanly with aim direction
        val muzzleX = originX - dirZ * 0.018f + dirX * 0.020f
        val speed = 2.95f * (1f + bonuses.skillSpeedBonus)
        val dx = target.x - muzzleX
        val dz = maxOf(.12f, target.z - muzzleZ)
        val distance = hypot(dx, dz)
        val y = if (target.isFlying) .28f else .085f
        return VolleyLine(
            ShotLaunch(ShotEmitter.PLAYER, muzzleX, muzzleZ, distance - target.hitRadius),
            dx / distance * speed, (y - muzzleY) / (distance / speed).coerceIn(.06f, .95f),
            dz / distance * speed, dirX, dirZ, yaw,
        )
    }

    private fun fireCommanderRifle(line: VolleyLine) = release {
        val muzzleX = line.launch.x
        val muzzleZ = line.launch.z
        val muzzleY = .357f
        val dmg = computeGunShotBaseDamage(isSplitChild = false)
        val col = when (gunElement) {
            ElementType.FIRE -> 0xFFFF6B35
            ElementType.ICE -> 0xFF4CC9F0
            ElementType.ELECTRIC -> 0xFFA78BFA
            else -> bonuses.bulletColorHex
        }
        repeat(gunVolley) {
            bullets.emitCast(
                LiveBullet(
                    id = nextId++,
                    x = muzzleX,
                    z = muzzleZ,
                    y = muzzleY,
                    vx = line.vx, vz = line.vz, vy = line.vy,
                    damage = dmg,
                    element = gunElement,
                    colorHex = col,
                    pierceLeft = gunPierce + bonuses.allSkillPierce,
                    canSplit = gunSplit,
                    splitQuad = gunSplitQuad,
                    explosive = gunExplosive,
                    splitExplosive = gunSplitExplosive,
                    wallBounceLeft = gunRicochet,
                    visualScale = 1f + gunDmgTier * 0.22f,
                    sourceSkill = "gun", launch = line.launch,
                    life = 1.25f, // Reaches full 95% curved-arc map depth (z = 2.85) cleanly even on diagonal shots!
                    isMagStorm = gunMagStorm,
                )
            )
        }
        // Infinite firepower counts commander salvos. Skin salvos count actual skill contacts.
        cmdShotCounter++
        if (bonuses.infiniteFirepower && cmdShotCounter % 120 == 0) {
            val infSec = bonuses.infiniteFirepowerSec.coerceAtLeast(4.0f)
            infiniteFirepowerTimer = infSec
            gunReloadLeft = 0f
            onFeedbackEvent?.invoke("⚡ 裤子核心「无限火力」触发：${infSec.toInt()}s 攻速翻倍、无视弹匣！")
        }
        commanderRecoil = 1f
        muzzleFlash = 1f
        emitVfx(VfxEvent(VfxKind.MUZZLE, muzzleX, muzzleZ, y = muzzleY, colorHex = col, scale = 1.0f, x2 = line.aimX, z2 = line.aimZ, emitter = ShotEmitter.PLAYER))
    }

    // Weaker restoration sources must never strip an existing, stronger shield.
    internal fun addWallShield(amount: Float) {
        if (hp > 0f && amount > 0f && amount.isFinite()) shieldHp += amount
    }

    internal fun healWall(amount: Float) {
        if (hp > 0f && amount > 0f) hp = minOf(maxHp, hp + amount)
    }

    internal fun replenishWallShield(ratio: Float, limit: Float) {
        val cap = maxHp * limit
        if (shieldHp < cap) shieldHp = minOf(cap, shieldHp + maxHp * ratio)
    }

    private fun mercenaryShot(t: LiveEnemy, lx: Float, emitter: ShotEmitter, mercAttack: Float, mCol: Long) {
        val dx = t.x - lx; val dz = maxOf(0.12f, t.z - 0.12f)
        val len = hypot(dx, dz).coerceAtLeast(0.01f)
        val push = chronoMercenary.nextShotPushes(emitter)
        val tint = when {
            push -> 0xFFD7A6FFL
            emitter == chronoMercenary.emitter -> 0xFF59E5FFL
            else -> mCol
        }
        val mY = 0.30f
        val tY = if (t.isFlying) 0.26f else 0.08f
        val vy = (tY - mY) / (len / 2.55f).coerceIn(0.08f, 0.90f)
        bullets.emitCast(
            LiveBullet(
                id = nextId++, x = lx, z = 0.12f, y = mY,
                vx = (dx / len) * 2.55f, vz = (dz / len) * 2.55f, vy = vy,
                damage = mercAttack * 0.13f, element = ElementType.PHYSICAL,
                colorHex = tint, pierceLeft = 1, canSplit = false, chronoPush = push,
                visualScale = if (push) 1.35f else 1f,
                sourceSkill = if (emitter == ShotEmitter.LEFT) "merc_left" else "merc_right", life = 0.82f,
                launch = ShotLaunch(emitter, lx, .12f, len - t.hitRadius),
            )
        )
        emitVfx(VfxEvent(VfxKind.MERC_SHOT, lx, 0.12f, y = mY, colorHex = tint, scale = if (push) 1.15f else .85f, x2 = t.x, z2 = t.z, emitter = emitter))
    }

    internal fun chronoPulse(enemy: LiveEnemy, source: String) {
        val base = (bonuses.atkFlat + bonuses.mercCodexAtk) * .60f
        val dealt = applyDamage(enemy, base, ElementType.ENERGY, source, allowProc = false, absoluteHit = true)
        if (dealt != 0f) emitVfx(VfxEvent(
            if (dealt < 0f) VfxKind.CRIT_HIT else VfxKind.HIT, enemy.x, enemy.z,
            y = enemy.y + .09f, colorHex = 0xFF78EFFF, scale = .75f, damage = abs(dealt).roundToLong(),
        ))
    }

    /** The normal death pass still awards this enemy's XP, drops and kill exactly once. */
    internal fun finishChronoMark(enemy: LiveEnemy, source: String) {
        if (enemy.isBoss || enemy.isElite || enemy.objectRole != ChildRole.MINION ||
            enemy.hp <= 0f || enemy.revivingSec > 0f) return
        val remaining = enemy.preciseHp + enemy.preciseShield
        enemy.lastHitSkill = source
        enemy.preciseHp = 0.0
        enemy.preciseShield = 0.0
        // Ordinary wrecks must not revive through a completed death mark.
        if (enemy.spec.codexId == "N26") enemy.noSplit = true
        recordDamage(source, remaining)
        signal(enemy, EffectKind.SHOCKWAVE, 0xFFC69AFF, .23f, .32f)
        emitVfx(VfxEvent(VfxKind.HIT, enemy.x, enemy.z, y = enemy.y + .1f,
            colorHex = 0xFF7DFDFF, damage = remaining.roundToLong(), damageStyle = DamageStyle.EXECUTION))
    }

    private fun tickMercenaries(sdt: Float) {
        if (isCoop) return
        val mercAttack = bonuses.atkFlat + bonuses.mercCodexAtk
        // Left merc active fire (distinct medium-close range 1.75–1.85 so rampart squad feels alive!)
        mercLeftAttackCd -= sdt
        if (bonuses.mercLeftId.isNotBlank() && mercLeftAttackCd <= 0f) {
            val isFlame = bonuses.mercLeftId == "merc_rex"
            val rangeZ = engagementRangeZ(if (isFlame) "merc_left_flame" else "merc_left")
            pickTarget(-1, rangeZ)?.let { t ->
                val lx = -0.56f
                mercLeftAimYaw = atan2(t.x - lx, maxOf(0.12f, t.z - WALL_Z))
                mercLeftRecoil = 1f
                val mCol = if (isFlame) 0xFFFF6B35 else 0xFFFACC15
                if (isFlame) {
                    effects.add(LiveEffect(nextId++, EffectKind.MISSILE_ARC, lx, WALL_Z + 0.05f, t.x, t.z, radius = 0.26f, colorHex = mCol, life = 0.34f, maxLife = 0.34f, emitter = ShotEmitter.LEFT))
                    effects.add(LiveEffect(nextId++, EffectKind.BOOM, t.x, t.z, radius = 0.26f, colorHex = mCol, life = 0.44f, maxLife = 0.44f))
                    emitVfx(VfxEvent(VfxKind.EXPLOSION, t.x, t.z, colorHex = mCol, scale = 1.15f))
                    enemies.filter { hypot(it.x - t.x, it.z - t.z) < 0.36f }.forEach {
                        applyDamage(it, mercAttack * 0.20f, ElementType.FIRE, "thermo", allowProc = false)
                    }
                    mercLeftAttackCd = 4.2f
                } else {
                    mercenaryShot(t, lx, ShotEmitter.LEFT, mercAttack.toFloat(), mCol)
                    mercLeftAttackCd = 2.9f
                }
            }
        }
        engineer.step(sdt)
        chronoMercenary.step(sdt)
        // Right merc utility sniper / EMP rail (support damage + crowd control — NEVER out-DPSes Commander!)
        mercRightCd -= sdt
        if (bonuses.mercRightId.isNotBlank() && mercRightCd <= 0f && enemies.isNotEmpty()) {
            val sniperRange = engagementRangeZ(if (bonuses.mercRightId == "merc_iron" || bonuses.mercRightId == ChronoMercenary.ID) "merc_left" else "merc_right")
            val priority = enemies.firstOrNull { (it.isBoss || it.isElite) && !it.burrowed && it.z <= sniperRange } ?: pickTarget(1, sniperRange)
            if (priority != null) {
                val rx = 0.56f
                mercRightAimYaw = atan2(priority.x - rx, maxOf(0.12f, priority.z - WALL_Z))
                mercRightRecoil = 1f
                when (bonuses.mercRightId) {
                    "merc_iron", ChronoMercenary.ID -> {
                        mercenaryShot(priority, rx, ShotEmitter.RIGHT, mercAttack.toFloat(), 0xFFFACC15)
                        mercRightCd = 2.9f
                    }
                    "merc_nova" -> {
                        priority.loseShield(mercAttack * 0.70f)
                        applyDamage(priority, mercAttack * 0.15f, ElementType.ELECTRIC, "arc", allowProc = false)
                        applyControl(priority, ControlType.PARALYZE, 1.0f)
                        effects.add(LiveEffect(nextId++, EffectKind.BEAM, rx, WALL_Z + 0.05f, priority.x, priority.z, colorHex = 0xFFA78BFA, life = 0.32f, maxLife = 0.32f, emitter = ShotEmitter.RIGHT))
                        emitVfx(VfxEvent(VfxKind.MERC_SHOT, rx, WALL_Z + 0.05f, y = 0.31f, colorHex = 0xFFA78BFA, scale = 1.0f, x2 = priority.x, z2 = priority.z, emitter = ShotEmitter.RIGHT))
                        emitVfx(VfxEvent(VfxKind.LIGHTNING, priority.x, priority.z, colorHex = 0xFFA78BFA, scale = 0.9f))
                        mercRightCd = 4.4f
                    }
                    else -> { // Layla freeze sniper (utility control + light support damage)
                        applyDamage(priority, mercAttack * 0.16f, ElementType.ICE, "cryo", allowProc = false)
                        applyControl(priority, ControlType.FREEZE, 1.05f)
                        effects.add(LiveEffect(nextId++, EffectKind.BEAM, rx, WALL_Z + 0.05f, priority.x, priority.z, colorHex = 0xFF4CC9F0, life = 0.34f, maxLife = 0.34f, emitter = ShotEmitter.RIGHT))
                        emitVfx(VfxEvent(VfxKind.MERC_SHOT, rx, WALL_Z + 0.05f, y = 0.31f, colorHex = 0xFF4CC9F0, scale = 1.0f, x2 = priority.x, z2 = priority.z, emitter = ShotEmitter.RIGHT))
                        emitVfx(VfxEvent(VfxKind.ICE_SHATTER, priority.x, priority.z, colorHex = 0xFF4CC9F0, scale = 0.95f))
                        mercRightCd = 4.4f
                    }
                }
            }
        }
    }

    // HUD and casting share the nominal cooldown. One-off refunds only affect the running timer.
    private fun skillCooldown(sid: String): Float {
        val baseCd = StarportCatalog.skillMap[sid]?.baseCooldown ?: 5f
        val tier = skillRunTier[sid] ?: 1
        val tierCdMul = (1f - (tier - 1) * (SKILL_TIER_COOLDOWN_PERCENT / 100f))
            .coerceAtLeast(1f - MAX_TIER_COOLDOWN_PERCENT / 100f)
        val coreCdMul = when {
            coreEffectStar("core_thermo") >= 3 && sid == "thermo" -> 0.88f
            coreEffectStar("core_cryo") >= 3 && (sid == "cryo" || sid == "zero_field") -> 0.88f
            else -> 1f
        } * (coreEntrySkillCdMul[sid] ?: 1f) * (1f - (bonuses.perSkillGemCdBonus[sid] ?: 0f)).coerceAtLeast(0.55f)
        val killMul = if (sid == "crawler") 1f - crawlerKillReduction else 1f
        return (baseCd * coreCdMul * (1f - bonuses.cdReduction) * tierCdMul * killMul).coerceAtLeast(1.1f)
    }

    private fun triggerActiveSkill(sid: String, originX: Float, continuation: Boolean = false): Boolean {
        val tgt = when {
            !continuation -> skillAim.begin(sid, originX)
            sid == "cryo" || sid == "vibro_blade" -> skillAim.first
            else -> skillAim.next()
        } ?: return false
        return release { castAt(sid, originX, tgt, engagementRangeZ(sid)) }
    }

    private fun castAt(sid: String, originX: Float, tgt: LiveEnemy, maxRangeZ: Float): Boolean {
        fun targetFor(index: Int) = if (index == 0) tgt else skillAim.next() ?: tgt
        val spec = StarportCatalog.skillMap[sid]
        val tier = skillRunTier[sid] ?: 1
        val metaLv = skillLevels[sid] ?: 0
        val lv = metaLv.coerceAtLeast(1)
        val entryDmgMul = coreEntrySkillDmgMul[sid] ?: 1f
        val entryRadMul = (coreEntrySkillRadiusMul[sid] ?: 1f) * (1f + (bonuses.perSkillGemRadiusBonus[sid] ?: 0f))
        val entryExtraCnt = coreEntrySkillExtraCount[sid] ?: 0
        val entryExtraPierce = (coreEntrySkillExtraPierce[sid] ?: 0) + (bonuses.perSkillGemPierceBonus[sid] ?: 0)
        val entryDurAdd = (coreEntrySkillDurBonus[sid] ?: 0f) + (bonuses.perSkillGemDurBonus[sid] ?: 0f)
        val entryKbMul = (coreEntrySkillKbMul[sid] ?: 1f) * (1f + (bonuses.perSkillGemKbBonus[sid] ?: 0f))
        val mul = bonuses.activeSkillScale(sid, lv, tier, entryDmgMul)
        val speedMul = 1f + bonuses.skillSpeedBonus.coerceIn(0f, 0.80f)
        val atk = effectiveSkillAtk(spec?.element ?: ElementType.ENERGY)
        // Cast counter for ALL 14 skills' regular & Prismatic skin triggers (scaled by SKIN_PROC_SCALE!)
        val castIdx = (skinCastCounts[sid] ?: 0) + 1
        skinCastCounts[sid] = castIdx
        dispatchOnCastSkinTriggers(sid, castIdx, originX, tgt, atk * SKIN_PROC_SCALE, mul)
        if (sid in expeditionSkins) triggerExpedition(sid, castIdx, tgt, atk * SKIN_PROC_SCALE * mul)
        val thunderVortex = "wind_thunder" in takenEntryIds

        when (sid) {
            "thermo" -> {
                // PROJECTILE SKILL (finite pierce = 1 + pierce gems + allSkillPierce; -20% initial blast area, -50% projectile speed!)
                // Multi-shot bursts independently seek distinct live targets across the battlefield!
                val superThermo = "thermo_super" in takenEntryIds
                val r = (if (superThermo) 0.72f else 0.38f) * SKILL_AREA_SCALE * (if (metaLv >= 6) 1.25f else 1f) * entryRadMul.coerceAtMost(2.2f)
                val dmgM = thermoBodyScale(superThermo)
                val burstExtra = if (thermoBurst && entryExtraCnt == 0) 1 else 0
                val shots = 1 + burstExtra + (if (metaLv >= 22) 1 else 0) + entryExtraCnt
                val thermoPierce = 1 + bonuses.allSkillPierce + entryExtraPierce
                val speed = 2.65f * SKILL_PROJECTILE_SPEED_SCALE * speedMul
                repeat(shots) { si ->
                    val shotTgt = targetFor(si)
                    val dx0 = shotTgt.x - originX
                    val dz0 = maxOf(0.12f, shotTgt.z - (WALL_Z + 0.08f))
                    val len0 = hypot(dx0, dz0).coerceAtLeast(0.01f)
                    val dirX = dx0 / len0; val dirZ = dz0 / len0
                    val vx = dirX * speed
                    val vz = dirZ * speed
                    val mY = 0.24f
                    val tY = if (shotTgt.isFlying) 0.24f else 0.08f
                    val vy = (tY - mY) / (len0 / speed).coerceIn(0.08f, 2.20f)
                    bullets.emitCast(
                        LiveBullet(
                            id = nextId++, x = originX, z = WALL_Z + 0.08f, y = mY,
                            vx = vx, vz = vz, vy = vy,
                            damage = atk * dmgM * mul, element = ElementType.FIRE,
                            colorHex = if (superThermo) 0xFFFACC15 else 0xFFFF6B35,
                            pierceLeft = thermoPierce, canSplit = false,
                            visualScale = (if (superThermo) 1.55f else 1.25f) * SKILL_AREA_SCALE,
                            sourceSkill = "thermo", life = 1.20f / SKILL_PROJECTILE_SPEED_SCALE,
                            hitWidth = 0.095f * SKILL_AREA_SCALE, aoeRadius = r, isSuper = superThermo,
                            wallBounceLeft = bonuses.thermoWallBounces,
                            skillMul = mul, skillMetaLv = metaLv,
                        )
                    )
                }
            }
            "cryo" -> {
                // PROJECTILE SKILL (finite pierce = 2 + Lv6(+2) + polar(+2) + pierce + allSkillPierce + entries; -20% hit width, -50% projectile speed!)
                val polarIce = "cryo_mega" in takenEntryIds
                val shots = 1 + bonuses.cryoStartExtra + entryExtraCnt
                val repeats = cardStacks["cryo_burst"] ?: 0
                val coneMul = if (repeats > 0 && metaLv < 6) {
                    mul * (1f + StarportSkillData.entryById.getValue("cryo_burst").dmgAdd)
                } else mul
                val cryoPierce = 2 + (if (metaLv >= 6) 2 else 0) + (if (polarIce) 2 else 0) + bonuses.allSkillPierce + entryExtraPierce
                val isCombo = polarIce || "zero_field" in activeSkills
                val massSpeed = cryoMassSpeed()
                val speed = 2.90f * SKILL_PROJECTILE_SPEED_SCALE * speedMul * massSpeed
                repeat(shots) {
                    val dx0 = tgt.x - originX
                    val dz0 = maxOf(0.12f, tgt.z - (WALL_Z + 0.08f))
                    val len0 = hypot(dx0, dz0).coerceAtLeast(0.01f)
                    val dirX = dx0 / len0; val dirZ = dz0 / len0
                    val vx = dirX * speed
                    val vz = dirZ * speed
                    val mY = 0.22f
                    val tY = if (tgt.isFlying) 0.24f else 0.08f
                    val vy = (tY - mY) / (len0 / speed).coerceIn(0.08f, 2.20f)
                    val shot = LiveBullet(
                        id = nextId++, x = originX, z = WALL_Z + 0.08f, y = mY,
                        vx = vx, vz = vz, vy = vy,
                        damage = atk * (if (isCombo) 0.85f else 0.58f) * coneMul, element = ElementType.ICE,
                        colorHex = 0xFF4CC9F0,
                        pierceLeft = cryoPierce, canSplit = false,
                        visualScale = (if (polarIce) 1.50f else 1.22f) * SKILL_AREA_SCALE,
                        sourceSkill = "cryo", life = 1.25f / (SKILL_PROJECTILE_SPEED_SCALE * massSpeed),
                        hitWidth = (if (polarIce) 0.16f else 0.11f) * SKILL_AREA_SCALE, isSuper = polarIce,
                        skillMul = coneMul, skillMetaLv = metaLv,
                        reboundLeft = if (metaLv >= 22) 1 else 0,
                    )
                    bullets.emitCast(shot)
                    repeat(repeats) { index ->
                        // Same cast, aim, stats and bypass roll. Hit records belong to each cone.
                        val followUp = shot.copy(id = nextId++, hitIds = mutableSetOf())
                        followUp.bypassReduction = shot.bypassReduction
                        cryoRepeats.add(CryoRepeat(elapsedSec + 0.2f * (index + 1), followUp))
                    }
                }
            }
            "arc" -> {
                val fission = "arc_fission" in takenEntryIds
                val chainCnt = (if (fission) 4 else 2) + (if (coreEffectStar("core_arc") >= 3) 1 else 0) +
                    (if (metaLv >= 14) 1 else 0) + (if (metaLv >= 31) 2 else 0)
                val extraChance = bonuses.gemValue("arc_extra_a") + bonuses.gemValue("arc_extra_b")
                val blastRadius = .36f * SKILL_AREA_SCALE * entryRadMul * if ("arc_boom_area" in takenEntryIds) 1.8f else 1f
                // A successful hit can add one strike. Secondary strikes never trigger another roll.
                fun strike(target: LiveEnemy): Boolean {
                    val x = target.x
                    val z = target.z
                    effects.add(LiveEffect(nextId++, EffectKind.LIGHTNING, x, z, radius = .28f * SKILL_AREA_SCALE, colorHex = 0xFFC084FC, life = .54f, maxLife = .54f))
                    effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, x, z, radius = blastRadius, colorHex = 0xFFA78BFA, life = .40f, maxLife = .40f))
                    emitVfx(VfxEvent(VfxKind.LIGHTNING, x, z, colorHex = 0xFFC084FC, scale = (if (fission) 2.0f else 1.55f) * SKILL_AREA_SCALE))
                    val shieldShredMul = if (metaLv >= 6) 2.0f else 1.0f
                    target.loseShield(atk * (if (fission) 2.2f else 1.4f) * mul * shieldShredMul * (1f + bonuses.shieldBreakBonus))
                    val direct = atk * (if (fission) 1.25f else .95f) * mul
                    val chase = "arc_chase" in takenEntryIds
                    val shatter = target.isFrozenAny && "arc_shatter_ice" in takenEntryIds
                    val directHit = direct * if (chase) 2.5f else 1f
                    val hit = applyDamage(target, directHit, ElementType.ELECTRIC, sid)
                    if (hit == 0f) return false
                    if (shatter) shatterWithArc(target, x, z)
                    if ("arc_boom" in takenEntryIds) {
                        val blastDamage = SecondaryDamage.blast(direct) * if ("arc_boom_dmg" in takenEntryIds) 1.8f else 1f
                        emitCoalescedBoom(x, z, blastRadius, 0xFFC084FC, .28f)
                        for (near in enemies) {
                            if (near.hp > 0f && !near.burrowed && hypot(near.x - x, near.z - z) <= blastRadius + near.hitRadius)
                                applyDamage(near, blastDamage, ElementType.ELECTRIC, sid, allowProc = false, explosion = true)
                        }
                        if ("arc_matrix" in takenEntryIds) {
                            val extended = "arc_matrix_dur" in takenEntryIds
                            val scale = 1f + (if ("arc_matrix_dmg" in takenEntryIds) 4f else 0f) + (if (extended) .5f else 0f)
                            arcGrids.emitCast(ArcGrid(x, z, blastRadius, direct * .1f * scale, if (extended) 10 else 6))
                        }
                    }
                    if (chase && target.hp <= 0f) {
                        val next = enemies.firstOrNull { it.hp > 0f && !it.burrowed && hypot(it.x - x, it.z - z) < .85f }
                        if (next != null) {
                            effects.add(LiveEffect(nextId++, EffectKind.LIGHTNING, next.x, next.z, radius = .22f, colorHex = 0xFFC084FC, life = .32f, maxLife = .32f))
                            applyDamage(next, directHit, ElementType.ELECTRIC, sid, allowProc = false)
                        }
                    }
                    target.shockTimer = maxOf(target.shockTimer, negativeDuration(target, 2.8f))
                    applyControl(target, ControlType.PARALYZE, (if (metaLv >= 22) 2f else 1.15f) + entryDurAdd + bonuses.arcExtraParaSec)
                    val splash = atk * (if (fission) .52f else .36f) * mul * (1f + bonuses.gemSecondary("arc_splash_a"))
                    enemies.filter { it.id != target.id && it.hp > 0f && !it.burrowed && hypot(it.x - x, it.z - z) < ARC_CHAIN_RADIUS * entryRadMul }
                        .sortedBy { hypot(it.x - x, it.z - z) }
                        .take(chainCnt).forEach { nb ->
                            effects.add(LiveEffect(nextId++, if (fission) EffectKind.LIGHTNING else EffectKind.BEAM, if (fission) nb.x else x, if (fission) nb.z else z, nb.x, nb.z, radius = .08f * SKILL_AREA_SCALE, colorHex = 0xFFE879F9, life = .38f, maxLife = .38f))
                            if (applyDamage(nb, splash, ElementType.ELECTRIC, sid, allowProc = false, gemProcRate = 1f) != 0f) {
                                nb.shockTimer = maxOf(nb.shockTimer, negativeDuration(nb, 1.8f))
                                applyControl(nb, ControlType.PARALYZE, (if (metaLv >= 22) 1.15f else .65f) + entryDurAdd + bonuses.arcExtraParaSec)
                            }
                        }
                    if (fission) {
                        val particle = atk * .62f * mul * if ("arc_particle" in takenEntryIds) 1.4f else 1f
                        emitEntryFragments(bullets, target.id, x, z, sid, ElementType.ELECTRIC, 6, particle)
                    }
                    return true
                }
                if (strike(tgt) && extraChance > 0f && rng.nextFloat() < extraChance) {
                    val next = skillAim.next()
                    if (next != null) strike(next)
                }
                repeat(entryExtraCnt) {
                    val next = skillAim.next()
                    if (next != null) strike(next)
                }
            }
            "crawler" -> {
                val leavesFire = "crawler_tar_fire" in takenEntryIds
                val ironTide = "crawler_tank_wave" in takenEntryIds
                val crushDps = atk * (if (ironTide) 1.55f else StarportSkillData.CRAWLER_BASE_DPS_PERCENT / 100f) * mul
                val count = (if (ironTide) 3 else if (metaLv >= 22) 2 else 1) +
                    maxOf(entryExtraCnt, if (crawlerCombo) 1 else 0)
                repeat(count) { idx ->
                    val cx = if (ironTide && idx < 3) (idx - 1) * .56f
                        else targetFor(idx).x.coerceIn(-.80f, .80f)
                    val zStart = WALL_Z + .05f
                    val haste = if ("crawler_haste" in takenEntryIds) 1.15f else 1f
                    crawlers.emitCast(LiveCrawler(nextId++, cx, zStart, speed = (if (ironTide) 0.96f else 0.85f) * CRAWLER_SPEED_SCALE * speedMul * haste, damagePerSec = crushDps, leavesFire = leavesFire).also {
                        if (ironTide) it.departureIn = idx * .2f
                    })
                    effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, cx, WALL_Z + 0.12f, radius = 0.30f * CRAWLER_SIZE_SCALE, colorHex = 0xFFF2A93B, life = 0.34f, maxLife = 0.34f))
                }
                emitVfx(VfxEvent(VfxKind.CRAWLER_DEPLOY, originX, WALL_Z + 0.12f, colorHex = 0xFFF2A93B, scale = 1.0f))
            }
            "napalm" -> {
                val coreDurBonus = if (coreEffectStar("core_napalm") >= 3) 1.5f else 0f
                val baseLife = 5.4f + (if (metaLv >= 6) 2.0f else 0f) + coreDurBonus + (coreEntrySkillDurBonus[sid] ?: 0f)
                val poolLife = baseLife * (1f + (bonuses.perSkillGemDurBonus[sid] ?: 0f))
                val poolRad = 0.34f * SKILL_AREA_SCALE * (if (metaLv >= 14) 1.30f else 1f) * entryRadMul.coerceAtMost(2.2f)
                val drops = (1 + entryExtraCnt).coerceAtMost(3)
                val flame = napalmBase(atk, mul)
                val groundDps = flame * (1f + fireEntryDamage("napalm_pool_dmg") + fireEntryDamage("napalm_double"))
                val igniteDps = flame * .60f * (1f + fireEntryDamage("napalm_burn_dmg"))
                val flameColor = if ("napalm_sulfur" in takenEntryIds) 0xFFAC55FF else 0xFFFF6B35
                repeat(drops) { di ->
                    val drop = targetFor(di)
                    val dxDrop = drop.x
                    val tz = drop.z
                    effects.add(LiveEffect(nextId++, EffectKind.MISSILE_ARC, originX, WALL_Z + 0.08f, dxDrop, tz, radius = 0.14f * SKILL_AREA_SCALE, colorHex = flameColor, life = 0.36f, maxLife = 0.36f))
                    emitVfx(VfxEvent(VfxKind.EXPLOSION, dxDrop, tz, colorHex = flameColor, scale = 1.45f * SKILL_AREA_SCALE))
                    fieldSkins.oilImpact(dxDrop, tz)
                    pools.emitCast(LivePool(nextId++, dxDrop, tz, radius = poolRad, kind = PoolKind.FIRE,
                        life = poolLife, maxLife = poolLife, dps = groundDps, nativeNapalm = true, ignitionDps = igniteDps))
                }
            }
            "antimatter" -> {
                val prism = "beam_pulse" in takenEntryIds
                val beamRad = BEAM_WIDTH * .5f * (if (prism) .28f / .22f else 1f) *
                    (if (metaLv >= 6) 1.35f else 1f) * entryRadMul.coerceAtMost(2.5f)
                effects.add(LiveEffect(nextId++, EffectKind.BEAM, originX, WALL_Z, tgt.x, maxRangeZ, radius = beamRad, colorHex = 0xFFFDE047, life = 0.64f, maxLife = 0.64f))
                emitVfx(VfxEvent(VfxKind.LASER, tgt.x, tgt.z, colorHex = 0xFFFDE047, scale = 1.0f))
                if (prism) {
                    val bounceX = (-tgt.x).coerceIn(-0.78f, 0.78f)
                    effects.add(LiveEffect(nextId++, EffectKind.BEAM, tgt.x, tgt.z, bounceX, maxRangeZ, radius = 0.22f * SKILL_AREA_SCALE, colorHex = 0xFF38BDF8, life = 0.58f, maxLife = 0.58f))
                }
                val burnExplosion = bonuses.gemValue("beam_fire_boom_b")
                val extraHits = (bonuses.gemValue("beam_hits_g") + bonuses.gemValue("beam_hits_p") +
                    bonuses.gemValue("beam_hits_stun_ag")).toInt() + if ("beam_charge" in takenEntryIds) 5 else 0
                val overclocked = "beam_overload" in takenEntryIds
                val beamHits = (1 + extraHits) * if (overclocked) 2 else 1
                if ("beam_flash" in takenEntryIds) {
                    // The companion beams are unenhanced, independent of charge and overclock.
                    beamFlashes.emitCast(BeamFlash(originX, maxRangeZ, atk * .92f * bonuses.activeSkillScale(sid, lv)))
                }
                val stun = bonuses.gemSecondary("beam_hits_stun_ag")
                val beamX = tgt.x
                val sweeping = "beam_sweep" in takenEntryIds
                if (sweeping) effects.add(LiveEffect(nextId++, EffectKind.BEAM, -.88f, tgt.z, .88f, tgt.z, radius = beamRad, colorHex = 0xFF78FFDD, life = .44f, maxLife = .44f))
                enemies.forEach { e ->
                    val hitPrimary = (sweeping || abs(e.x - beamX) < beamRad) && e.z <= maxRangeZ
                    val hitBounce = prism && abs(e.x + beamX) < .32f * SKILL_AREA_SCALE && e.z >= tgt.z
                    if ((!hitPrimary && !hitBounce) || e.burrowed || e.hp <= 0f) return@forEach
                    if (metaLv >= 6) e.noSplit = true
                    val focusMul = if (metaLv >= 22 && e.id == tgt.id) 1.6f else 1f
                    val damage = atk * (if (prism) 1.20f else .92f) * mul * focusMul
                    val explode = burnExplosion > 0f && e.burnTimer > 0f
                    val x = e.x
                    val z = e.z
                    for (i in 0 until beamHits) {
                        val ramp = if (overclocked && metaLv >= 2) 1f + .05f * i else 1f
                        if (e.hp <= 0f || applyDamage(e, damage * ramp, ElementType.ENERGY, sid) == 0f) break
                        if (i == 0) {
                            if (stun > 0f) applyControl(e, ControlType.STUN, stun)
                            if ("beam_vuln" in takenEntryIds) {
                                e.vulnerableTimer = maxOf(e.vulnerableTimer, negativeDuration(e, 5f))
                                e.vulnerablePct = maxOf(e.vulnerablePct, .25f)
                            }
                            if ("beam_slow" in takenEntryIds && applyControl(e, ControlType.SLOW, 1f))
                                e.beamSlowRemaining = negativeDuration(e, 1f)
                            if (explode) {
                                val radius = .32f * SKILL_AREA_SCALE
                                effects.add(LiveEffect(nextId++, EffectKind.BOOM, x, z, radius = radius, colorHex = 0xFFFF7030, life = .28f, maxLife = .28f))
                                for (other in enemies) {
                                    if (other.hp > 0f && !other.burrowed && hypot(other.x - x, other.z - z) <= radius)
                                        applyDamage(other, atk * burnExplosion, ElementType.FIRE, sid, allowProc = false, explosion = true)
                                }
                            }
                        }
                    }
                    if (metaLv >= 22) e.shockTimer = maxOf(e.shockTimer, negativeDuration(e, 2.5f))
                }
                val sweep = bonuses.gemValue("beam_sweep_ag")
                if (sweep > 0f && castIdx % 6 == 0) {
                    effects.add(LiveEffect(nextId++, EffectKind.BEAM, -.88f, tgt.z, .88f, tgt.z, radius = beamRad, colorHex = 0xFF78FFDD, life = .44f, maxLife = .44f))
                    for (enemy in enemies) {
                        if (!enemy.burrowed && enemy.z <= maxRangeZ)
                            applyDamage(enemy, atk * sweep, ElementType.ENERGY, sid, allowProc = false, gemProcRate = 1f)
                    }
                }
            }
            "orbital_laser" -> {
                val focus = tgt
                val guidedArc = "laser_arc_link" in takenEntryIds
                val comboMul = (if (guidedArc) 1.25f else 1f) * (if (metaLv >= 6) 1.25f else 1f)
                val damage = atk * 1.28f * mul * comboMul * if ("laser_focus" in takenEntryIds) 3f else 1f
                val bonusHits = if ("laser_ticks" in takenEntryIds) (if (metaLv >= 26) 35 else 25) else 0
                val duration = LASER_BASE_SECONDS * (1f + (bonuses.perSkillGemDurBonus[sid] ?: 0f))
                val beam = LiveEffect(nextId++, EffectKind.SKY_LASER, focus.x, focus.z, radius = (if (guidedArc) .30f else .24f) * SKILL_AREA_SCALE, colorHex = if (guidedArc) 0xFFC084FC else 0xFFFDE047, life = duration, maxLife = duration)
                effects.add(beam)
                effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, focus.x, focus.z, radius = .48f * SKILL_AREA_SCALE, colorHex = 0xFFFDE047, life = .56f, maxLife = .56f))
                emitVfx(VfxEvent(VfxKind.LASER, focus.x, focus.z, colorHex = 0xFFFDE047, scale = 1.15f))
                emitVfx(VfxEvent(VfxKind.EXPLOSION, focus.x, focus.z, colorHex = 0xFFFDE047, scale = 1.8f * SKILL_AREA_SCALE))
                if (guidedArc) focus.loseShield(atk * 1.8f)
                val hit = applyDamage(focus, damage, ElementType.ENERGY, sid) != 0f
                val weakpoint = "laser_weakpoint" in takenEntryIds
                if (guidedArc || weakpoint || bonusHits > 0 || duration > LASER_BASE_SECONDS ||
                    bonuses.pctHpLaser > 0f || hasSkin("skin_laser_g1")) {
                    val lock = LaserLock(beam, focus, damage)
                    lock.bonusHits = bonusHits
                    lock.weakpoint = weakpoint
                    if (weakpoint && hit) exposeLaserTarget(lock)
                    if (guidedArc) {
                        // The linked strike uses the arc damage school and upgrades, never laser focus.
                        val arcScale = bonuses.activeSkillScale("arc", skillLevels["arc"] ?: 1,
                            skillRunTier["arc"] ?: 1, coreEntrySkillDmgMul["arc"] ?: 1f)
                        lock.arcDamage = effectiveSkillAtk(ElementType.ELECTRIC) * .95f * arcScale *
                            if ("arc_chase" in takenEntryIds) 2.5f else 1f
                        if (hit && focus.hp > 0f) linkedArc(lock)
                    }
                    laserLocks.emitCast(lock)
                    if (hit && focus.hp <= 0f) extendLaser(lock)
                }
                if (hit && "laser_focus_boom" in takenEntryIds) {
                    val radius = .35f * SKILL_AREA_SCALE
                    emitCoalescedBoom(focus.x, focus.z, radius, 0xFFFDE047, .3f)
                    for (near in enemies) {
                        if (near.hp > 0f && !near.burrowed && hypot(near.x - focus.x, near.z - focus.z) <= radius + near.hitRadius)
                            applyDamage(near, SecondaryDamage.blast(damage), ElementType.ENERGY, sid, allowProc = false, explosion = true)
                    }
                }
                if (guidedArc && hit) {
                    igniteFromArc(focus)
                    focus.shockTimer = maxOf(focus.shockTimer, negativeDuration(focus, 3f))
                    applyControl(focus, ControlType.PARALYZE, 1.35f)
                }
                val refractCnt = (if (guidedArc) 4 else if (metaLv >= 14) 2 else 0) +
                    if ("laser_refract" in takenEntryIds) 1 else 0
                if (refractCnt > 0) {
                    enemies.filter { it.id != focus.id && it.hp > 0f && !it.burrowed && hypot(it.x - focus.x, it.z - focus.z) < .78f * SKILL_AREA_SCALE }
                        .take(refractCnt).forEach { nb ->
                            effects.add(LiveEffect(nextId++, if (guidedArc) EffectKind.LIGHTNING else EffectKind.BEAM, if (guidedArc) nb.x else focus.x, if (guidedArc) nb.z else focus.z, nb.x, nb.z, radius = .08f * SKILL_AREA_SCALE, colorHex = if (guidedArc) 0xFFC084FC else 0xFFFDE047, life = .36f, maxLife = .36f))
                            val linked = applyDamage(nb, atk * (if (guidedArc) .72f else .62f) * mul, if (guidedArc) ElementType.ELECTRIC else ElementType.ENERGY, sid, allowProc = false, gemProcRate = 1f)
                            if (guidedArc && linked != 0f) {
                                igniteFromArc(nb)
                                nb.shockTimer = maxOf(nb.shockTimer, negativeDuration(nb, 2.2f))
                                applyControl(nb, ControlType.PARALYZE, .85f)
                            }
                        }
                }
                val extra = bonuses.gemValue("laser_extra_b")
                if (extra > 0f && rng.nextFloat() < extra) {
                    val other = skillAim.next() ?: return true
                    effects.add(LiveEffect(nextId++, EffectKind.SKY_LASER, other.x, other.z, radius = .24f * SKILL_AREA_SCALE, colorHex = 0xFF78FFDD, life = LASER_BASE_SECONDS, maxLife = LASER_BASE_SECONDS))
                    applyDamage(other, atk * 1.28f, ElementType.ENERGY, sid, allowProc = false, gemProcRate = 1f)
                }
            }
            "zero_field" -> {
                val fieldRadiusMul = (coreEntrySkillRadiusMul[sid] ?: 1f).coerceAtMost(2.2f) *
                    (1f + (bonuses.perSkillGemRadiusBonus[sid] ?: 0f))
                val rad = 0.42f * SKILL_AREA_SCALE * (if (metaLv >= 6) 1.30f else 1f) * fieldRadiusMul
                val iceVortex = "zero_vortex" in takenEntryIds
                val zLife = 4.8f + entryDurAdd
                val zCount = (1 + entryExtraCnt).coerceAtMost(3)
                repeat(zCount) { zi ->
                    val ice = targetFor(zi)
                    emitVfx(VfxEvent(VfxKind.ICE_SHATTER, ice.x, ice.z, colorHex = 0xFF4CC9F0, scale = (if (iceVortex) 2.2f else 1.85f) * SKILL_AREA_SCALE))
                    pools.emitCast(LivePool(nextId++, ice.x, ice.z, radius = rad, kind = PoolKind.ICE, life = zLife, maxLife = zLife, dps = atk * 0.34f * mul, hitsFlying = false, nativeZeroField = true,
                        firstFieldPulse = castIdx == 1 && bonuses.iceFirstHitCdRefund > 0f))
                    if (iceVortex) {
                        val vxDir = if (ice.x >= 0f) -0.58f else 0.58f
                        pools.emitCast(LivePool(nextId++, ice.x, ice.z, radius = 0.48f * SKILL_AREA_SCALE, kind = PoolKind.VORTEX, life = 5.4f, maxLife = 5.4f, dps = atk * 0.42f * mul, hitsFlying = true, vx = vxDir * windSpeedScale, vz = 0.42f * windSpeedScale, frostVortex = true))
                    }
                }
            }
            "singularity" -> {
                val haste = "wind_haste" in takenEntryIds
                val travelSpeed = windSpeedScale * if (haste) 1.4f else 1f
                val baseLife = (if (thunderVortex) 6.6f else 5.8f) + (if (metaLv >= 14) 2.5f else 0f)
                val double = "wind_double" in takenEntryIds
                val vLife = (baseLife * (1f + (cardStacks["wind_dur"] ?: 0) + (if (haste) .30f else 0f)) + entryDurAdd) *
                    if (double && metaLv < 22) .5f else 1f
                val copies = (if (metaLv >= 22) 2 else 1) + if (double) 1 else 0
                repeat(copies) { ci ->
                    val wind = targetFor(ci)
                    val startX = wind.x.coerceIn(-.82f, .82f)
                    val vz = wind.z.coerceIn(WALL_Z + .28f, maxRangeZ)
                    emitVfx(VfxEvent(VfxKind.WIND, startX, vz, colorHex = 0xFF2DD4BF, scale = 1.15f))
                    val vxDir = (if (startX >= 0f) -0.62f else 0.62f) * travelSpeed
                    pools.emitCast(
                        LivePool(
                            id = nextId++,
                            x = startX,
                            z = vz,
                            radius = (EYE_CONTACT_RADIUS - EYE_MARGIN) * (if (thunderVortex) 1.16f else 1f) *
                                entryRadMul.coerceAtMost(1.8f),
                            kind = PoolKind.VORTEX,
                            life = vLife,
                            maxLife = vLife,
                            dps = atk * (if (thunderVortex) 0.46f else 0.30f) * mul,
                            hitsFlying = true,
                            vx = vxDir,
                            vz = 0.46f * travelSpeed,
                            pullScale = StarportSkillData.SINGULARITY_PULL_SCALE * entryKbMul,
                            nativeWind = true,
                        )
                    )
                }
            }
            "quantum_orb" -> {
                val orbCnt = ((if (metaLv >= 22) 2 else 1) + entryExtraCnt).coerceAtMost(4)
                emitVfx(VfxEvent(VfxKind.LIGHTNING, originX, WALL_Z + 0.12f, colorHex = 0xFFE879F9, scale = 0.75f))
                val moreTargets = (if (bonuses.gemValue("orb_extra_init_h") > 0f) 1 else 0) + (cardStacks["orb_double"] ?: 0)
                val jumps = 5 + tier + (if (metaLv >= 6) 2 else 0) + entryExtraPierce
                repeat(orbCnt + moreTargets) { index ->
                    val initial = targetFor(index)
                    orbs.emitCast(LiveOrb(nextId++, originX, WALL_Z + .1f, initial.id, jumpsLeft = jumps,
                        damage = atk * .62f * mul, life = 3.2f / SKILL_PROJECTILE_SPEED_SCALE))
                }
            }
            "swarm_drone" -> {
                val dCnt = ((if (metaLv >= 6) 5 else 3) + (if (metaLv >= 31) 1 else 0) + entryExtraCnt).coerceAtMost(8)
                val dLife = 4.5f * (1f + .5f * (cardStacks["drone_dur"] ?: 0)) + entryDurAdd
                val size = 1f + .6f * (cardStacks["drone_heavy"] ?: 0)
                val flight = DroneFlight()
                repeat(dCnt) { i ->
                    drones.emitCast(LiveDrone(nextId++, ((i % 3) - 1) * 0.36f, 0.55f + i * 0.18f,
                        angle = i * 1.6f, life = dLife, damageMultiplier = if (metaLv >= 31) mul * .50f else mul,
                        flight = flight, hitScale = size, target = targetFor(i)))
                }
            }
            "vibro_blade" -> {
                // PROJECTILE SKILL (finite pierce = 5 + Lv6(+2) + pierce + allSkillPierce + entries; -20% width, -50% projectile speed!)
                emitVfx(VfxEvent(VfxKind.WIND, originX, WALL_Z + 0.10f, colorHex = 0xFF2DD4BF, scale = 0.95f))
                val wMul = (if (metaLv >= 6) 1.30f else 1f) * entryRadMul.coerceAtMost(2.0f)
                val vortexBlade = "blade_vortex" in takenEntryIds
                val infPierce = skinGroupA.consumeBladeCharge()
                val bladePierce = if (infPierce) Int.MAX_VALUE else (5 + (if (metaLv >= 6) 2 else 0) + bonuses.allSkillPierce + entryExtraPierce)
                val bladeDmgMul = if (infPierce) 1.10f + skinStar("skin_blade_g3") * 0.02f else 1f
                // A repeat fires a whole volley; only chaos changes the launch direction.
                val storm = "blade_storm" in takenEntryIds
                val chaos = "blade_chaos" in takenEntryIds
                val extraRounds = (cardStacks["blade_combo"] ?: 0) + 2 * (cardStacks["blade_multi_combo"] ?: 0)
                val rounds = 1 + extraRounds + if (storm) 1 else 0
                val width = 1 + (entryExtraCnt - extraRounds).coerceAtLeast(0) + if (storm) 2 else 0
                val speed = 2.35f * SKILL_PROJECTILE_SPEED_SCALE * speedMul * if ("blade_heavy" in takenEntryIds) .8f else 1f
                repeat(rounds) { round ->
                    repeat(width) { column ->
                        // Rotate between eight approach vectors, keeping all origins inside the arena.
                        val angle = ((castIdx - 1 + round * width + column) % 8) * .7853982f
                        val x = if (chaos) (tgt.x + .84f * sin(angle)).coerceIn(-.96f, .96f) else originX
                        val z = if (chaos) (tgt.z + .84f * cos(angle)).coerceIn(WALL_Z, SPAWN_Z) else WALL_Z + .10f
                        val dx = tgt.x - x
                        val dz = if (chaos) tgt.z - z else maxOf(.15f, tgt.z - z)
                        val distance = hypot(dx, dz)
                        val shot = LiveBullet(
                            id = nextId++, x = x, z = z, y = .14f,
                            vx = if (distance < .001f) 0f else dx / distance * speed,
                            vz = if (distance < .001f) speed else dz / distance * speed,
                            damage = atk * (if (vortexBlade) .88f else .66f) * mul * bladeDmgMul, element = ElementType.WIND,
                            colorHex = 0xFF2DD4BF, pierceLeft = bladePierce, canSplit = false,
                            visualScale = 1.35f * SKILL_AREA_SCALE * wMul,
                            sourceSkill = "vibro_blade", life = 1.05f / SKILL_PROJECTILE_SPEED_SCALE,
                            hitWidth = BLADE_WIDTH * .5f * wMul, isSuper = vortexBlade,
                            skillMul = mul, skillMetaLv = metaLv,
                        )
                        if (round == 0) bullets.emitCast(shot)
                        else {
                            shot.bypassReduction = castBypass
                            cryoRepeats.add(CryoRepeat(elapsedSec + .2f * round, shot))
                        }
                    }
                }
            }
            "star_barrage" -> {
                val nuke = "barrage_nuke" in takenEntryIds
                val stunBase = if (nuke) 2.2f else if (metaLv >= 14) 1.75f else 1.15f
                val waveCount = (if (metaLv >= 31) 2 else 1) + entryExtraCnt
                val radMul = SKILL_AREA_SCALE * entryRadMul
                if ("barrage_rain" in takenEntryIds) {
                    bombardments.emitCast(BarrageRain(elapsedSec, originX, SecondaryDamage.blast(atk * (if (nuke) 1.70f else .95f) * mul), .24f * radMul))
                }
                val kbAmt = 0.30f * entryKbMul
                repeat(waveCount) { waveIndex ->
                    val aim = targetFor(waveIndex)
                    // The extra level-31 wave, like rain and gem shrapnel, cannot charge marks.
                    val marks = coral.takeIf { waveIndex <= entryExtraCnt }
                    if (nuke) {
                        val bz = aim.z.coerceIn(0.45f, maxRangeZ)
                        effects.add(LiveEffect(nextId++, EffectKind.METEOR, aim.x, bz, radius = 0.85f * radMul, colorHex = 0xFFFACC15, life = 0.86f, maxLife = 0.86f))
                        effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, aim.x, bz, radius = 1.05f * radMul, colorHex = 0xFFFF6B35, life = 0.62f, maxLife = 0.62f))
                        emitVfx(VfxEvent(VfxKind.EXPLOSION, aim.x, bz, colorHex = 0xFFFACC15, scale = 2.6f * SKILL_AREA_SCALE))
                        val heat = effectiveSkillAtk(ElementType.FIRE) * mul
                        val burnLife = 4.5f + if ("barrage_nuke_dur" in takenEntryIds)
                            StarportSkillData.entryById.getValue("barrage_nuke_dur").durAdd else 0f
                        pools.emitCast(LivePool(nextId++, aim.x, bz, radius = .52f * radMul, kind = PoolKind.FIRE,
                            life = burnLife, maxLife = burnLife, barrageBurn = true,
                            dps = heat * .52f * (1f + fireEntryDamage("barrage_nuke_dmg"))))
                        emitBarrageShards(aim.x, bz)
                        fieldSkins.cross(aim.x, bz)
                        bonusCritForNextCall = bonuses.barrageDropCritBonus
                        enemies.filter { hypot(it.x - aim.x, it.z - bz) < 0.92f * radMul }.forEach {
                            val airPctBonus = airstrikePercentBonus(it)
                            val frozenMul = if (metaLv >= 22 && it.isFrozenAny) 3f else 1.0f
                            val center = "barrage_center" in takenEntryIds && hypot(it.x - aim.x, it.z - bz) < .46f * radMul
                            val intensity = frozenMul * (if (center) 2.5f else 1f)
                            val primaryHit = applyDamage(it, atk * 1.70f * mul * intensity, ElementType.PHYSICAL, sid)
                            val heatHit = applyDamage(it, SecondaryDamage.blast(atk * 1.70f * mul) * intensity, ElementType.FIRE, sid, allowProc = false)
                            marks?.hit(it, primaryHit, heatHit)
                            if (airPctBonus > 0f) applyDirectPercentDamage(it, airPctBonus, ElementType.PHYSICAL, sid)
                            tryCombatKnockback(it, kbAmt)
                            applyControl(it, ControlType.STUN, stunBase)
                        }
                        marks?.resolve(atk * mul)
                        bonusCritForNextCall = 0f
                    } else {
                        val bombsPerWave = if (metaLv >= 6) 5 else 3
                        val blastRadius = BARRAGE_RADIUS * entryRadMul
                        repeat(bombsPerWave) { dropIdx ->
                            val bx = (aim.x + (rng.nextFloat() - 0.5f) * 0.7f).coerceIn(-0.82f, 0.82f)
                            val bz = (aim.z + (rng.nextFloat() - 0.5f) * 0.7f).coerceIn(0.35f, maxRangeZ)
                            effects.add(LiveEffect(nextId++, EffectKind.METEOR, bx, bz, radius = blastRadius, colorHex = 0xFFFF6B35, life = 0.68f, maxLife = 0.68f))
                            emitCoalescedBoom(bx, bz, radius = blastRadius, colorHex = 0xFFFF6B35, life = 0.42f, vfxScale = 1.6f * SKILL_AREA_SCALE)
                            bonusCritForNextCall = bonuses.barrageDropCritBonus * (dropIdx % bombsPerWave + 1)
                            enemies.filter { hypot(it.x - bx, it.z - bz) < blastRadius }.forEach {
                                val airPctBonus = airstrikePercentBonus(it)
                                val frozenMul = if (metaLv >= 22 && it.isFrozenAny) 3f else 1.0f
                                val center = "barrage_center" in takenEntryIds && hypot(it.x - bx, it.z - bz) < .21f * radMul
                                val primaryHit = applyDamage(it, atk * 0.95f * mul * frozenMul * (if (center) 2.5f else 1f), ElementType.PHYSICAL, sid)
                                marks?.hit(it, primaryHit)
                                if ("barrage_kb" in takenEntryIds) tryCombatKnockback(it, kbAmt)
                                if (airPctBonus > 0f) applyDirectPercentDamage(it, airPctBonus, ElementType.PHYSICAL, sid)
                                applyControl(it, ControlType.STUN, stunBase)
                            }
                            marks?.resolve(atk * mul)
                            bonusCritForNextCall = 0f
                            emitBarrageShards(bx, bz)
                            fieldSkins.cross(bx, bz)
                        }
                    }
                }
            }
            else -> return false
        }
        return true
    }

    /** The timer is consumed on a real cast. A burst, a child projectile or a proc cannot advance it. */
    private fun triggerExpedition(sid: String, cast: Int, target: LiveEnemy, scaledAtk: Float) {
        val spec = StarportCatalog.skillMap[sid] ?: return
        val x = target.x
        val z = target.z
        for (theme in expeditionSkins[sid].orEmpty()) {
            val interval = theme.interval
            if (interval > 0) {
                if (cast % interval != 0) continue
            } else {
                if (elapsedSec - (expeditionLastUse[theme.key] ?: 0f) < -interval) continue
                expeditionLastUse[theme.key] = elapsedSec
            }
            val pulse = theme.pulse
            val radius = if (pulse == Pulse.LINK) 0.78f else 0.49f
            val damage = scaledAtk * theme.power * (1f + .20f * (skinStar(theme.skinId) - 1))
            fun flash(kind: EffectKind, ax: Float, az: Float, bx: Float = ax, bz: Float = az, width: Float = radius) {
                effects.add(LiveEffect(nextId++, kind, ax, az, bx, bz, width, theme.tint, .34f, .34f))
            }
            when (pulse) {
                Pulse.CROSS -> {
                    flash(EffectKind.BEAM, x - radius, z, x + radius, z, .065f)
                    flash(EffectKind.BEAM, x, z - radius, x, z + radius, .065f)
                }
                Pulse.SLASH -> for (i in -1..1) flash(EffectKind.WIND_BLADE, x + i * .12f, z + i * .08f)
                Pulse.NOVA, Pulse.EMBER -> flash(EffectKind.BOOM, x, z)
                Pulse.FREEZE, Pulse.SLOW, Pulse.MARK -> flash(EffectKind.PING, x, z)
                else -> flash(EffectKind.SHOCKWAVE, x, z)
            }
            // Select the nearest eligible targets before damage can mutate the enemy list.
            val nearby = enemies.filter {
                it.hp > 0f && !it.burrowed && (spec.hitsFlying || !it.isFlying) &&
                    hypot(it.x - x, it.z - z) <= radius
            }.sortedBy { hypot(it.x - x, it.z - z) }.take(theme.limit)
            var lastX = x
            var lastZ = z
            for (enemy in nearby) {
                val element = if (sid == "gun") gunElement else spec.element
                if (applyDamage(enemy, damage, element, sid, allowProc = false) <= 0f) continue
                when (pulse) {
                    Pulse.EMBER -> if (!enemy.spec.immuneFire) {
                        enemy.burnTimer = maxOf(enemy.burnTimer, negativeDuration(enemy, 2f))
                        enemy.burnDps = maxOf(enemy.burnDps, damage * .22f)
                    }
                    Pulse.STUN -> applyControl(enemy, ControlType.STUN, 1f)
                    Pulse.FREEZE -> applyControl(enemy, ControlType.FREEZE, 1.2f)
                    Pulse.SLOW -> applyControl(enemy, ControlType.SLOW, 2f)
                    Pulse.PUSH -> applyControl(enemy, ControlType.KNOCKBACK, .26f)
                    Pulse.PULL -> applyControl(enemy, ControlType.PULL, .13f)
                    Pulse.MARK -> {
                        enemy.vulnerableTimer = maxOf(enemy.vulnerableTimer, negativeDuration(enemy, 3f))
                        enemy.vulnerablePct = maxOf(enemy.vulnerablePct, .12f)
                    }
                    Pulse.SHOCK, Pulse.LINK -> {
                        if (pulse == Pulse.SHOCK) applyControl(enemy, ControlType.PARALYZE, 1f)
                        flash(EffectKind.LIGHTNING, lastX, lastZ, enemy.x, enemy.z, .055f)
                        lastX = enemy.x
                        lastZ = enemy.z
                    }
                    else -> Unit
                }
            }
        }
    }

    /** Original Gen 1–4 and prismatic cast effects. */
    private fun dispatchOnCastSkinTriggers(sid: String, castIdx: Int, originX: Float, tgt: LiveEnemy, atk: Float, mul: Float) {
        when (sid) {
            "thermo", "cryo", "crawler", "antimatter", "quantum_orb" -> skinGroupA.cast(sid, castIdx, originX, tgt, atk, mul)
            else -> fieldSkins.cast(sid, castIdx, tgt, atk)
        }
    }

    private fun recordSkillHitForSkins(sourceSkill: String, target: LiveEnemy) {
        if (sourceSkill == "gun") return
        // Lethal hits also count. Never credit damage dealt by a skin to the same counter again.
        val hits = (skinHitCounts[sourceSkill] ?: 0) + 1
        skinHitCounts[sourceSkill] = hits
        val atkNow = effectiveAtk() * SKIN_PROC_SCALE
        when (sourceSkill) {
            "thermo", "cryo", "arc", "vibro_blade", "quantum_orb" -> skinGroupA.hit(sourceSkill, target, hits, atkNow)
            "star_barrage", "swarm_drone" -> fieldSkins.hit(sourceSkill, target, hits, atkNow)
        }
    }

    private fun cryoMassSpeed() = if ("cryo_slow_heavy" in takenEntryIds) .70f else 1f

    /** Aim once per child at a different live enemy beyond the impact, then fly straight.
     * Spread the chosen rays across the rear wave without sorting the whole field. */
    private fun splitGiantCone(
        parent: LiveBullet, originId: Int, x: Float, z: Float, out: MutableList<LiveBullet>,
    ) {
        val speed = hypot(parent.vx, parent.vz)
        if (speed <= 0f) return
        val used = IntArray(5)
        val rays = FloatArray(used.size)
        for (i in used.indices) {
            var best: LiveEnemy? = null
            var bestSpread = -1f
            var bestRay = 0f
            candidate@ for (other in enemies) {
                if (other.id == originId || other.z <= z || other.hp <= 0f || other.burrowed || other.revivingSec > 0f) continue
                val dx = other.x - x
                val ray = dx / (abs(dx) + (other.z - z))
                var spread = 2f
                for (j in 0 until i) {
                    if (other.id == used[j]) continue@candidate
                    spread = minOf(spread, abs(ray - rays[j]))
                }
                if (spread > bestSpread || spread == bestSpread && other.z > (best?.z ?: z)) {
                    best = other
                    bestSpread = spread
                    bestRay = ray
                }
            }
            val target = best ?: break
            used[i] = target.id
            rays[i] = bestRay
            val dx = target.x - x
            val dz = target.z - z
            val travel = hypot(dx, dz) / speed
            val targetY = if (target.isFlying) .24f else .08f
            out.emitCast(parent.copy(
                id = nextId++, x = x, z = z,
                vx = dx / travel, vz = dz / travel, vy = (targetY - parent.y) / travel.coerceAtLeast(.08f),
                life = 1.25f / (SKILL_PROJECTILE_SPEED_SCALE * cryoMassSpeed()),
                reboundLeft = if (parent.skillMetaLv >= 22) 1 else 0,
                isSuper = false, isSplitChild = true, hitIds = mutableSetOf(originId), scatteredOnce = false,
                lastCryoX = Float.NaN, lastCryoZ = Float.NaN, spawnedComboPool = false,
                visualScale = 1.22f * SKILL_AREA_SCALE, hitWidth = .11f * SKILL_AREA_SCALE,
            ))
        }
    }

    private fun emitBladeShards(x: Float, z: Float, originId: Int, out: MutableList<LiveBullet>) {
        val speed = 1.6f * (1f + bonuses.skillSpeedBonus)
        val nearest = enemies.asSequence().filter { it.hp > 0f && it.id != originId && !it.burrowed }
            .minByOrNull { hypot(it.x - x, it.z - z) }
        val angle = if (nearest != null) atan2(nearest.z - z, nearest.x - x) else 0f
        repeat(4) { i ->
            val heading = angle + i * 1.5707964f
            out.emitCast(LiveBullet(
                id = nextId++, x = x, z = z, y = .12f, vx = cos(heading) * speed, vz = sin(heading) * speed,
                damage = effectiveAtk() * bonuses.bladeIceShardPct, element = ElementType.ICE,
                colorHex = 0xFF7DD3FC, pierceLeft = 1, canSplit = false, visualScale = .72f,
                sourceSkill = "cryo", life = .4f, isSplitChild = true, hitIds = mutableSetOf(originId), fragment = true,
            ))
        }
    }

    // Four separate hits share one visual. Keep the impact centre fixed if a gem moves the victim.
    private fun gunBlast(x: Float, z: Float, primary: Float, incendiary: Boolean) {
        val radius = (if (incendiary) .26f else .28f) * GUN_EXPLOSIVE_RADIUS_SCALE * gunExplosionRadiusMul
        val damage = SecondaryDamage.gunBlast(primary) * gunExplosionDamageMul
        emitCoalescedBoom(x, z, radius, 0xFFFF6B35, .28f, .55f * sqrt(gunExplosionRadiusMul))
        for (near in enemies) {
            if (near.hp <= 0f || near.burrowed || near.revivingSec > 0f) continue
            val dx = near.x - x
            val dz = near.z - z
            if (dx * dx + dz * dz > radius * radius) continue
            if (incendiary && !near.spec.immuneFire)
                near.burnTimer = maxOf(near.burnTimer, negativeDuration(near, 3f))
            repeat(SecondaryDamage.BURSTS) {
                if (near.hp > 0f) applyDamage(near, damage, ElementType.FIRE, "gun",
                    allowProc = false, gemProcRate = .85f, explosion = true)
            }
        }
    }

    private fun magneticPulse(x: Float, z: Float) {
        val damage = SecondaryDamage.magnetic(effectiveAtk())
        effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, x, z, radius = .30f,
            colorHex = 0xFFA78BFA, life = .26f, maxLife = .26f))
        for (near in enemies) {
            if (near.hp <= 0f || near.burrowed || near.revivingSec > 0f || hypot(near.x - x, near.z - z) > .30f) continue
            if (applyDamage(near, damage, ElementType.ELECTRIC, "arc", allowProc = false, gemProcRate = .85f) != 0f)
                near.shockTimer = maxOf(near.shockTimer, negativeDuration(near, 2f))
        }
    }

    private fun napalmBase(
        atk: Float = effectiveSkillAtk(ElementType.FIRE),
        scale: Float = bonuses.activeSkillScale("napalm", skillLevels["napalm"] ?: 1,
            skillRunTier["napalm"] ?: 1, coreEntrySkillDmgMul["napalm"] ?: 1f),
    ) = atk * .44f * scale * (1f + fireEntryDamage("napalm_sulfur"))

    private fun emitEntryFragments(
        out: MutableList<LiveBullet>, originId: Int, x: Float, z: Float, skill: String,
        element: ElementType, count: Int, damage: Float,
    ) {
        val speed = 1.6f * (1f + bonuses.skillSpeedBonus)
        val color = when (element) {
            ElementType.FIRE -> 0xFFFF8C45
            ElementType.ICE -> 0xFF7DD3FC
            else -> 0xFFC084FC
        }
        repeat(count) { i ->
            val angle = 1.5707964f + i * (6.2831855f / count)
            out.emitCast(LiveBullet(
                id = nextId++, x = x, z = z, y = .12f, vx = cos(angle) * speed, vz = sin(angle) * speed,
                damage = damage, element = element, colorHex = color, pierceLeft = 1, canSplit = false,
                visualScale = .72f, sourceSkill = skill, life = .50f, isSplitChild = true,
                hitIds = mutableSetOf(originId), fragment = true,
                cryoConeFragment = skill == "cryo", skillMetaLv = skillLevels[skill] ?: 1,
            ))
        }
    }

    /** Check shock at contact, before impact effects can move or change the target. */
    private fun airstrikePercentBonus(target: LiveEnemy): Float {
        if (bonuses.pctHpAirstrike <= 0f || target.shockTimer <= 0f) return 0f
        return calcL2ElementPercentDamage(target.maxHp, bonuses.pctHpAirstrike, bonuses.panelAttack(), AIRSTRIKE_GEM_CAP)
    }

    /** Crit, physical and explosion modifiers are applied once by the normal damage path.
     * The hit cannot generate skin charges. The shock gem stays on its own capped path. */
    internal fun coralBurstHit(target: LiveEnemy, power: Float): Boolean {
        val bonus = airstrikePercentBonus(target)
        val dealt = applyDamage(target, power, ElementType.PHYSICAL, "star_barrage", triggerSkillHit = false)
        if (dealt == 0f) return false
        if (bonus > 0f) applyDirectPercentDamage(target, bonus, ElementType.PHYSICAL, "star_barrage")
        return true
    }

    private fun emitBarrageShards(x: Float, z: Float) {
        val neutral = bonuses.gemValue("barrage_frag_ag")
        val physical = bonuses.gemValue("barrage_frag_p")
        if (neutral <= 0f && physical <= 0f) return
        val speed = 1.6f * (1f + bonuses.skillSpeedBonus)
        val atk = effectiveSkillAtk(ElementType.PHYSICAL)
        // Each equipped slot throws a distinct pair. The fragments have no gun or explosive effects.
        fun pair(coefficient: Float, angle: Float, untyped: Boolean) {
            val vx = cos(angle) * speed
            val vz = sin(angle) * speed
            for (side in -1..1 step 2) {
                bullets.emitCast(LiveBullet(
                    id = nextId++, x = x, z = z, y = .1f, vx = side * vx, vz = side * vz,
                    damage = atk * coefficient, element = ElementType.PHYSICAL,
                    colorHex = if (untyped) 0xFFFFF1C7 else 0xFFFF9B56,
                    pierceLeft = 1, canSplit = false, visualScale = .74f,
                    sourceSkill = "star_barrage", life = .48f, isSplitChild = true,
                    fragment = true, neutralFragment = untyped,
                ))
            }
        }
        val angle = rng.nextFloat() * 3.1415927f
        if (neutral > 0f) pair(neutral, angle, true)
        if (physical > 0f) pair(physical, angle + 1.5707964f, false)
    }

    private fun updateBullets(sdt: Float) {
        val spawnedSplits = mutableListOf<LiveBullet>()
        bullets.forEach { b ->
            castBypass = b.bypassReduction
            if (b.sawSpin != 0f) {
                val a = b.sawSpin * sdt
                val vx = b.vx
                b.vx = vx * cos(a) - b.vz * sin(a)
                b.vz = vx * sin(a) + b.vz * cos(a)
            }
            advanceFieldShot(b, sdt)
            if (b.life <= 0f) return@forEach
            val isWideBlade = b.hitWidth > 0.20f
            for (e in enemies) {
                if (e.hp <= 0f || e.burrowed) continue
                // Cheap axis bounds first. Avoid a boxed hit-ID lookup and hypot for distant pairs.
                val dz = e.z - b.z
                if (b.sourceSkill == "zero_field" && e.aboveGround) continue
                val radius = e.hitRadius + b.hitWidth
                if (abs(dz) > (if (isWideBlade) e.hitRadius + 0.14f else radius)) continue
                val dx = e.x - b.x
                if (abs(dx) > radius || e.id in b.hitIds) continue
                if (isWideBlade || hypot(dx, dz) <= radius) {
                    b.hitIds.add(e.id)
                    // Shield block charges halt finite-pierce projectiles when pierceLeft <= 1!
                    if (e.blocksLeft > 0 && b.pierceLeft <= 1) {
                        e.blocksLeft--
                        e.hitFlash = 0.14f
                        emitVfx(VfxEvent(VfxKind.SHIELD_HIT, b.x, b.z, y = b.y + 0.04f, colorHex = 0xFF60A5FA, scale = 0.9f))
                        b.life = 0f
                        break
                    }
                    if (b.fragment) {
                        // Only the physical pants shards inherit the barrage bonus. Legacy bracer
                        // fragments are neutral, and a blocked or evaded projectile cannot proc it.
                        val airPctBonus = if (b.sourceSkill == "star_barrage" && !b.neutralFragment)
                            airstrikePercentBonus(e) else 0f
                        val dealt = applyDamage(e, b.damage, b.element, b.sourceSkill,
                            isProjectile = true, fromFront = b.vz > abs(b.vx),
                            explosion = false, neutral = b.neutralFragment, triggerSkillHit = false)
                        if (b.sourceSkill == "thermo" && e.hp <= 0f) e.killedByThermoSpark = true
                        if (dealt != 0f && airPctBonus > 0f) {
                            applyDirectPercentDamage(e, airPctBonus, ElementType.PHYSICAL, b.sourceSkill)
                        }
                        if (b.sourceSkill == "arc" && b.element == ElementType.ELECTRIC && dealt != 0f &&
                            "arc_particle" in takenEntryIds) applyControl(e, ControlType.PARALYZE, .5f)
                        if (b.element == ElementType.ICE && dealt != 0f) {
                            if (!b.cryoConeFragment || b.sourceSkill == "cryo" && b.skillMetaLv >= 2) {
                                applyIceFreeze(e, .5f)
                            } else if (b.sourceSkill == "zero_field" && b.skillMetaLv >= 10) {
                                applyIceFreeze(e, 1f)
                            }
                            // Blade gem shards are also ICE and attributed to cryo, but are not split cones.
                            if (b.cryoConeFragment && "cryo_mini_frost" in takenEntryIds) {
                                applyFrostbite(e, if (b.skillMetaLv >= 31) 3 else 2, 10f)
                            }
                        }
                        if (--b.pierceLeft > 0) continue
                        b.life = 0f
                        break
                    }
                    when (b.sourceSkill) {
                        "singularity" -> applyDamage(e, b.damage, ElementType.WIND, "singularity",
                            isProjectile = true, triggerSkillHit = false)
                        "thermo" -> {
                            // Pin the blast to its impact point. Knockback and teleport may move the direct target.
                            val x = e.x
                            val z = e.z
                            val r = b.aoeRadius.coerceAtLeast(0.32f * SKILL_AREA_SCALE)
                            val blast = bonuses.gemValue("thermo_blast_h") + bonuses.gemValue("thermo_blast_a") +
                                bonuses.gemValue("thermo_blast_b") + fireEntryDamage("thermo_dmg")
                            val impact = bonuses.gemValue("thermo_impact_h") + bonuses.gemValue("thermo_impact_a") + bonuses.gemValue("thermo_impact_p") +
                                fireEntryDamage("thermo_impact")
                            val splash = SecondaryDamage.blast(b.damage) * (1f + blast)
                            if ("thermo_spark" in takenEntryIds)
                                emitEntryFragments(spawnedSplits, e.id, x, z, "thermo", ElementType.FIRE, 3, SecondaryDamage.spark(b.damage))
                            val kb = (if (b.isSuper) .30f else if (b.skillMetaLv >= 10) .22f else .15f) *
                                (coreEntrySkillKbMul["thermo"] ?: 1f) * (1f + (bonuses.perSkillGemKbBonus["thermo"] ?: 0f))
                            val burnBonus = bonuses.perSkillGemDurBonus["thermo"] ?: 0f
                            val ignition = burnBonus + if ("thermo_burn" in takenEntryIds)
                                StarportSkillData.entryById.getValue("thermo_burn").durAdd else 4.5f
                            val burnDps = effectiveAtk() * (if (b.isSuper) .30f else .18f) * b.skillMul
                            val poolSec = bonuses.gemValue("thermo_pool_b")
                            if (poolSec > 0f) {
                                pools.emitCast(LivePool(nextId++, x, z, r, PoolKind.FIRE, poolSec, poolSec, burnDps, thermoPool = true))
                            }
                            emitCoalescedBoom(x, z, radius = r, colorHex = 0xFFFF6B35, life = if (b.isSuper) 0.72f else 0.56f, vfxScale = (if (b.isSuper) 2.2f else 1.55f) * SKILL_AREA_SCALE)
                            effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, x, z, radius = r * 1.40f, colorHex = 0xFFFDE047, life = 0.44f, maxLife = 0.44f))
                            enemies.forEach { nb ->
                                if (nb.hp > 0f && !nb.burrowed && hypot(nb.x - x, nb.z - z) <= r + nb.hitRadius) {
                                    val direct = nb.id == e.id
                                    val burningBefore = nb.permanentBurn || nb.burnTimer > 0f || nb.elecBurnTimer > 0f || nb.windBurnTimer > 0f
                                    // Roll projectile evasion and hit procs once. Only the blast takes explosion bonuses.
                                    val impactHit = direct && applyDamage(nb, b.damage * (1f + impact), ElementType.FIRE, "thermo",
                                        isProjectile = true, explosion = false, triggerSkillHit = !b.isSplitChild) != 0f
                                    val blastHit = (!direct || impactHit) && applyDamage(nb, splash, ElementType.FIRE, "thermo",
                                        allowProc = false, explosion = true) != 0f
                                    val hit = impactHit || blastHit
                                    if (hit) skinGroupA.blastMark(nb)
                                    tryCombatKnockback(nb, kb)
                                    if (hit && (!nb.spec.immuneFire || b.skillMetaLv >= 31)) {
                                        val duration = negativeDuration(nb, ignition)
                                        nb.thermoBodyDamage = b.damage
                                        nb.thermoIgnition = maxOf(nb.thermoIgnition, duration)
                                        nb.burnTimer = maxOf(nb.burnTimer, duration)
                                        nb.burnDps = maxOf(nb.burnDps, burnDps)
                                        if (percentTrial.hitOnly) {
                                            if (burningBefore) thermoTrialHit(nb)
                                        } else if (bonuses.pctHpThermo > 0f && nb.thermoBurnTimer <= 0f) {
                                            nb.thermoBurnTimer = negativeDuration(nb, ignition - .5f)
                                        }
                                    }
                                }
                            }
                            // Armguard gem (thermo_rebound_ag): rebound 1 enhanced secondary thermo missile toward next live target!
                            if (bonuses.thermoReboundEnabled && !b.isSplitChild) {
                                val nextT = enemies.asSequence().filter { it.id != e.id && it.hp > 0f && !it.burrowed }
                                    .minByOrNull { hypot(it.x - x, it.z - z) }
                                val dx = nextT?.let { it.x - x } ?: -b.vx
                                val dz = nextT?.let { it.z - z } ?: -b.vz
                                val len = hypot(dx, dz).coerceAtLeast(.01f)
                                val speed = 2.65f * SKILL_PROJECTILE_SPEED_SCALE * (1f + bonuses.skillSpeedBonus)
                                spawnedSplits.emitCast(LiveBullet(
                                    id = nextId++, x = x, z = z, y = b.y,
                                    vx = dx / len * speed, vz = dz / len * speed,
                                    damage = b.damage * 1.10f, element = ElementType.FIRE, colorHex = 0xFFFACC15,
                                    pierceLeft = 1, canSplit = false, visualScale = b.visualScale,
                                    sourceSkill = "thermo", life = maxOf(1.1f, len / speed + .10f), isSplitChild = true,
                                    hitIds = mutableSetOf(e.id), hitWidth = b.hitWidth, aoeRadius = r,
                                    isSuper = b.isSuper, skillMul = b.skillMul, skillMetaLv = b.skillMetaLv,
                                ))
                            }
                        }
                        "cryo" -> {
                            val x = e.x
                            val z = e.z
                            val damage = if (b.skillMetaLv >= 18 && e.paralyzeTimer > 0f) b.damage * 2f else b.damage
                            val dealt = applyDamage(e, damage, ElementType.ICE, "cryo", allowProc = true,
                                isProjectile = true, fromFront = b.vz > abs(b.vx), impact = b)
                            if (dealt != 0f) {
                                b.lastCryoX = x
                                b.lastCryoZ = z
                                if (b.skillMetaLv >= 31) applyNonGemPercent(e, e.maxHp * .02f, ElementType.ICE, "cryo")
                                emitVfx(VfxEvent(VfxKind.ICE_SHATTER, x, z, colorHex = 0xFF4CC9F0,
                                    scale = (if (b.isSuper) 1.65f else 1.15f) * SKILL_AREA_SCALE))
                                applyFrostbite(e, if (b.skillMetaLv >= 31) 3 else 2,
                                    if ("cryo_frostbite_inf" in takenEntryIds) 10f else 5.5f)
                                applyControl(e, ControlType.SLOW, 3.6f)
                                if (!b.scatteredOnce) {
                                    b.scatteredOnce = true
                                    if ("cryo_scatter" in takenEntryIds) {
                                        val shard = if ("cryo_mini_dmg" in takenEntryIds) 1.8f else 1f
                                        emitEntryFragments(spawnedSplits, e.id, x, z, "cryo", ElementType.ICE, 3,
                                            SecondaryDamage.iceShard(effectiveAtk()) * shard)
                                    }
                                }
                                if (b.isSuper && !b.isSplitChild) splitGiantCone(b, e.id, x, z, spawnedSplits)
                                // Full child cones inherit the giant's freeze and ice field, but cannot fork recursively.
                                val enhancedCone = b.isSuper || b.isSplitChild
                                val freeze = when {
                                    enhancedCone -> 2.5f
                                    b.skillMetaLv >= 14 -> 2.2f
                                    "cryo_freeze" in takenEntryIds -> 2f
                                    else -> 1.8f
                                }
                                applyIceFreeze(e, freeze + bonuses.cryoExtraFreezeSec, bonusDeepChance = if (enhancedCone) .25f else 0f)
                                if ("cryo_heavy" in takenEntryIds) tryCombatKnockback(e, .15f * 2f)
                                if ((enhancedCone || b.skillMetaLv >= 26) && !b.spawnedComboPool) {
                                    b.spawnedComboPool = true
                                    pools.emitCast(LivePool(nextId++, x, z, radius = .44f * SKILL_AREA_SCALE,
                                        kind = PoolKind.ICE, life = 3.6f, maxLife = 3.6f,
                                        dps = effectiveAtk() * .72f * b.skillMul, hitsFlying = enhancedCone))
                                }
                            }
                        }
                        "vibro_blade" -> {
                            // Rule 5 L2 气刃百 (50k/100k/150k× cap vs Burning!)
                            val bladePctAdd = if (bonuses.pctHpBlade > 0f && e.burnTimer > 0f) {
                                calcL2ElementPercentDamage(e.maxHp, bonuses.pctHpBlade, bonuses.panelAttack(), L2_PERCENT_ATK_CAP_MUL)
                            } else 0f
                            val hitX = e.x
                            val hitZ = e.z
                            val frozen = e.isFrozenAny
                            val ignited = e.burnTimer > 0f || e.thermoBurnTimer > 0f || e.elecBurnTimer > 0f || e.permanentBurn
                            val dmgDealt = applyDamage(e, b.damage + bladePctAdd, ElementType.WIND, "vibro_blade", allowProc = true,
                                isProjectile = true, fromFront = b.vz > abs(b.vx), triggerSkillHit = !b.isSplitChild,
                                impact = b, includesPercent = bladePctAdd > 0f)
                            if (dmgDealt != 0f) {
                                if (!b.isSplitChild && "blade_wave" in takenEntryIds && ++bladeWaveContacts == 3) {
                                    bladeWaveContacts = 0
                                    bladeShockwave(hitX, hitZ, b.damage)
                                }
                                if (!b.isSplitChild && frozen && bonuses.bladeIceShardPct > 0f) {
                                    emitBladeShards(hitX, hitZ, e.id, spawnedSplits)
                                }
                                val fire = bonuses.gemValue("blade_fire_boom_a")
                                if (!b.isSplitChild && ignited && fire > 0f) {
                                    val radius = .32f * SKILL_AREA_SCALE
                                    emitCoalescedBoom(hitX, hitZ, radius, 0xFFFF8A43, .30f)
                                    for (nb in enemies) {
                                        if (nb.hp <= 0f || nb.burrowed || hypot(nb.x - hitX, nb.z - hitZ) > radius + nb.hitRadius) continue
                                        applyDamage(nb, effectiveAtk() * fire, ElementType.FIRE, "vibro_blade",
                                            allowProc = false, explosion = true)
                                    }
                                }
                                val kbBase = if (b.skillMetaLv >= 22) 0.38f else 0.28f
                                val kbMul = if (b.skillMetaLv >= 26 && e.isFrozenAny) 3.0f else 1.0f // Lv.26 +200% KB vs Frozen!
                                val bladeKb = if (b.isSplitChild) 1f else
                                    (coreEntrySkillKbMul["vibro_blade"] ?: 1f) * (1f + (bonuses.perSkillGemKbBonus["vibro_blade"] ?: 0f))
                                tryCombatKnockback(e, kbBase * kbMul * bladeKb)
                                applyControl(e, ControlType.STUN, 0.35f * KNOCKBACK_EFFECT_SCALE)
                                if (b.skillMetaLv >= 22 && rng.nextFloat() < 0.20f) applyIceFreeze(e, 1.0f)
                                applyGrievous(e, if (b.skillMetaLv >= 14) 6.0f else 4.5f)
                                if (b.isSuper && !b.spawnedComboPool) {
                                    b.spawnedComboPool = true
                                    val vxDir = if (hitX >= 0f) -0.52f else 0.52f
                                    pools.emitCast(LivePool(nextId++, hitX, hitZ.coerceIn(WALL_Z + 0.30f, SPAWN_Z - 0.1f), radius = 0.38f * SKILL_AREA_SCALE, kind = PoolKind.VORTEX, life = 3.6f, maxLife = 3.6f, dps = effectiveAtk() * 0.65f * b.skillMul, hitsFlying = true, vx = vxDir * windSpeedScale, vz = 0.38f * windSpeedScale))
                                }
                            }
                        }
                        else -> {
                            val contactX = e.x
                            val contactZ = e.z
                            val contact = applyDamage(e, b.damage, b.element, b.sourceSkill, allowProc = true,
                                isProjectile = true, fromFront = b.vz > abs(b.vx), impact = b)
                            // A dodged or immune hit must not trigger on-hit cards.
                            if (contact == 0f && b.sourceSkill == "gun") {
                                if (--b.pierceLeft <= 0) { b.life = 0f; break }
                                continue
                            }
                            if (b.chronoPush && contact != 0f) applyControl(e, ControlType.KNOCKBACK, .20f)
                            if (b.element == ElementType.FIRE && !e.spec.immuneFire) {
                                val fireTier = if (b.sourceSkill == "gun") gunElementTier else 0
                                e.burnTimer = maxOf(e.burnTimer, negativeDuration(e, 3.0f + fireTier * 1.5f))
                                e.burnDps = maxOf(e.burnDps, b.damage * (0.35f + fireTier * 0.15f))
                            } else if (b.element == ElementType.ICE) {
                                val iceTier = if (b.sourceSkill == "gun") gunElementTier else 0
                                applyFrostbite(e, 1 + iceTier)
                                applyControl(e, ControlType.SLOW, 2.0f + iceTier * 0.8f)
                                if (rng.nextFloat() < (.18f * (1 + iceTier))) applyIceFreeze(e, 1.1f + iceTier * 0.35f)
                                // 分裂冰片 (Ice Gun hitting Frozen target scatters 4 small ice shards!)
                                if (evoIceShards && !b.isSplitChild && e.isFrozenAny && b.sourceSkill == "gun") {
                                    // Lock up to four neighbours at impact. Unassigned shards fan out.
                                    var launched = 0
                                    var scan = 0
                                    while (launched < 4) {
                                        var ang = launched * (PI.toFloat() / 2f)
                                        while (scan < enemies.size) {
                                            val other = enemies[scan++]
                                            if (other === e || other.hp <= 0f || other.burrowed || other.revivingSec > 0f) continue
                                            val sx = other.x - e.x
                                            val sz = other.z - e.z
                                            if (sx * sx + sz * sz > .9f * .9f) continue
                                            ang = atan2(sx, sz)
                                            break
                                        }
                                        launched++
                                        spawnedSplits.emitCast(
                                            LiveBullet(
                                                id = nextId++, x = e.x, z = e.z, y = b.y,
                                                vx = sin(ang) * 2.15f, vz = cos(ang) * 2.15f,
                                                damage = SecondaryDamage.iceShard(effectiveAtk()), gunIceShard = true,
                                                element = ElementType.ICE, colorHex = 0xFF7DD3FC,
                                                pierceLeft = 1, canSplit = false, visualScale = 0.65f,
                                                sourceSkill = "gun", life = 0.42f, isSplitChild = true, hitIds = mutableSetOf(e.id),
                                            )
                                        )
                                    }
                                }
                            } else if (b.element == ElementType.ELECTRIC) {
                                val elecTier = if (b.sourceSkill == "gun") gunElementTier else 0
                                e.shockTimer = maxOf(e.shockTimer, negativeDuration(e, 2.0f + elecTier * 1.0f))
                                if (rng.nextFloat() < (0.22f + elecTier * 0.14f)) applyControl(e, ControlType.PARALYZE, 0.55f + elecTier * 0.20f)
                                if (elecTier > 0) {
                                    enemies.filter { it.id != e.id && it.hp > 0f && hypot(it.x - e.x, it.z - e.z) < 0.42f }
                                        .take(elecTier + 1)
                                        .forEach { nb ->
                                            effects.add(LiveEffect(nextId++, EffectKind.BEAM, e.x, e.z, nb.x, nb.z, radius = 0.04f, colorHex = 0xFFA78BFA, life = 0.18f, maxLife = 0.18f))
                                            applyDamage(nb, b.damage * 0.36f, ElementType.ELECTRIC, "gun", allowProc = false, gemProcRate = 0.85f)
                                            nb.shockTimer = maxOf(nb.shockTimer, negativeDuration(nb, 2.0f))
                                        }
                                }
                            }
                            val incendiary = b.sourceSkill == "gun" && b.element == ElementType.FIRE && gunElementTier > 0
                            if (b.explosive || incendiary) gunBlast(contactX, contactZ, b.primaryGunDamage, incendiary)
                            if (b.isMagStorm) magneticPulse(contactX, contactZ)
                            if (b.canSplit && !b.isSplitChild) {
                                val childDmg = SecondaryDamage.split(b.damage, skillLevels["gun"] ?: 1, gunSplitDmgBoost)
                                val splitAngles = if (b.splitQuad) listOf(-1.35f, -0.45f, 0.45f, 1.35f) else listOf(-0.85f, 0.85f)
                                splitAngles.forEach { ang ->
                                    spawnedSplits.emitCast(
                                        LiveBullet(
                                            id = nextId++, x = e.x, z = e.z, y = b.y,
                                            vx = sin(ang) * 2.25f, vz = cos(ang) * 2.25f,
                                            damage = childDmg, element = b.element, colorHex = if (b.splitExplosive) 0xFFFF6B35 else 0xFFFACC15,
                                            pierceLeft = 1, canSplit = false, explosive = b.splitExplosive, primaryGunDamage = b.damage,
                                            visualScale = 0.72f, sourceSkill = "gun", life = 0.45f,
                                            isSplitChild = true, hitIds = mutableSetOf(e.id),
                                        )
                                    )
                                }
                            }
                        }
                    }
                    b.pierceLeft--
                    if (b.pierceLeft <= 0) {
                        b.life = 0f; break
                    }
                }
            }
        }
        bullets.addAll(spawnedSplits)
        bullets.removeAll { shot ->
            val finished = shot.life <= 0f || shot.z > SPAWN_Z + .25f || shot.z < 0f || abs(shot.x) > 1.18f
            // Even a piercing cone which leaves the arena triggers once at its last real hit.
            if (finished && shot.lastCryoX.isFinite() && bonuses.cryoEndBoomChance > 0f &&
                rng.nextFloat() < bonuses.cryoEndBoomChance) {
                val x = shot.lastCryoX
                val z = shot.lastCryoZ
                val radius = .38f * SKILL_AREA_SCALE
                val freeze = bonuses.gemSecondary("cryo_end_boom_p").takeIf { it > 0f } ?: 1f
                effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, x, z, radius = radius, colorHex = 0xFF7DD3FC, life = .38f, maxLife = .38f))
                for (nb in enemies) {
                    if (nb.hp <= 0f || nb.burrowed || hypot(nb.x - x, nb.z - z) > radius + nb.hitRadius) continue
                    applyDamage(nb, shot.damage * .55f, ElementType.ICE, "cryo", allowProc = false, explosion = true)
                    applyIceFreeze(nb, freeze)
                }
            }
            finished
        }
    }

    internal fun crawlerWidth(previewEntry: String? = null): Float = when {
        previewEntry == "crawler_tank" || previewEntry == "crawler_tank_wave" ||
            "crawler_tank" in takenEntryIds || "crawler_tank_wave" in takenEntryIds -> .714f
        previewEntry == "crawler_armored" || "crawler_armored" in takenEntryIds -> .610f
        else -> CRAWLER_WIDTH
    }

    private fun updateCrawlers(sdt: Float) {
        val cLv = skillLevels["crawler"] ?: 0
        val crwWidth = crawlerWidth() * .5f
        val slowSec = bonuses.crawlerExtraSlowSec + (if ("crawler_slow" in takenEntryIds) 4f else 0f)
        val physAtk = effectiveSkillAtk(ElementType.PHYSICAL)
        crawlers.forEach { c ->
            castBypass = c.bypassReduction
            val motion = (sdt - c.departureIn).coerceAtLeast(0f)
            c.departureIn = (c.departureIn - sdt).coerceAtLeast(0f)
            if (motion <= 0f) return@forEach
            c.z += c.speed * motion
            if (c.skinVariant != 0) {
                skinGroupA.auxiliaryCrawler(c, motion)
                return@forEach
            }
            val tank = "crawler_tank" in takenEntryIds || "crawler_tank_wave" in takenEntryIds
            if (tank && cLv >= 31) bombard(c, motion)
            skinGroupA.throwCargo(c, motion)
            if (c.leavesFire) {
                c.fireTrailTick -= motion
                if (c.fireTrailTick <= 0f) {
                    pools.emitCast(LivePool(nextId++, c.x, minOf(SPAWN_Z, c.z + .12f),
                        radius = .18f * SKILL_AREA_SCALE, kind = PoolKind.FIRE, life = 2.8f, maxLife = 2.8f,
                        dps = physAtk * .45f, crawlerTar = true))
                    c.fireTrailTick = 0.45f
                }
            }
            val crwHalfDepth = 0.16f * CRAWLER_SIZE_SCALE
            for (e in enemies) {
                if (e.hp <= 0f || e.burrowed || e.revivingSec > 0f) continue
                if (!e.aboveGround && abs(e.x - c.x) < crwWidth && abs(e.z - c.z) < crwHalfDepth) {
                    // Lv.26 +200% damage vs Frozen + Rule 5 L2 车百 (45万倍 cap vs Shocked, missing HP %)!
                    val frozenMul = if (cLv >= 26 && e.isFrozenAny) 3.0f else 1.0f
                    val crawlerPct = if (bonuses.pctHpCrawler > 0f && e.shockTimer > 0f) {
                        calcL2ElementPercentDamage(e.missingHp, bonuses.pctHpCrawler, bonuses.panelAttack(), L2_PERCENT_ATK_CAP_MUL)
                    } else 0f
                    val crushed = applyDamage(e, c.damagePerSec * frozenMul * motion, ElementType.PHYSICAL, "crawler", allowProc = false, gemProcRate = (motion * 3.5f).coerceAtMost(1f))
                    if (crushed == 0f) continue
                    skinGroupA.crush(c, e)
                    if (cLv >= 22 && !c.hasImpacted) {
                        c.hasImpacted = true
                        crawlerBlast(e.x, e.z, physAtk * 2f)
                    }
                    if (crawlerPct > 0f) {
                        applyDirectPercentDamage(e, crawlerPct * motion, ElementType.PHYSICAL, "crawler")
                    }
                    if ("crawler_vuln" in takenEntryIds) {
                        e.vulnerableTimer = maxOf(e.vulnerableTimer, negativeDuration(e, 6f))
                        e.vulnerablePct = maxOf(e.vulnerablePct, .20f)
                    }
                    val charge = "crawler_kb" in takenEntryIds
                    val power = 1f + (if (charge) .75f else 0f) + (if (tank) .60f else 0f)
                    if (charge || cLv >= 18) {
                        val trials = c.stunTrials ?: mutableSetOf<Int>().also { c.stunTrials = it }
                        if (trials.add(e.id)) {
                            if (charge && rng.nextFloat() < .10f) applyControl(e, ControlType.STUN, 1f)
                            if (cLv >= 18 && rng.nextFloat() < .05f) applyControl(e, ControlType.STUN, 2f)
                        }
                    }
                    tryCombatKnockback(e, 0.55f * power * (1f + (bonuses.perSkillGemKbBonus["crawler"] ?: 0f)) * motion)
                    applyControl(e, ControlType.STUN, 0.50f * KNOCKBACK_EFFECT_SCALE)
                    if (slowSec > 0f) applyControl(e, ControlType.SLOW, slowSec)
                }
            }
        }
        crawlers.removeAll { it.z > SPAWN_Z + 0.15f }
    }

    private val windSpeedScale: Float
        get() = StarportSkillData.SINGULARITY_SPEED_SCALE * (1f + bonuses.skillSpeedBonus)

    private fun LiveEnemy.hasNegativeStatus(): Boolean =
        isFrozenAny || fearTimer > 0f || paralyzeTimer > 0f || stunTimer > 0f || slowTimer > 0f || frostTrailSlow ||
            burnTimer > 0f || permanentBurn || elecBurnTimer > 0f || thermoBurnTimer > 0f || windBurnTimer > 0f ||
            shockTimer > 0f || frostbiteStacks > 0 || grievousTimer > 0f || bleedTimer > 0f ||
            vulnerableTimer > 0f || bladeWoundTimer > 0f || brokenTimer > 0f || coralStacks > 0 || coralAftershock > 0f

    private fun windHitGems(e: LiveEnemy) {
        if (bonuses.windMiniDamage > 0f && ++windGemContacts >= 10) {
            windGemContacts -= 10
            // Aim from the field contact at another live target. Each child can hit two units.
            val next = enemies.asSequence().filter { it !== e && it.hp > 0f && !it.burrowed }
                .minByOrNull { hypot(it.x - e.x, it.z - e.z) }
            val dx = (next?.x ?: e.x) - e.x
            val dz = (next?.z ?: (e.z + 1f)) - e.z
            val speed = 2.4f * SKILL_PROJECTILE_SPEED_SCALE * (1f + bonuses.skillSpeedBonus)
            val norm = hypot(dx, dz).coerceAtLeast(.001f)
            bullets.emitCast(LiveBullet(nextId++, e.x, e.z, .12f, dx / norm * speed, dz / norm * speed,
                damage = effectiveAtk() * bonuses.windMiniDamage, element = ElementType.WIND,
                colorHex = 0xFF7FFFE5, pierceLeft = 2, canSplit = false, visualScale = .76f,
                sourceSkill = "singularity", life = 1.6f, isSplitChild = true,
                hitIds = mutableSetOf(e.id), hitWidth = .12f))
            effects.add(LiveEffect(nextId++, EffectKind.WIND_BLADE, e.x, e.z, radius = .20f,
                colorHex = 0xFF7FFFE5, life = .24f, maxLife = .24f))
        }
        if (bonuses.windSpawnBladeChance <= 0f || rng.nextFloat() >= bonuses.windSpawnBladeChance) return
        val speed = 2.4f * SKILL_PROJECTILE_SPEED_SCALE * (1f + bonuses.skillSpeedBonus)
        val count = bonuses.gemSecondary("wind_spawn_blade_g", 2f).toInt().coerceIn(0, 32)
        repeat(count) { index ->
            // Keep the original ±0.22 radian spread for a pair. A single blade goes straight.
            val angle = if (count == 1) 0f else .44f * index / (count - 1) - .22f
            bullets.emitCast(LiveBullet(
                id = nextId++, x = e.x, z = e.z, y = .12f, vx = sin(angle) * speed, vz = cos(angle) * speed,
                damage = effectiveAtk() * .52f, element = ElementType.WIND, colorHex = 0xFF2DD4BF,
                pierceLeft = 3, canSplit = false, visualScale = .95f * SKILL_AREA_SCALE,
                sourceSkill = "vibro_blade", life = .85f, isSplitChild = true,
                hitIds = mutableSetOf(e.id), hitWidth = .30f * SKILL_AREA_SCALE,
            ))
        }
    }

    private fun updatePools(sdt: Float) {
        // The opening pulse counts unique targets across twin fields, excluding later ticks.
        var firstFieldHit: LiveEnemy? = null
        var hitMultiple = false
        // A final eye is appended on expiry. Only process the original pools this frame.
        for (poolIndex in pools.indices) {
            val p = pools[poolIndex]
            castBypass = p.bypassReduction
            p.life -= sdt
            if (p.kind == PoolKind.VORTEX) fieldSkins.windTick(p, sdt)
            val thunder = p.nativeWind && "wind_thunder" in takenEntryIds
            val windLevel = skillLevels["singularity"] ?: 0
            if (thunder && windLevel >= 18) thunderArc(p, sdt)
            // Count contacts at each skill's existing proc cadence, independent of display FPS.
            val gemPulse = p.gemPulseIn <= .00001f
            if (gemPulse) p.gemPulseIn += if (p.kind == PoolKind.VORTEX) 1f / 3f else .4f
            p.gemPulseIn -= sdt
            // Full-map roaming wind vortex: sweeps width [-0.82..+0.82] & drives enemies backward toward rear portals!
            if (p.kind == PoolKind.VORTEX) {
                p.roamPhase += sdt * 2.2f
                p.x += p.vx * sdt
                if (p.x > 0.82f) { p.x = 0.82f; p.vx = -abs(p.vx) }
                else if (p.x < -0.82f) { p.x = -0.82f; p.vx = abs(p.vx) }
                p.z += p.vz * sdt
                if (p.z >= SPAWN_Z - 0.14f) {
                    p.z = SPAWN_Z - 0.14f
                    p.vz = -abs(p.vz)
                } else if (p.z <= WALL_Z + 0.30f) {
                    p.z = WALL_Z + 0.30f
                    p.vz = abs(p.vz)
                }
            }
            enemies.forEach { e ->
                // Ground-only pools (FIRE / zero_field ICE) strictly NEVER hit flying units!
                if (!p.hitsFlying && e.aboveGround) return@forEach
                val catchRad = if (p.kind == PoolKind.VORTEX) p.radius + e.hitRadius + EYE_MARGIN else p.radius + e.hitRadius
                val dz = e.z - p.z
                val dx = e.x - p.x
                if (abs(dz) > catchRad || abs(dx) > catchRad) return@forEach
                val d = hypot(dx, dz)
                if (d <= catchRad) {
                    when (p.kind) {
                        PoolKind.FIRE -> {
                            if (p.crawlerTar) {
                                val hit = applyDamage(e, p.dps * sdt, ElementType.FIRE, "crawler",
                                    allowProc = false, triggerSkillHit = false)
                                if (hit != 0f) {
                                    e.burnTimer = maxOf(e.burnTimer, negativeDuration(e, 3f))
                                    e.burnDps = maxOf(e.burnDps, p.dps)
                                    if ((skillLevels["crawler"] ?: 0) >= 14) {
                                        applyDirectPercentDamage(e, nonGemPercent(e.maxHp, .03f, bonuses.panelAttack()) * sdt,
                                            ElementType.FIRE, "crawler")
                                    }
                                }
                                return@forEach
                            }
                            if (p.barrageBurn) {
                                // A nuclear field belongs to the barrage. Oil effects cannot attach to it.
                                applyDamage(e, p.dps * sdt, ElementType.FIRE, "star_barrage", allowProc = false,
                                    gemProcRate = (sdt * 2.5f).coerceAtMost(1f), explosion = false)
                                if ((skillLevels["star_barrage"] ?: 0) >= 10)
                                    fieldSkins.slow(e, .30f, .5f)
                                return@forEach
                            }
                            if (p.thermoPool) {
                                applyDamage(e, p.dps * sdt, ElementType.FIRE, "thermo", allowProc = false,
                                    gemProcRate = (sdt * 2.5f).coerceAtMost(1f), explosion = false)
                                if (!e.spec.immuneFire || (skillLevels["thermo"] ?: 0) >= 31) {
                                    e.burnTimer = maxOf(e.burnTimer, negativeDuration(e, 1f))
                                    e.burnDps = maxOf(e.burnDps, p.dps)
                                }
                                return@forEach
                            }
                            val napLv = skillLevels["napalm"] ?: 0
                            // Ground contact has its own skill bonus. The core's burn is paid once on the status clock.
                            val pct = if (napLv >= 22 && (!e.spec.immuneFire || napLv >= 31)) {
                                nonGemPercent(e.hp, .01f, bonuses.panelAttack())
                            } else 0f
                            applyDamage(e, p.dps * sdt, ElementType.FIRE, "napalm", allowProc = false, gemProcRate = (sdt * 2.5f).coerceAtMost(1f))
                            if (pct > 0f) applyDirectPercentDamage(e, pct * sdt, ElementType.FIRE, "napalm")
                            if (!e.spec.immuneFire || napLv >= 31) {
                                e.burnTimer = maxOf(e.burnTimer, negativeDuration(e, 3.5f))
                                if (napLv >= 31) e.permanentBurn = true // Napalm Lv.31: permanent burn until death!
                            }
                            if (p.nativeNapalm && p.ignitionDps > 0f && (!e.spec.immuneFire || napLv >= 31)) {
                                e.oilIgnition = maxOf(e.oilIgnition, negativeDuration(e, 3.5f))
                                e.oilIgnitionDps = maxOf(e.oilIgnitionDps, p.ignitionDps)
                            }
                            if (p.nativeNapalm && (oilSlowBonus > 0f || "napalm_slow" in takenEntryIds) && applyControl(e, ControlType.SLOW, .5f)) {
                                e.oilSlowRemaining = negativeDuration(e, .5f)
                            }
                            applyGrievous(e, 3.5f)
                        }
                        PoolKind.ICE -> {
                            val srcId = if (p.nativeZeroField) "zero_field" else "cryo"
                            val center = p.nativeZeroField && d < p.radius * .5f
                            val bonus = if (center && "zero_core" in takenEntryIds) 2f else 1f
                            val dealt = applyDamage(e, p.dps * sdt * bonus, ElementType.ICE, srcId, allowProc = false, gemProcRate = (sdt * 2.5f).coerceAtMost(1f))
                            if (dealt == 0f) return@forEach
                            if (gemPulse && dealt != 0f && bonuses.iceGemFrostbiteStacks > 0) {
                                applyFrostbite(e, bonuses.iceGemFrostbiteStacks, 10f)
                            }
                            if (p.firstFieldPulse && dealt != 0f) {
                                if (firstFieldHit == null) firstFieldHit = e
                                else if (firstFieldHit !== e) hitMultiple = true
                            }
                            if (rng.nextFloat() < sdt * 2.0f) applyFrostbite(e, 1)
                            val zLv = if (p.nativeZeroField) skillLevels["zero_field"] ?: 0 else 0
                            val slow = if (center && "zero_eye" in takenEntryIds) 1.70f else .85f
                            if (zLv >= 18) fieldSkins.slow(e, .75f, slow)
                            else applyControl(e, ControlType.SLOW, slow)
                            val freezeChance = if (zLv >= 14) sdt * 1.4f else sdt * 0.9f
                            if ((!p.nativeZeroField || zLv >= 6) && rng.nextFloat() < freezeChance) {
                                applyIceFreeze(e, 1.35f, bonusDeepChance = if (zLv >= 14) 0.25f else 0f)
                            }
                        }
                        PoolKind.VORTEX -> {
                            val hasAnyStatus = e.hasNegativeStatus()
                            val wasBurning = e.burnTimer > 0f || e.permanentBurn || e.elecBurnTimer > 0f || e.thermoBurnTimer > 0f
                            val center = if (p.nativeWind && windLevel >= 26 && d < p.radius * .5f) 1.5f else 1f
                            val hit = applyDamage(e, p.dps * sdt * center, ElementType.WIND, "singularity", allowProc = false,
                                gemProcRate = (sdt * 3f).coerceAtMost(1f))
                            if (hit == 0f) return@forEach
                            if (bonuses.pctHpWind > 0f && wasBurning) {
                                // One refreshing three-second burn per target. It continues after the eye leaves.
                                e.windBurnTimer = maxOf(e.windBurnTimer, negativeDuration(e, 3f))
                            }
                            fieldSkins.windContact(p, e)
                            if (gemPulse) windHitGems(e)
                            val sLv = skillLevels["singularity"] ?: 0
                            val pullMul = p.pullScale * (if (sLv >= 31 && hasAnyStatus) 2.0f else 1.0f)
                            val pullSpeed = (if (sLv >= 6) 0.42f else 0.30f) * pullMul
                            val rearDragSpeed = (if (sLv >= 6) 0.72f else 0.56f) * pullMul
                            if (applyControl(e, ControlType.PULL, rearDragSpeed * sdt)) {
                                if (d > 0.04f) {
                                    e.x = (e.x + ((p.x - e.x) / d) * pullSpeed * sdt).coerceIn(-0.88f, 0.88f)
                                }
                                applyControl(e, ControlType.SLOW, 0.45f)
                            }
                            if (p.frostVortex && rng.nextFloat() < sdt * 1.2f) {
                                applyFrostbite(e, 1)
                                applyIceFreeze(e, 1.2f, bonusDeepChance = 0.25f)
                            }
                            if (thunder && applyDamage(e, effectiveAtk() * .25f * sdt, ElementType.ELECTRIC,
                                    "singularity", allowProc = false, triggerSkillHit = false) != 0f && gemPulse) {
                                e.shockTimer = maxOf(e.shockTimer, negativeDuration(e, 2f))
                                applyControl(e, ControlType.PARALYZE, 1f)
                            }
                            if (coreEffectStar("core_napalm") >= 5 && !e.spec.immuneFire) {
                                e.burnTimer = maxOf(e.burnTimer, negativeDuration(e, 2.5f))
                                e.burnDps = maxOf(e.burnDps, effectiveAtk() * 0.35f)
                            }
                        }
                    }
                }
            }
            if (p.life <= 0f) {
                fieldSkins.expire(p)
                if (p.nativeZeroField) expireIceField(p)
                if (p.nativeNapalm && p.ignitionDps > 0f && (skillLevels["napalm"] ?: 0) >= 6) {
                    emitCoalescedBoom(p.x, p.z, p.radius, 0xFFFF7638, .28f)
                    for (near in enemies) {
                        if (near.hp <= 0f || near.burrowed || near.revivingSec > 0f || near.aboveGround) continue
                        if (hypot(near.x - p.x, near.z - p.z) <= p.radius + near.hitRadius) {
                            applyDamage(near, SecondaryDamage.blast(p.dps), ElementType.FIRE, "napalm",
                                allowProc = false, explosion = true)
                        }
                    }
                }
                if (p.nativeWind && !p.finalEye && "wind_end_big" in takenEntryIds) {
                    val life = 3.6f
                    pools.emitCast(LivePool(nextId++, p.x, p.z, p.radius * 1.5f, PoolKind.VORTEX,
                        life, life, p.dps, hitsFlying = true, pullScale = p.pullScale,
                        nativeWind = true, finalEye = true))
                }
            }
            p.firstFieldPulse = false
        }
        if (firstFieldHit != null && !hitMultiple) {
            val refund = bonuses.iceFirstHitCdRefund.coerceIn(0f, .80f)
            cooldowns["zero_field"] = (cooldowns["zero_field"] ?: 0f).coerceAtLeast(0f) * (1f - refund)
            onFeedbackEvent?.invoke("❄ 战靴宝石「霜域减CD」生效：冷却立返 ${(refund * 100).roundToInt()}%！")
        }
        pools.removeAll { it.life <= 0f }
    }

    private fun updateDrones(sdt: Float) {
        if (drones.isEmpty()) return
        val dLv = skillLevels["swarm_drone"] ?: 0
        val baseDt = sdt * (1f + bonuses.skillSpeedBonus.coerceIn(0f, .80f)) *
            (1f + bonuses.gemValue("drone_speed_g") + bonuses.gemValue("drone_speed_p") + .35f * (cardStacks["drone_speed"] ?: 0))
        val bounceCap = bonuses.gemSecondary("drone_wall_ag").takeIf { it > 0f }
            ?: (bonuses.droneWallBounceDmgPct * 5f)
        val boom = bonuses.gemValue("drone_boom_ag")
        val physAtk = effectiveSkillAtk(ElementType.PHYSICAL)
        // Hold locks across frames. Rebuild one shared candidate list on a lost target;
        // occasionally check for new air targets or alternatives to a shared lock.
        val origin = if (isCoop) -.44f else 0f
        val range = engagementRangeZ("swarm_drone")
        droneRecheckIn -= sdt
        val needsTarget = drones.any { d ->
            val e = d.target
            if (e == null) !d.searched || droneRecheckIn <= 0f
            else e.hp <= 0f || e.burrowed || e.revivingSec > 0f || !isWithinArcRange(e.x, e.z, origin, range)
        }
        var refresh = needsTarget
        if (!needsTarget && droneRecheckIn <= 0f) {
            droneRecheckIn = .5f
            val canSplit = drones.indices.any { i -> (0 until i).any { j -> drones[i].target === drones[j].target } }
            val ground = drones.any { it.target?.aboveGround == false }
            refresh = (canSplit || ground) && enemies.any { e ->
                e.hp > 0f && !e.burrowed && e.revivingSec <= 0f && (canSplit || e.aboveGround) &&
                    isWithinArcRange(e.x, e.z, origin, range) && drones.none { it.target === e }
            }
        }
        if (refresh) {
            droneRecheckIn = .5f
            val first = droneAim.begin("swarm_drone", origin)
            for (i in drones.indices) {
                drones[i].target = if (i == 0 || first == null) first else droneAim.next()
                drones[i].searched = true
            }
        }
        // A skin hit may summon a drone. Process additions starting on the next frame.
        for (index in drones.indices) {
            val d = drones[index]
            castBypass = d.bypassReduction
            d.life -= sdt
            if (d.life <= .00001f) {
                if (!d.isSecondary && !d.hovering && "drone_hover" in takenEntryIds) {
                    d.hovering = true
                    d.life += 4f
                } else {
                    if (!d.isSecondary && "drone_saw" in takenEntryIds) releaseSaws(d, dLv)
                    d.life = 0f
                    continue
                }
            }
            val moveDt = if (d.hovering) 0f else baseDt * (1f + .1f * d.bounces)
            d.angle += moveDt * (if (d.pineapple) 4.2f else 2.8f)
            if (!d.isSecondary) fieldSkins.saw(d, sdt)
            val airTarget = d.target
            if (airTarget != null && airTarget.hp > 0f && !airTarget.burrowed && airTarget.revivingSec <= 0f) {
                if (!d.isSecondary && !d.hovering && "drone_blade" in takenEntryIds) {
                    d.bladeIn -= sdt
                    if (d.bladeIn <= .00001f) {
                        droneBlade(d, airTarget)
                        d.bladeIn += .65f
                    }
                }
                val approach = minOf(1f, moveDt * 3.5f)
                d.x += (airTarget.x + cos(d.angle) * .24f - d.x) * approach
                d.z += (airTarget.z + sin(d.angle) * .24f - d.z) * approach
                if (!d.hovering && (bounceCap > 0f || dLv >= 26) && (abs(d.x) > .88f || d.z < WALL_Z || d.z > SPAWN_Z)) {
                    if (abs(d.x) > .88f) {
                        d.x = sign(d.x) * (1.76f - abs(d.x))
                        d.angle = PI.toFloat() - d.angle
                    }
                    if (d.z < WALL_Z || d.z > SPAWN_Z) {
                        d.z = 2f * d.z.coerceIn(WALL_Z, SPAWN_Z) - d.z
                        d.angle = -d.angle
                    }
                    if (dLv >= 26) d.bounces++
                    d.bounceBonus = minOf(bounceCap, d.bounceBonus + bonuses.droneWallBounceDmgPct)
                }
                d.fireCd -= sdt
                if (d.fireCd <= 0f) {
                    val bonusAir = if (airTarget.isFlying) 1.5f else 1f
                    val flameDrone = "drone_flame" in takenEntryIds
                    val damage = physAtk * (if (d.pineapple) 1f else if (flameDrone) 0.44f else 0.34f) * d.damageMultiplier * bonusAir * (1f + d.bounceBonus)
                    val dealt = applyDamage(airTarget, damage, if (flameDrone) ElementType.FIRE else ElementType.PHYSICAL,
                        "swarm_drone", allowProc = false, gemProcRate = 1f, triggerSkillHit = !d.isSecondary)
                    if (!d.isSecondary && dealt != 0f && dLv >= 6) fieldSkins.slow(airTarget, .80f, .5f)
                    if (dealt != 0f && "drone_stun" in takenEntryIds) applyControl(airTarget, ControlType.STUN, 2f)
                    if (boom > 0f && !d.isSecondary && dealt != 0f && ++d.flight.hits > 20) {
                        d.flight.hits = 0
                        val radius = .36f * SKILL_AREA_SCALE * d.hitScale
                        emitCoalescedBoom(airTarget.x, airTarget.z, radius, 0xFFFFB552, .30f)
                        for (near in enemies) {
                            if (near.hp > 0f && !near.burrowed && hypot(near.x - airTarget.x, near.z - airTarget.z) <= radius + near.hitRadius) {
                                applyDamage(near, bonuses.panelAttack() * boom, ElementType.PHYSICAL,
                                    "swarm_drone", allowProc = false, explosion = true)
                            }
                        }
                    }
                    // Swarm Drone Lv.18: applies +30% Vulnerability for 5s!
                    if (dealt != 0f && dLv >= 18) {
                        airTarget.vulnerableTimer = maxOf(airTarget.vulnerableTimer, negativeDuration(airTarget, 5.0f))
                        airTarget.vulnerablePct = maxOf(airTarget.vulnerablePct, 0.30f)
                    }
                    if (dealt != 0f && flameDrone && !airTarget.spec.immuneFire) {
                        airTarget.burnTimer = maxOf(airTarget.burnTimer, negativeDuration(airTarget, 3f))
                        airTarget.burnDps = maxOf(airTarget.burnDps, effectiveAtk() * 0.32f)
                        emitCoalescedBoom(airTarget.x, airTarget.z, radius = 0.22f, colorHex = 0xFFFF6B35, life = 0.26f, vfxScale = 0.9f)
                    }
                    effects.add(LiveEffect(nextId++, EffectKind.DRONE_STRIKE, d.x, d.z, airTarget.x, airTarget.z, colorHex = if (flameDrone) 0xFFFF6B35 else 0xFF60A5FA, life = 0.16f, maxLife = 0.16f))
                    if (d.pineapple && dealt != 0f) fieldSkins.slow(airTarget, .60f, 1f)
                    d.fireCd = if (d.pineapple) .22f else .34f
                }
            }
        }
        drones.removeAll { it.life <= 0f }
    }

    private fun igniteFromArc(target: LiveEnemy) {
        if (bonuses.pctHpElecBurn <= 0f || target.spec.immuneFire || target.hp <= 0f) return
        if (target.elecBurnTimer <= 0f) target.elecBurnSnapshotHp = target.maxHp
        val duration = negativeDuration(target, 5f)
        target.elecBurnTimer = maxOf(target.elecBurnTimer, duration)
        target.burnTimer = maxOf(target.burnTimer, duration)
    }

    private fun shatterWithArc(target: LiveEnemy, x: Float, z: Float) {
        target.freezeTimer = 0f
        target.deepFreezeTimer = 0f
        emitEntryFragments(bullets, target.id, x, z, "arc", ElementType.ICE, 4, SecondaryDamage.iceShard(effectiveAtk()))
    }

    private fun updateEnergyEntries(dt: Float) {
        if (arcGrids.isNotEmpty()) {
            for (grid in arcGrids) {
                grid.untilTick -= dt
                if (grid.untilTick > .00001f) continue
                grid.untilTick += .5f
                grid.ticks--
                castBypass = grid.bypassReduction
                effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, grid.x, grid.z, radius = grid.radius,
                    colorHex = 0xFF83ACFF, life = .5f, maxLife = .5f))
                for (e in enemies) {
                    if (e.hp <= 0f || e.burrowed || e.revivingSec > 0f ||
                        hypot(e.x - grid.x, e.z - grid.z) > grid.radius + e.hitRadius) continue
                    if (applyDamage(e, grid.damage, ElementType.ELECTRIC, "arc", allowProc = false) != 0f)
                        applyControl(e, ControlType.SLOW, .6f)
                }
            }
            arcGrids.removeAll { it.ticks <= 0 }
        }
        if (beamFlashes.isNotEmpty()) {
            for (flash in beamFlashes) {
                flash.untilShot -= dt
                if (flash.untilShot > .00001f) continue
                flash.untilShot += .2f
                flash.remaining--
                val target = pickTarget(0, flash.range, originX = flash.origin) ?: continue
                castBypass = flash.bypassReduction
                val x = target.x
                val radius = BEAM_WIDTH * .5f
                effects.add(LiveEffect(nextId++, EffectKind.BEAM, flash.origin, WALL_Z, x, flash.range,
                    radius = radius, colorHex = 0xFFFFF4AC, life = .16f, maxLife = .16f))
                for (e in enemies) {
                    if (e.hp > 0f && !e.burrowed && e.revivingSec <= 0f && e.z <= flash.range && abs(e.x - x) < radius)
                        applyDamage(e, flash.damage, ElementType.ENERGY, "antimatter", allowProc = false)
                }
            }
            beamFlashes.removeAll { it.remaining <= 0 }
        }
    }

    private fun exposeLaserTarget(lock: LaserLock) {
        val e = lock.target
        e.vulnerableTimer = maxOf(e.vulnerableTimer, negativeDuration(e, lock.visual.life))
        e.vulnerablePct = maxOf(e.vulnerablePct, .10f)
    }

    private fun linkedArc(lock: LaserLock) {
        val target = lock.target
        val x = target.x
        val z = target.z
        val shatter = target.isFrozenAny && "arc_shatter_ice" in takenEntryIds
        effects.add(LiveEffect(nextId++, EffectKind.LIGHTNING, x, z, radius = .2f,
            colorHex = 0xFFC084FC, life = .22f, maxLife = .22f))
        if (applyDamage(target, lock.arcDamage, ElementType.ELECTRIC, "arc", allowProc = false) == 0f) return
        if (shatter) shatterWithArc(target, x, z)
        applyControl(target, ControlType.PARALYZE,
            1.15f + (coreEntrySkillDurBonus["arc"] ?: 0f) + bonuses.arcExtraParaSec)
    }

    private fun selectLaserTarget(exclude: Int = -1): LiveEnemy? {
        var best: LiveEnemy? = null
        for (other in enemies) {
            if (other.id == exclude || other.hp <= 0f || other.burrowed || other.revivingSec > 0f ||
                other.z > engagementRangeZ("orbital_laser")) continue
            if (best == null || other.maxHp > best.maxHp) best = other
        }
        return best
    }

    // Preserve the original opening hit. Extended exposure contributes its proportional
    // follow-up once, independent of render frequency. The max-HP gem ticks only on frostbite.
    private fun extendLaser(lock: LaserLock) {
        if (!hasSkin("skin_laser_g1")) return
        val star = skinStar("skin_laser_g1")
        val extra = minOf(.5f * star, 3f + 2f * star - lock.earnedSeconds)
        if (extra <= 0f) return
        lock.earnedSeconds += extra
        lock.visual.life += extra
    }

    private fun updateLaserLocks(dt: Float) {
        if (laserLocks.isEmpty()) return
        for (lock in laserLocks) {
            castBypass = lock.bypassReduction
            val beam = lock.visual
            if (beam.life <= 0f) continue
            if (lock.target.hp <= 0f || lock.target.burrowed || lock.target.revivingSec > 0f) {
                val next = selectLaserTarget()
                if (next == null) {
                    if (lock.earnedSeconds <= 0f) beam.life = 0f
                    continue
                }
                lock.target = next
                lock.maxHpAtLock = next.maxHp
                if (lock.weakpoint) exposeLaserTarget(lock)
            }
            val e = lock.target
            beam.x = e.x
            beam.z = e.z
            val seconds = minOf(dt, beam.life)
            if (lock.arcDamage > 0f) {
                lock.arcIn -= seconds
                while (lock.arcIn <= .00001f && e.hp > 0f) {
                    lock.arcIn += .25f
                    linkedArc(lock)
                }
                if (e.hp <= 0f) {
                    extendLaser(lock)
                    continue
                }
            }
            if (lock.bonusPaid < lock.bonusHits) {
                // Spread the exact bonus hit count across one lock. Skin extensions must not replay it.
                lock.bonusAge += seconds
                val due = ((lock.bonusAge + .0001f) * lock.bonusHits / LASER_BASE_SECONDS).toInt().coerceAtMost(lock.bonusHits)
                while (lock.bonusPaid < due && e.hp > 0f) {
                    lock.bonusPaid++
                    applyDamage(e, lock.damage, ElementType.ENERGY, "orbital_laser", allowProc = false)
                }
                if (e.hp <= 0f) continue
            }
            if (bonuses.pctHpLaser > 0f && e.frostbiteStacks > 0 &&
                (!e.spec.absoluteImmuneAllElem || e.brokenTimer > 0f)) {
                val perSecond = calcL2ElementPercentDamage(lock.maxHpAtLock, bonuses.pctHpLaser, bonuses.panelAttack())
                val loss = e.reduceMaxHp(perSecond.toDouble() * seconds, subtractHp = true)
                if (loss > 0.0) {
                    e.lastHitSkill = "orbital_laser"
                    recordDamage("orbital_laser", loss.toDouble())
                    showPercentDamage(e, loss.toDouble())
                }
            }
            if (lock.earnedSeconds > 0f || hasSkin("skin_laser_g1")) {
                lock.repeatIn -= seconds
                if (lock.repeatIn <= .00001f && beam.life > dt + .00001f && e.hp > 0f) {
                    lock.repeatIn += LASER_BASE_SECONDS
                    applyDamage(e, lock.damage * minOf(1f, (beam.life - dt) / LASER_BASE_SECONDS),
                        ElementType.ENERGY, "orbital_laser", allowProc = false)
                }
                if (e.hp <= 0f && e.lastHitSkill == "orbital_laser") extendLaser(lock)
            } else if (beam.life <= dt + .00001f && beam.maxLife > LASER_BASE_SECONDS) {
                val extra = (beam.maxLife - LASER_BASE_SECONDS) / LASER_BASE_SECONDS
                applyDamage(e, lock.damage * extra, ElementType.ENERGY, "orbital_laser", allowProc = false)
            }
        }
        laserLocks.removeAll { it.visual.life <= dt + .00001f }
    }

    private fun updateOrbFields(dt: Float) {
        if (orbFields.isEmpty()) return
        val radius = .34f * SKILL_AREA_SCALE
        for (field in orbFields) {
            castBypass = field.bypassReduction
            field.elapsed += minOf(dt, field.life)
            field.life -= dt
            if (field.elapsed < .25f && field.life > 0f) continue
            val damage = field.damagePerSecond * field.elapsed
            field.elapsed = 0f
            effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, field.x, field.z, radius = radius,
                colorHex = 0xFFC084FC, life = .28f, maxLife = .28f))
            for (e in enemies) {
                if (e.hp <= 0f || e.burrowed || hypot(e.x - field.x, e.z - field.z) > radius) continue
                applyDamage(e, damage, ElementType.ELECTRIC, "quantum_orb", allowProc = false)
                e.killedByOrbField = e.hp <= 0f
            }
        }
        orbFields.removeAll { it.life <= 0f }
    }

    private fun spawnPlainOrb(from: LiveEnemy, count: Int, fromArc: Boolean = false) {
        orbs.emitCast(LiveOrb(nextId++, from.x, from.z, from.id, jumpsLeft = count,
            damage = effectiveSkillAtk(ElementType.ELECTRIC) * .62f, life = 3.2f / SKILL_PROJECTILE_SPEED_SCALE,
            isSecondary = true, fromArc = fromArc))
    }

    private fun damageAlongOrbPath(o: LiveOrb, dx: Float, dz: Float, damage: Float) {
        val span = dx * dx + dz * dz
        if (span <= .000001f) return
        for (e in enemies) {
            if (e.id == o.targetId || e.id == o.lastTargetId || e.burrowed || e.hp <= 0f) continue
            val px = e.x - o.x
            val pz = e.z - o.z
            val t = ((px * dx + pz * dz) / span).coerceIn(0f, 1f)
            if (hypot(px - dx * t, pz - dz * t) > e.hitRadius) continue
            val seen = o.pathHits ?: mutableSetOf<Int>().also { o.pathHits = it }
            if (seen.add(e.id)) {
                applyDamage(e, damage, ElementType.ELECTRIC, "quantum_orb", allowProc = false, isProjectile = true,
                    fromFront = dz > abs(dx))
            }
        }
    }

    private fun orbParalyze(e: LiveEnemy, duration: Float) {
        if (applyControl(e, ControlType.PARALYZE, duration) && "orb_spark" in takenEntryIds) {
            // A separate paralysis from a different source must not extend the conduction window.
            e.orbConductsUntil = maxOf(e.orbConductsUntil, elapsedSec + negativeDuration(e, duration))
        }
    }

    private fun orbExplosion(x: Float, z: Float, base: Float) {
        val radius = .36f * SKILL_AREA_SCALE * (coreEntrySkillRadiusMul["quantum_orb"] ?: 1f) *
            (1f + (bonuses.perSkillGemRadiusBonus["quantum_orb"] ?: 0f))
        val charged = "orb_boom_para" in takenEntryIds
        val damage = SecondaryDamage.blast(base) * if (charged) 1.4f else 1f
        emitCoalescedBoom(x, z, radius, 0xFFB58CFF, .32f)
        for (near in enemies) {
            if (near.hp <= 0f || near.burrowed || near.revivingSec > 0f ||
                hypot(near.x - x, near.z - z) > radius + near.hitRadius) continue
            val hit = applyDamage(near, damage, ElementType.ELECTRIC, "quantum_orb", allowProc = false, explosion = true)
            if (hit != 0f && charged) orbParalyze(near, 1f)
        }
    }

    private fun conductOrbSpark(source: LiveEnemy) {
        // 400 game range = 1.25 tabletop units. Pick exactly one neighbour within 500.
        val radius = 1.25f * 500f / 400f
        fun eligible(e: LiveEnemy): Boolean {
            if (e === source || e.hp <= 0f || e.burrowed || e.revivingSec > 0f) return false
            val dx = e.x - source.x
            val dz = e.z - source.z
            return dx * dx + dz * dz <= radius * radius
        }
        if (enemies.size < 2) return
        // Dense waves usually succeed immediately. A reservoir fallback remains uniform in sparse waves.
        var chosen: LiveEnemy? = null
        for (i in 0 until 4) {
            val e = enemies[rng.nextInt(enemies.size)]
            if (eligible(e)) { chosen = e; break }
        }
        if (chosen == null) {
            var count = 0
            for (e in enemies) if (eligible(e) && rng.nextInt(++count) == 0) chosen = e
        }
        val recipient = chosen ?: return
        resolvingOrbSpark = true
        try {
            if (effects.size < MAX_PENDING_VFX)
                effects.add(LiveEffect(nextId++, EffectKind.BEAM, source.x, source.z, recipient.x, recipient.z,
                    radius = .032f, colorHex = 0xFFBC9FFF, life = .13f, maxLife = .13f))
            applyDamage(recipient, effectiveSkillAtk(ElementType.ELECTRIC) * .3f, ElementType.ELECTRIC,
                "quantum_orb", allowProc = false)
        } finally {
            resolvingOrbSpark = false
        }
    }

    private fun updateOrbs(sdt: Float) {
        if (orbs.isEmpty()) return
        val oLv = skillLevels["quantum_orb"] ?: 0
        val speed = 2.1f * SKILL_PROJECTILE_SPEED_SCALE * (1f + bonuses.skillSpeedBonus.coerceIn(0f, .8f))
        val splitChance = bonuses.gemValue("orb_split_h") + bonuses.gemValue("orb_split_p") + bonuses.gemValue("orb_split_b")
        val pathDamage = bonuses.gemValue("orb_path_dmg_ag") * effectiveSkillAtk(ElementType.ELECTRIC)
        // Iterate the original count. Split children begin next frame and cannot split again.
        for (i in 0 until orbs.size) {
            val o = orbs[i]
            castBypass = o.bypassReduction
            o.life -= sdt
            val target = enemies.firstOrNull { it.id == o.targetId && it.hp > 0f && !it.burrowed }
                ?: pickTarget(0, engagementRangeZ("quantum_orb"))
            if (target == null) { o.life = 0f; continue }
            o.targetId = target.id
            val dx = target.x - o.x
            val dz = target.z - o.z
            val d = hypot(dx, dz)
            if (d < .14f) {
                val impactX = target.x
                val impactZ = target.z
                val bounceMul = if (!o.isSecondary && oLv >= 31) 1f + o.jumpsDone * .20f else 1f
                val hit = applyDamage(target, o.damage * bounceMul, ElementType.ELECTRIC, "quantum_orb",
                    allowProc = false, isProjectile = true, gemProcRate = 1f, triggerSkillHit = !o.isSecondary,
                    fromFront = dz > abs(dx))
                if (hit != 0f) {
                    if (!o.isSecondary) skinGroupA.orbChain(target, o.jumpsLeft)
                    if (bonuses.pctHpOrb > 0f && !o.isSecondary) {
                        val orbPct = calcL2ElementPercentDamage(target.maxHp, bonuses.pctHpOrb / 5f, bonuses.panelAttack())
                        applyDirectPercentDamage(target, orbPct, ElementType.ELECTRIC, "quantum_orb")
                    }
                    target.shockTimer = maxOf(target.shockTimer, negativeDuration(target, 1.8f))
                    if (o.fromArc) igniteFromArc(target)
                    if (!o.isSecondary && splitChance > 0f && rng.nextFloat() < splitChance) spawnPlainOrb(target, 5)
                    if (o.isSecondary && !o.entrySplit) {
                        applyControl(target, ControlType.PARALYZE, .55f)
                    } else {
                        orbParalyze(target, .55f + if ("orb_para" in takenEntryIds) 1f else 0f)
                        if ("orb_boom" in takenEntryIds) orbExplosion(impactX, impactZ, o.damage * bounceMul)
                        // Separate roll from gem splits. The child gets the remaining jump budget and
                        // never recursively generates more orbs or earns another primary hit credit.
                        if (!o.isSecondary && "orb_perpetual" in takenEntryIds && rng.nextFloat() < .5f) {
                            orbs.emitCast(LiveOrb(nextId++, impactX, impactZ, target.id, maxOf(1, o.jumpsLeft - 1),
                                o.damage, 3.2f / SKILL_PROJECTILE_SPEED_SCALE, isSecondary = true).also { it.entrySplit = true })
                        }
                    }
                    emitVfx(VfxEvent(VfxKind.LIGHTNING, target.x, target.z, colorHex = 0xFFC084FC, scale = .7f))
                }
                o.jumpsDone++
                o.jumpsLeft--
                if (o.jumpsLeft <= 0) {
                    o.life = 0f
                } else {
                    var bestDistance = Float.MAX_VALUE
                    var next: LiveEnemy? = null
                    for (e in enemies) {
                        if (e.id == target.id || e.hp <= 0f || e.burrowed) continue
                        val distance = hypot(e.x - o.x, e.z - o.z)
                        if (distance < bestDistance) {
                            bestDistance = distance
                            next = e
                        }
                    }
                    if (next != null) {
                        effects.add(LiveEffect(nextId++, EffectKind.BEAM, target.x, target.z, next.x, next.z, radius = .06f, colorHex = 0xFFC084FC, life = .22f, maxLife = .22f))
                        o.targetId = next.id
                        o.lastTargetId = target.id
                        o.pathHits?.clear()
                        // Keep the remaining bounce budget reachable when several jump gems stack.
                        o.life = maxOf(o.life, bestDistance / speed + .15f)
                    } else o.life = 0f
                }
            } else {
                val move = minOf(1f, speed * sdt / d)
                if (!o.isSecondary && pathDamage > 0f) damageAlongOrbPath(o, dx * move, dz * move, pathDamage)
                o.x += dx * move
                o.z += dz * move
            }
        }
        orbs.removeAll { it.life <= 0f }
    }

    // Keep frame-start positions: updating an earlier banner must not move its aura mid-step.
    private var bannerCoords = FloatArray(2 * MAX_ACTIVE_COOP)
    private val spawnedChildren = ArrayDeque<Reinforcement>()
    private val tactics = EnemyTactics(this)
    internal fun queueReinforcement(child: Reinforcement, required: Boolean = false) {
        if (required || enemies.size + spawnedChildren.size < activeLimit) spawnedChildren.addLast(child)
    }
    internal fun signal(e: LiveEnemy, kind: EffectKind, color: Long, radius: Float, duration: Float,
                        x: Float = e.x, z: Float = e.z, endX: Float = x, endZ: Float = z) {
        val warning = e.isBoss || e.isElite || kind == EffectKind.PING || kind == EffectKind.MISSILE_ARC
        if (effects.size >= MAX_PENDING_VFX) {
            // A burst of deaths must not suppress an enemy telegraph. Reuse a decorative slot.
            if (!warning) return
            for (i in 0 until MAX_PENDING_VFX) {
                val old = effects[i]
                if (old.warning || old.kind != EffectKind.BOOM) continue
                effects[i] = LiveEffect(old.id, kind, x, z, endX, endZ, radius, color, duration, duration, warning = true)
                break
            }
            return
        }
        effects.add(LiveEffect(nextId++, kind, x, z, endX, endZ, radius, color, duration, duration, warning = warning))
    }

    internal fun lightOil(e: LiveEnemy, radius: Float) {
        if (pools.size < 24) {
            pools.emitCast(LivePool(nextId++, e.x, e.z, radius, PoolKind.FIRE, 2.5f, 2.5f, effectiveAtk() * .45f))
        }
    }

    internal fun enemyAttackDamage(e: LiveEnemy, ranged: Boolean): Float {
        val scale = if (campaignHp.fixed && e.spec.tier == EnemyTier.NORMAL)
            CampaignHp.minionAttackScale(e.sourceWave) else 1f
        return computeEnemyAttackDamage(e.spec.tier, e.spec.id, ranged, stage.id) * breachPressure * scale
    }

    internal fun specialImpact(e: LiveEnemy, multiplier: Float) {
        val damage = enemyAttackDamage(e, ranged = true) * multiplier
        if (isCoop && e.x > 0f) {
            allyHp = maxOf(180f, allyHp - reducedWallDamage(damage))
        } else resolveWallHit(e, damage, WallHitFlags(isRanged = true, isMelee = false))
    }

    private fun insideBannerAura(e: LiveEnemy, end: Int): Boolean {
        var i = 0
        while (i < end) {
            val dz = e.z - bannerCoords[i + 1]
            if (abs(dz) < 0.45f) {
                val dx = e.x - bannerCoords[i]
                if (abs(dx) < 0.45f && hypot(dx, dz) < 0.45f) return true
            }
            i += 2
        }
        return false
    }

    // Reuse the existing scan so mass kills only visit bosses that can lose armor.
    private val armoredBosses = ArrayList<LiveEnemy>(2)

    private fun updateEnemies(sdt: Float) {
        var end = 0
        armoredBosses.clear()
        for (unit in enemies) {
            if (unit.isBoss && unit.strippableDrStacks > 0) armoredBosses.add(unit)
            unit.healedByMedic = false
            val wounded = minOf(sdt, unit.grievousTimer)
            val blocked = minOf(unit.sandSec, sdt)
            unit.blockedHealingSeconds = blocked
            unit.healingSeconds = if (unit.revivingSec > 0f) 0f else sdt - blocked - .5f * maxOf(0f, wounded - blocked)
            unit.sandSec -= blocked
            if (unit.netSec > 0f) unit.netSec = maxOf(0f, unit.netSec - sdt)
            if (wounded > 0f) unit.grievousTimer = (unit.grievousTimer - sdt).takeIf { it > .0001f } ?: 0f
            if (unit.statusFlashCooldown > 0f) unit.statusFlashCooldown = maxOf(0f, unit.statusFlashCooldown - sdt)
            if (unit.spec.id != "vd_banner" || unit.hp <= 0f) continue
            if (end == bannerCoords.size) bannerCoords = bannerCoords.copyOf(end * 2)
            bannerCoords[end++] = unit.x
            bannerCoords[end++] = unit.z
        }

        val iter = enemies.iterator()
        while (iter.hasNext()) {
            val e = iter.next()
            e.spawnAge += sdt
            if (tactics.expired(e, sdt)) {
                iter.remove()
                continue
            }
            if (e.hitFlash > 0f) e.hitFlash = maxOf(0f, e.hitFlash - sdt)
            if (e.attackAnim > 0f) e.attackAnim = maxOf(0f, e.attackAnim - sdt * 2.8f)
            if (e.knockbackAnim > 0f) e.knockbackAnim = maxOf(0f, e.knockbackAnim - sdt * 4.5f)
            if (e.shockTimer > 0f) e.shockTimer -= sdt
            if (e.bladeWoundStacks > 0) {
                e.bladeWoundTimer = maxOf(0f, e.bladeWoundTimer - sdt)
                if (e.bladeWoundTimer <= 0f || e.grievousTimer <= 0f) e.bladeWoundStacks = 0
            }
            if (e.coralAftershock > 0f) e.coralAftershock = maxOf(0f, e.coralAftershock - sdt)
            if (e.vulnerableTimer > 0f) {
                e.vulnerableTimer = maxOf(0f, e.vulnerableTimer - sdt)
                if (e.vulnerableTimer <= 0f) e.vulnerablePct = 0f
            }
            if (e.brokenTimer > 0f) e.brokenTimer = maxOf(0f, e.brokenTimer - sdt)
            tickNegativeDamage(e, sdt)
            checkFrostContact(e) // new layers start their one-second clocks after this step
            if (e.instakillIcd > 0f) e.instakillIcd = maxOf(0f, e.instakillIcd - sdt)
            if (e.teleportIcd > 0f) e.teleportIcd = maxOf(0f, e.teleportIcd - sdt)
            if (StageMutator.RAPID_REGEN in stage.mutators && e.hp > 0f && e.preciseHp < e.preciseMaxHp) {
                // Raid-scale HP rises much faster than panel ATK and its percent-hit ceilings.
                // Cap the regen rate first, then integrate wounded time exactly once.
                val rate = minOf(e.maxHp * .005f, REGEN_PER_SECOND_CAP)
                e.healHp(rate * e.healingSeconds)
            }
            // REGEN_SHIELD mutator: regenerates 6% energy shield every 12s (suppressed while Shocked or Grievous!)
            if (StageMutator.REGEN_SHIELD in stage.mutators && e.hp > 0f && e.maxShield > 0f && e.revivingSec <= 0f) {
                e.shieldRegenTimer -= sdt
                if (e.shieldRegenTimer <= 0f) {
                    e.shieldRegenTimer = 12.0f
                    if (e.shockTimer <= 0f && e.grievousTimer <= 0f) {
                        val gain = if (stage.id >= 146) minOf(e.maxShield * .06f, LATE_SHIELD_PULSE_CAP)
                            else e.maxShield * .06f
                        e.restoreShield(gain)
                    }
                }
            }
            if (e.spec.healPerSecRatio > 0f && e.hp > 0f) {
                // Non-stacking medic aura (max 1 medic tick per ally per frame, NEVER self-healing into an immortal medic ball!)
                enemies.forEach { ally ->
                    if (ally.id != e.id && ally.hp > 0f && ally.preciseHp < ally.preciseMaxHp &&
                        !ally.healedByMedic && !(ally.spec.codexId == "B05" && ally.phaseArmor > 0f) &&
                        abs(ally.z - e.z) < 0.45f && abs(ally.x - e.x) < 0.45f &&
                        hypot(ally.x - e.x, ally.z - e.z) < 0.45f
                    ) {
                        ally.healedByMedic = true
                        val capRatio = minOf(e.spec.healPerSecRatio, 0.008f)
                        ally.healHp(ally.maxHp * capRatio * ally.healingSeconds)
                    }
                }
            }

            if (e.hp <= 0f) {
                if (tactics.leaveWreck(e)) {
                    e.killedByOrbField = false
                    e.killedByThermoSpark = false
                    continue
                }
                if (e.isBoss) bossProbe?.death(e, elapsedSec)
                if (e.coralStacks > 0) coral?.let { marks ->
                    marks.transfer(e)
                    if (marks.pending) {
                        val sid = "star_barrage"
                        val scale = bonuses.activeSkillScale(sid, skillLevels[sid] ?: 1, skillRunTier[sid] ?: 1,
                            coreEntrySkillDmgMul[sid] ?: 1f)
                        marks.resolve(effectiveSkillAtk(ElementType.PHYSICAL) * scale)
                    }
                }
                tactics.onDeath(e)
                if (e.rewardEligible) kills++
                // A dying medic's own debuffs do not reduce the recipients' recovery.
                if (e.spec.deathHealRatio > 0f) {
                    enemies.forEach { ally ->
                        if (ally.id != e.id && ally.hp > 0f && hypot(ally.x - e.x, ally.z - e.z) < 0.55f) {
                            ally.healHp(ally.maxHp * e.spec.deathHealRatio * ally.healingMultiplier())
                        }
                    }
                }
                // Authentic gem kill hooks: killHealWallFlat (裤子/护臂), eliteBossKillHealPct (头盔), arcKillAllCdReduce (头盔), drone kill CD!
                if (bonuses.killHealWallFlat > 0f && hp > 0f) {
                    hp = minOf(maxHp, hp + bonuses.killHealWallFlat)
                }
                if ((e.isElite || e.isBoss) && bonuses.eliteBossKillHealPct > 0f && hp > 0f) {
                    hp = minOf(maxHp, hp + maxHp * bonuses.eliteBossKillHealPct)
                }
                if (e.lastHitSkill == "arc" && bonuses.arcKillAllCdReduce > 0f) {
                    val cdFactor = (1f - bonuses.arcKillAllCdReduce).coerceIn(0.65f, 1f)
                    classicWalls.refund(cdFactor)
                    advancedWalls.refund(cdFactor)
                    prismWalls.refund(cdFactor)
                    activeSkills.forEach { sk ->
                        val remaining = cooldowns[sk] ?: 0f
                        if (remaining > 0f) cooldowns[sk] = remaining * cdFactor
                    }
                }
                if (e.lastHitSkill == "singularity" && e.windSource >= 0) fieldSkins.windKill(e)
                if (e.lastHitSkill == "swarm_drone" && bonuses.killCdReduce > 0f) {
                    val remaining = cooldowns["swarm_drone"] ?: 0f
                    if (remaining > 0f) cooldowns["swarm_drone"] = (remaining - bonuses.killCdReduce).coerceAtLeast(0f)
                }
                if (e.lastHitSkill == "crawler" && bonuses.gemValue("crawler_kill_cd_h") > crawlerKillReduction) {
                    // Keep the same fraction of the current cooldown when a kill adds a stack.
                    val oldCd = skillCooldown("crawler")
                    crawlerKillReduction = minOf(bonuses.gemValue("crawler_kill_cd_h"),
                        crawlerKillReduction + bonuses.gemSecondary("crawler_kill_cd_h"))
                    val remaining = cooldowns["crawler"] ?: 0f
                    if (remaining > 0f) cooldowns["crawler"] = remaining * skillCooldown("crawler") / oldCd
                }
                val baseXp = when (e.spec.tier) {
                    EnemyTier.BOSS -> if (mainRoute && stage.id == 88) 60f else 120f
                    EnemyTier.ELITE -> 60f
                    EnemyTier.NORMAL -> MINION_XP
                }
                if (e.rewardEligible) xp += baseXp * (1f + bonuses.xpBonus)
                if (e.rewardEligible && mechEnabled) {
                    mechCharge = minOf(100f, mechCharge + if (e.isBoss) 38f else if (e.isElite) 14f else 4.2f)
                }
                val fxCol = factionColorHex(e.spec.faction)
                val deathScale = if (e.isBoss) 2.8f else if (e.isElite) 1.65f else 1.0f
                effects.add(LiveEffect(nextId++, EffectKind.BOOM, e.x, e.z, radius = if (e.isBoss) 0.52f else if (e.isElite) 0.28f else 0.15f, colorHex = fxCol, life = 0.42f, maxLife = 0.42f))
                emitVfx(VfxEvent(VfxKind.DEATH, e.x, e.z, y = if (e.isFlying) 0.18f else 0.05f, colorHex = fxCol, scale = deathScale))
                if (e.isBoss) tableShake = 1.0f else if (e.isElite) tableShake = maxOf(tableShake, 0.45f)
                // Rule 10 Strippable Final DR: killing minions strips 1 DR stack (-20%) off any living Boss!
                if (!e.isBoss) {
                    for (i in armoredBosses.indices) {
                        val boss = armoredBosses[i]
                        if (boss.strippableDrStacks > 0) boss.strippableDrStacks--
                    }
                }
                // Trigger only on actual death, irrespective of which skill dealt the finishing blow.
                if (e.thermoIgnition > 0f && "thermo_death_boom" in takenEntryIds)
                    deathBlast(e, "thermo", SecondaryDamage.deathBlast(bonuses.panelAttack()), .38f * SKILL_AREA_SCALE)
                if ((e.burnTimer > 0f || e.permanentBurn) && "napalm_death_boom" in takenEntryIds) {
                    val flame = SecondaryDamage.deathBlast(bonuses.panelAttack())
                    deathBlast(e, "napalm", flame, .32f * SKILL_AREA_SCALE)
                    emitEntryFragments(bullets, e.id, e.x, e.z, "napalm", ElementType.FIRE, 4, SecondaryDamage.spark(napalmBase()))
                }
                // Authentic Pants/Helmet gem kill procs: thermo_spark_p (熔爆火花) & orb_kill_field_h (弹球电域)
                if (e.lastHitSkill == "thermo" && !e.killedByThermoSpark && bonuses.thermoKillSparkChance > 0f && rng.nextFloat() < bonuses.thermoKillSparkChance) {
                    val sr = 0.36f * SKILL_AREA_SCALE
                    // Rebounds and skin projectiles can have a different body value. Non-projectile
                    // kills without a thermal ignition use the currently equipped round instead.
                    val body = e.thermoBodyDamage.takeIf { it > 0f && e.thermoIgnition > 0f }
                        ?: (effectiveSkillAtk(ElementType.FIRE) * thermoBodyScale("thermo_super" in takenEntryIds) *
                            bonuses.activeSkillScale("thermo", skillLevels["thermo"] ?: 1,
                                skillRunTier["thermo"] ?: 1, coreEntrySkillDmgMul["thermo"] ?: 1f))
                    val spark = SecondaryDamage.spark(body)
                    effects.add(LiveEffect(nextId++, EffectKind.BOOM, e.x, e.z, radius = sr, colorHex = 0xFFFF9F1C, life = 0.32f, maxLife = 0.32f))
                    for (nb in enemies) {
                        if (nb === e || nb.hp <= 0f || nb.burrowed || nb.revivingSec > 0f ||
                            hypot(nb.x - e.x, nb.z - e.z) > sr + nb.hitRadius) continue
                        applyDamage(nb, spark, ElementType.FIRE, "thermo", allowProc = false, explosion = false)
                        if (nb.hp <= 0f) nb.killedByThermoSpark = true
                    }
                }
                if (e.lastHitSkill == "quantum_orb" && bonuses.orbKillFieldSec > 0f && !e.killedByOrbField) {
                    orbFields.emitCast(OrbField(e.x, e.z, bonuses.orbKillFieldSec, effectiveAtk() * .38f))
                }
                // Napalm Lv.18: burning monster death spawns an extra mini fire pool!
                if (e.burnTimer > 0f && (skillLevels["napalm"] ?: 0) >= 18 && pools.size < 24) {
                    pools.emitCast(LivePool(nextId++, e.x, e.z, radius = 0.24f * SKILL_AREA_SCALE, kind = PoolKind.FIRE, life = 3.2f, maxLife = 3.2f, dps = effectiveAtk() * 0.55f, hitsFlying = false))
                }
                // Split on death (STRICTLY suppressed by Antimatter Lv.6 noSplit)!
                val child = e.spec.splitChildId
                if (!e.auxiliary && !e.noSplit && child != null && e.spec.splitCount > 0) {
                    repeat(e.spec.splitCount) {
                        queueReinforcement(Reinforcement(child, e.x + (rng.nextFloat() - .5f) * .28f,
                            e.z + (rng.nextFloat() - .5f) * .18f, fromCrystal = e.spec.codexId == "N36",
                            sourceWave = e.sourceWave), required = true)
                    }
                }
                // Drop physical 3D golden supply pod right onto the MR tabletop on Elite (1-3x roulette!) / Boss (3-5x super roulette!) kill!
                if (e.rewardEligible && (e.isBoss || e.isElite) && overlay == BattleOverlay.NONE && activeSupplyPod == null) {
                    val podX = e.x.coerceIn(-0.68f, 0.68f)
                    val podZ = e.z.coerceIn(0.42f, 2.25f)
                    val roll = rng.nextFloat()
                    val count = if (e.isBoss) {
                        if (roll < 0.35f) 5 else 3 // Boss 3-spin or 5-spin Super Roulette Jackpot!
                    } else {
                        when {
                            roll < 0.18f -> 3
                            roll < 0.48f -> 2
                            else -> 1
                        }
                    }
                    val label = when {
                        e.isBoss && count >= 5 -> "♛ 首领五连超级轮盘"
                        e.isBoss -> "♛ 首领三连空投舱"
                        count >= 3 -> "★ 精英三连轮盘暴击"
                        count == 2 -> "★ 精英双连强化舱"
                        else -> "精英强化空投舱"
                    }
                    activeSupplyPod = LiveSupplyPod(nextId++, podX, podZ, rewardCount = count, sourceLabel = label)
                    effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, podX, podZ, radius = 0.48f, colorHex = 0xFFFACC15, life = 0.55f, maxLife = 0.55f))
                    onFeedbackEvent?.invoke("★ $label 已坠落沙盘！点击开启 ${count} 连抽")
                }
                iter.remove()
                continue
            }

            // Unburrow at mid-near lane (z <= 1.38f) giving players a fair tactical window to intercept burrowers on Stage 2+
            if (e.burrowed && e.spec.codexId != "N24" && e.spec.codexId != "E19" && e.z <= 1.38f) {
                e.burrowed = false
                e.y = 0f
                e.spawnAge = 0f
                emitVfx(VfxEvent(VfxKind.BURROW_EMERGE, e.x, e.z, colorHex = 0xFFD97706, scale = 1.2f))
            }

            // Enrage clears ordinary control. Deep controls and damaging statuses keep their clocks.
            if (e.isBoss && !e.enraged) {
                val shouldEnrage = if (modeConfig.mode == SortieMode.ENDLESS) {
                    e.spawnAge >= 300f
                } else {
                    elapsedSec >= BOSS_ENRAGE_TIME_SEC
                }
                e.enrageTimer = if (modeConfig.mode == SortieMode.ENDLESS) {
                    maxOf(0f, 300f - e.spawnAge)
                } else {
                    maxOf(0f, BOSS_ENRAGE_TIME_SEC - elapsedSec)
                }
                if (shouldEnrage) {
                    e.enraged = true
                    e.enrageTimer = 0f
                    e.freezeTimer = 0f
                    e.paralyzeTimer = 0f
                    e.stunTimer = 0f
                    e.slowTimer = 0f
                    effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, e.x, e.z, radius = 0.88f, colorHex = 0xFFFF2E4D, life = 0.70f, maxLife = 0.70f))
                    emitVfx(VfxEvent(VfxKind.BOSS_WARN, e.x, e.z, colorHex = 0xFFFF2E4D, scale = 2.0f))
                    tableShake = maxOf(tableShake, 0.80f)
                    onFeedbackEvent?.invoke("🔥 ${formatClock(elapsedSec)} 首领【${e.spec.name}】已狂暴，免疫普通控制，仍可深冻或恐惧！")
                }
            }

            // Deep controls stop blinking even after enrage.
            if (e.spec.blinkCooldown > 0f && !e.isHardControlled) {
                e.blinkTimer -= sdt
                if (e.blinkTimer <= 0f) {
                    e.z = maxOf(e.wallStopZ, e.z - 0.32f)
                    e.blinkTimer = e.spec.blinkCooldown
                }
            }

            // Hard control halts movement and attack, including during a shield or enrage for deep controls.
            val hasAura = end > 0 && insideBannerAura(e, end)
            val frenzyMul = if (StageMutator.FRENZY in stage.mutators) 1.18f else 1.0f
            val enrageMul = if (e.enraged) 1.35f else 1.0f
            val shieldBlocksCc = e.shield > 0f && !e.isBoss && !e.isElite && (e.spec.id == "ae_shield" || StageMutator.REGEN_SHIELD in stage.mutators)
            val isDeepFrozen = e.isDeepFrozen
            // Energy shield blocks regular FREEZE (pierced by DeepFreeze!), while Electric PARALYZE / STUN / SLOW remain effective Aegis counters!
            val isFrozen = isDeepFrozen || (!e.isCcImmune && e.freezeTimer > 0f && !shieldBlocksCc)
            val isParalyzed = !e.isCcImmune && e.paralyzeTimer > 0f
            val isStunned = !e.isCcImmune && e.stunTimer > 0f
            val isHardCc = isFrozen || isParalyzed || isStunned || e.fearTimer > 0f ||
                e.absoluteLockSec > 0f || prismWalls.watching(e) || advancedWalls.rooted(e)
            if (e.fearTimer > 0f) e.fearTimer = maxOf(0f, e.fearTimer - sdt)
            if (e.absoluteLockSec > 0f) e.absoluteLockSec = maxOf(0f, e.absoluteLockSec - sdt)
            val isSlowed = !isHardCc && (e.slowTimer > 0f || e.hasNonTrailFrostbite) && canApplyControl(e, ControlType.SLOW)

            if (e.freezeTimer > 0f) e.freezeTimer = maxOf(0f, e.freezeTimer - sdt * freezeDecay)
            if (e.deepFreezeTimer > 0f) e.deepFreezeTimer = maxOf(0f, e.deepFreezeTimer - sdt)
            if (e.paralyzeTimer > 0f) e.paralyzeTimer = maxOf(0f, e.paralyzeTimer - sdt)
            if (e.stunTimer > 0f) e.stunTimer = maxOf(0f, e.stunTimer - sdt)
            val oilSpeed = if (isSlowed && e.oilSlowRemaining > 0f) 1f - oilSlowBonus else 1f
            val beamSlow = isSlowed && e.beamSlowRemaining > 0f
            if (e.beamSlowRemaining > 0f) e.beamSlowRemaining = if (e.slowTimer > 0f) maxOf(0f, e.beamSlowRemaining - sdt) else 0f
            if (e.slowTimer > 0f) e.slowTimer = maxOf(0f, e.slowTimer - sdt)
            if (e.oilSlowRemaining > 0f) e.oilSlowRemaining = if (e.slowTimer > 0f) maxOf(0f, e.oilSlowRemaining - sdt) else 0f

            // Wrecks reassemble on their own four-second timer. Control still stops all actions.
            if ((!isHardCc || e.revivingSec > 0f) && tactics.advance(e, sdt)) continue
            val rushMul = (if (e.dashSec > 0f) 2.60f else 1f) * (if (e.hasteSec > 0f) 1.28f else 1f)
            val final20SpdMul = if (modeConfig.mode == SortieMode.CAMPAIGN && !e.isBoss && !e.isElite) final20NormalSpeedMultiplier(stage.id) else 1.0f
            if (e.dazedUntil > elapsedSec && !isHardCc && canApplyControl(e, ControlType.PULL)) {
                e.x = (e.x + cos(3.5f * elapsedSec + e.id) * sdt * .60f).coerceIn(-.85f, .85f)
            }
            val speedMod = when {
                isHardCc || prismWalls.immobilized(e) -> 0f
                isSlowed -> {
                    val skin = if (e.skinSlowUntil > elapsedSec) e.skinSlow else 0f
                    val tar = if (e.oilSlowRemaining > 0f && "napalm_slow" in takenEntryIds) .50f else 0f
                    val slow = maxOf(skin, tar, if (beamSlow) .80f else 0f)
                    (if (slow > 0f) 1f - slow else if (e.spec.id == "sw_hopper") .72f else .48f) * oilSpeed
                }
                e.frostTrailSlow -> .90f
                else -> 1f
            } * (if (hasAura) 1.22f else 1f) * frenzyMul * enrageMul * final20SpdMul * rushMul

            val stopZ = e.wallStopZ
            val stepZ = BASE_MARCH_SPEED * e.spec.speedFactor * speedMod * advancedWalls.movementScale(e) * sdt
            if (e.z > stopZ) {
                e.z = maxOf(stopZ, e.z - stepZ)
            } else if (!isHardCc && !e.burrowed) {
                // Hard control also prevents ranged attacks.
                val attackRate = when {
                    isSlowed -> 0.55f * oilSpeed
                    e.enraged -> 1.35f
                    else -> 1.0f
                } / advancedWalls.attackIntervalScale(e)
                var executeWallStrike = false
                if (e.windupTimer > 0f) {
                    if (!isHardCc) {
                        e.windupTimer -= sdt * attackRate
                        if (e.windupTimer <= 0f) {
                            e.windupTimer = 0f
                            executeWallStrike = true
                        }
                    }
                } else {
                    e.attackCooldown -= sdt * attackRate
                    if (e.attackCooldown <= 0f) {
                        val windup = tactics.windup(e)
                        if (windup > .05f) {
                            e.windupTimer = windup
                            e.attackAnim = 0.65f
                        } else {
                            executeWallStrike = true
                        }
                    }
                }
                if (executeWallStrike) {
                    val isRangedShot = e.attacksAtRange
                    val impactX = when {
                        e.spec.codexId == "B06" -> e.markX
                        isRangedShot -> e.x * .45f
                        else -> e.x
                    }
                    if (isRangedShot) {
                        val shotCol = if (e.spec.faction == Faction.SILICA) 0xFF7DD3FC else 0xFF60A5FA
                        effects.add(LiveEffect(nextId++, EffectKind.MISSILE_ARC, e.x, e.z, impactX, WALL_CONTACT_Z, radius = if (e.isBoss) 0.16f else 0.10f, colorHex = shotCol, life = 0.34f, maxLife = 0.34f))
                    }
                    val rawDmg = enemyAttackDamage(e, isRangedShot) * e.attackScale
                    if (isCoop && impactX > 0f) {
                        allyHp = maxOf(180f, allyHp - reducedWallDamage(rawDmg))
                        emitVfx(VfxEvent(VfxKind.WALL_HIT, impactX, WALL_CONTACT_Z,
                            colorHex = 0xFFFF745A, scale = if (e.isBoss) 1.8f else 1f))
                    } else {
                        resolveWallHit(
                            attacker = e,
                            incomingDmg = rawDmg,
                            flags = WallHitFlags(
                                isRanged = isRangedShot,
                                isMelee = !isRangedShot,
                                shieldMultiplier = e.spec.wallShieldBreakMul,
                            ),
                        )
                    }
                    if (e.spec.id == "vd_leech") e.healHp(e.maxHp * 0.15f * e.healingMultiplier())
                    if (StageMutator.VAMPIRIC in stage.mutators && e.hp > 0f) {
                        e.healHp(e.maxHp * 0.025f * e.healingMultiplier())
                    }
                    if (e.spec.id == "sw_acid") e.preciseHp = 0.0
                    e.attackAnim = 1f
                    e.attackCooldown = tactics.afterStrike(e)
                }
            }
        }
        while (spawnedChildren.isNotEmpty() && enemies.size < activeLimit) {
            val child = spawnedChildren.removeFirst()
            spawnUnit(child.enemyId, zOverride = child.z, xOverride = child.x, hpShare = child.hpShare,
                rewardEligible = false, child = child,
                sourceWave = if (campaignHp.fixed) child.sourceWave ?: wave else wave)
        }
    }

    /**
     * A siege is an environmental wall hit, not a timeout. Pausing freezes its clock.
     * Issue a single pulse on each whole second, including 30:00. Don't bank pulses
     * between the two bosses or penalize a player who killed the final enemy this frame.
     */
    private fun advanceSiege(dt: Float) {
        val previous = siegeClock
        siegeClock += dt
        if (previous < SIEGE_START_SEC - 90 && siegeClock >= SIEGE_START_SEC - 90) {
            onFeedbackEvent?.invoke("90 秒后开始围攻，每秒冲击防线。护盾、免疫和减伤仍有效。")
        }
        while (siegeClock + .0001 >= nextSiegeAt && hp > 0f) {
            if (nextSiegeAt == SIEGE_START_SEC) {
                onFeedbackEvent?.invoke("围攻开始！每秒承受防线最大生命 1% 的基础伤害。")
            }
            nextSiegeAt += 1f
            if (enemies.any { it.hp > 0f }) {
                resolveWallHit(null, maxHp * SIEGE_DAMAGE_RATIO, WallHitFlags(isMelee = false))
            }
        }
    }

    private fun reducedWallDamage(raw: Float): Float {
        return maxOf(0f, raw * (1f - bonuses.wallDamageReduce.coerceIn(0f, 0.85f)) - bonuses.flatWallDr)
    }

    fun resolveWallHit(
        attacker: LiveEnemy?,
        incomingDmg: Float,
        flags: WallHitFlags = WallHitFlags(),
    ): WallHitOutcome {
        if (incomingDmg <= 0f || hp <= 0f) return WallHitOutcome.NO_HIT
        val oldHp = hp
        val oldShield = shieldHp + guaranteedShieldHp
        val oldBlocks = remainingImmunities
        // Fear stops active attackers, without suppressing a death blast or a falling crate.
        if (attacker != null && (prismWalls.cannotHit(attacker) || advancedWalls.rooted(attacker) ||
                (attacker.fearTimer > 0f && attacker.hp > 0f && attacker.objectRole == ChildRole.MINION)))
            return WallHitOutcome.NO_HIT
        val scaled = if (attacker == null) incomingDmg else incomingDmg * advancedWalls.attackScale(attacker)
        if (attacker != null) {
            classicWalls.contact(attacker, flags.isRanged)
            advancedWalls.contact(attacker, flags.isRanged)
        }
        val outcome = applyWallHit(attacker, scaled, flags)
        if (hp < oldHp && hp > 0f) {
            classicWalls.hpChanged(oldHp, hp)
            advancedWalls.hpChanged(oldHp, hp)
        }

        // Capture losses at impact, before a repair or a second attacker changes the gauges.
        if (elapsedSec - wallImpactStart > 0.3f) {
            wallImpactStart = elapsedSec
            impactHpLoss = 0f
            impactShieldLoss = 0f
            impactBlocks = 0
            impactProtection = ""
        }
        wallImpactTime = elapsedSec
        impactHpLoss += maxOf(0f, oldHp - hp)
        impactShieldLoss += maxOf(0f, oldShield - (shieldHp + guaranteedShieldHp))
        impactBlocks += maxOf(0, oldBlocks - remainingImmunities)
        val color = when (outcome) {
            WallHitOutcome.HP_DAMAGED -> 0xFFFF4D5AL
            WallHitOutcome.ABSORBED_SHIELD -> 0xFF4CC9F0L
            else -> 0xFFFFC65CL
        }
        when (outcome) {
            WallHitOutcome.INVINCIBLE -> impactProtection = "无敌"
            WallHitOutcome.ZERO_PROC -> impactProtection = "免伤"
            WallHitOutcome.REFLECTED -> impactProtection = "反弹"
            WallHitOutcome.MITIGATED -> impactProtection = "减伤抵消"
            WallHitOutcome.LETHAL_SAVED -> impactProtection = "免死"
            else -> Unit
        }
        val x = if (attacker != null && attacker.spec.codexId == "B06" && flags.isRanged)
            attacker.markX else (attacker?.x ?: 0f) * if (flags.isRanged) 0.45f else 1f
        if (outcome == WallHitOutcome.HP_DAMAGED || outcome == WallHitOutcome.LETHAL_SAVED) wallHitX = x
        emitVfx(VfxEvent(VfxKind.WALL_HIT, x, WALL_CONTACT_Z, colorHex = color, scale = if (attacker?.isBoss == true) 1.8f else 1f))
        return outcome
    }

    /**
     * Rule 11 EXACT 7-Step Rampart Hit Resolution Pipeline:
     * 1. Lv.45 Ranged Bullet Reflect (12%) & Lv.90 Defense Teleport (8%, WORKS ON ELITES & BOSSES!)
     * 2. Whole-Wall Invincibility (`wallInvincibleTimer > 0`)
     * 3. Lv.54 Probability Zero-Damage (6%)
     * 4. Immunity Charges (70% non-boots vs 60% boots counter) & Extra Block Stacks + On-Contact Hooks (Lv.36/63/72/81, Thorns, Frost/Magma skin)
     * 5. Apply percentage and flat defense before shields. Fully mitigated hits consume no shield.
     * 6. Dual-Track Shield Consumption: STRICTLY `shieldHp` FIRST, THEN `guaranteedShieldHp` (× `shieldMultiplier`)
     * 7. HP Loss + Threshold / Lethal-Save Hooks (`wall_festival`免死回5%至25% + `wallRepulsor` 60%/30%)
     */
    private fun applyWallHit(
        attacker: LiveEnemy?,
        incomingDmg: Float,
        flags: WallHitFlags,
    ): WallHitOutcome {
        val atkNow = effectiveAtk()
        // Step 1a: Base Defense Lv.45 Bullet Reflect (12% on ranged hits)
        if (bonuses.defenseSkillLevel >= 45 && flags.isRanged && attacker != null && rng.nextFloat() < 0.12f) {
            applyDamage(attacker, atkNow * 1.50f, ElementType.ENERGY, "wall_reflect", allowProc = false)
            effects.add(LiveEffect(nextId++, EffectKind.BEAM, attacker.x * 0.45f, WALL_CONTACT_Z, attacker.x, attacker.z, radius = 0.08f, colorHex = 0xFF38BDF8, life = 0.30f, maxLife = 0.30f))
            onFeedbackEvent?.invoke("🛡 基地防线 Lv.45 子弹反弹触发！")
            return WallHitOutcome.REFLECTED
        }
        // Step 1b: Base Defense Lv.90 Defense Teleport (8% knocks attacker back 300 units — WORKS ON ELITES & BOSSES!)
        if (bonuses.defenseSkillLevel >= 90 && attacker != null && !advancedWalls.rooted(attacker) && rng.nextFloat() < 0.08f) {
            attacker.z = minOf(SPAWN_Z - 0.08f, attacker.z + 1.15f)
            effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, attacker.x, attacker.z, radius = 0.38f, colorHex = 0xFF38BDF8, life = 0.42f, maxLife = 0.42f))
            onFeedbackEvent?.invoke("🌀 基地防线 Lv.90 防线传送触发：已将${attacker.spec.name}传回后方！")
        }

        // On-contact defense hooks (Lv.36 Melee Reflect, Lv.63/81 Meat Grinder + Bleed, Lv.72 Vulnerability, Thorns, Frost/Magma Skin)
        if (attacker != null) {
            if (bonuses.defenseSkillLevel >= 36 && flags.isMelee && rng.nextFloat() < 0.12f) {
                applyDamage(attacker, atkNow * 0.60f, ElementType.PHYSICAL, "wall_counter", allowProc = false)
            }
            if (bonuses.defenseSkillLevel >= 63 && flags.isMelee && meatGrinderCd <= 0f) {
                meatGrinderCd = 40f
                applyDamage(attacker, atkNow * 2.0f, ElementType.PHYSICAL, "wall_grinder", allowProc = false)
                if (bonuses.defenseSkillLevel >= 81) {
                    attacker.bleedTimer = negativeDuration(attacker, 12f)
                    attacker.bleedDps = atkNow * 0.60f
                }
                effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, attacker.x, WALL_CONTACT_Z, radius = 0.42f, colorHex = 0xFFFB7185, life = 0.42f, maxLife = 0.42f))
            }
            if (bonuses.defenseSkillLevel >= 72) {
                attacker.vulnerableTimer = maxOf(attacker.vulnerableTimer, negativeDuration(attacker, 2.0f))
                attacker.vulnerablePct = maxOf(attacker.vulnerablePct, 0.12f)
            }
            if (bonuses.wallThornsLv > 0 || bonuses.hasThorns) {
                val thornsMul = if (bonuses.wallThornsLv > 0) 1.20f + bonuses.wallThornsLv * 0.35f else 1.20f
                applyDamage(attacker, atkNow * thornsMul, ElementType.ELECTRIC, "arc", allowProc = false)
                applyControl(attacker, ControlType.PARALYZE, 0.85f)
                effects.add(LiveEffect(nextId++, EffectKind.LIGHTNING, attacker.x, WALL_CONTACT_Z, radius = 0.16f, colorHex = 0xFFC084FC, life = 0.26f, maxLife = 0.26f))
            }
            val frostStar = bonuses.wallStar("wall_frost")
            if (frostStar > 0) {
                applyControl(attacker, ControlType.FREEZE, if (frostStar >= 3) 2f else 1.4f)
                if (frostStar >= 5) {
                    enemies.forEach { if (it.hp > 0f) applyControl(it, ControlType.SLOW, 2f) }
                    emitCoalescedBoom(0f, WALL_Z, 1.2f, 0xFF7DD3FC, .45f)
                }
            }
            val magmaStar = bonuses.wallStar("wall_magma")
            if (magmaStar > 0) {
                if (!attacker.spec.immuneFire) {
                    val duration = negativeDuration(attacker, 4f)
                    attacker.burnTimer = maxOf(attacker.burnTimer, duration)
                    attacker.burnDps = maxOf(attacker.burnDps, atkNow * 0.45f)
                    if (magmaStar >= 3)
                        attacker.magmaBurnRemaining = maxOf(attacker.magmaBurnRemaining, duration)
                }
                if (magmaStar >= 5) {
                    enemies.forEach { if (it.hp > 0f && it.z - WALL_Z <= 1.2f) tryCombatKnockback(it, .35f) }
                    emitCoalescedBoom(0f, WALL_Z, 1.2f, 0xFFFF6B35, .45f)
                }
            }
        }

        // Step 2: Whole-Wall Invincibility
        if (wallInvincibleTimer > 0f) {
            return WallHitOutcome.INVINCIBLE
        }

        // Step 3: Base Defense Lv.54 Probability Zero-Damage (6%)
        if (bonuses.defenseSkillLevel >= 54 && rng.nextFloat() < 0.06f) {
            return WallHitOutcome.ZERO_PROC
        }

        // Step 4: Immunity Charges (70% non-boots vs 60% boots counter) & Extra Block Stacks
        if (!flags.bypassAllBlock && wallBlockStacks > 0) {
            wallBlockStacks--
            return WallHitOutcome.BLOCKED_IMMUNITY
        }
        if (!flags.bypassAllBlock && !flags.bypassImmunity && (wallBlocks70Left > 0 || wallBlocks60Left > 0)) {
            val counterMul = blockCounterRates[blockCounterRates.size - wallBlocksLeft]
            if (wallBlocks70Left > 0) wallBlocks70Left-- else wallBlocks60Left--
            wallBlocksLeft = wallBlocks70Left + wallBlocks60Left
            if (attacker != null) {
                applyDamage(attacker, atkNow * counterMul, ElementType.ELECTRIC, "wall_counter", allowProc = false)
                applyControl(attacker, ControlType.PARALYZE, 0.75f)
                effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, attacker.x, WALL_CONTACT_Z, radius = 0.34f, colorHex = 0xFF4CC9F0, life = 0.36f, maxLife = 0.36f))
            }
            if (attacker != null) {
                onFeedbackEvent?.invoke("🛡 防线格挡 ${(counterMul * 100).roundToInt()}% 反击！（剩余 $wallBlocksLeft 次免疫）")
            } else onFeedbackEvent?.invoke("防线免疫本次伤害，剩余 $wallBlocksLeft 次")
            return WallHitOutcome.BLOCKED_IMMUNITY
        }

        // Step 5: No minimum damage. Distinguish armor negation from a shield hit.
        val reducedDmg = if (flags.bypassDefense) incomingDmg else reducedWallDamage(incomingDmg)
        if (reducedDmg <= 0f) return WallHitOutcome.MITIGATED

        // Step 6: Dual-Track Shield Consumption — STRICTLY normal shieldHp FIRST, THEN guaranteedShieldHp (× shieldMultiplier)!
        var rem = reducedDmg
        val shMul = flags.shieldMultiplier.coerceAtLeast(0.1f)
        if (shieldHp > 0f && rem > 0f) {
            val takeNormal = minOf(shieldHp, rem * shMul)
            shieldHp -= takeNormal
            val tracked = classicWalls.shieldSpent(takeNormal)
            if (takeNormal > tracked) advancedWalls.shieldLost(takeNormal - tracked)
            rem = maxOf(0f, rem - takeNormal / shMul)
        }
        if (guaranteedShieldHp > 0f && rem > 0f) {
            val takeGuaranteed = minOf(guaranteedShieldHp, rem * shMul)
            guaranteedShieldHp -= takeGuaranteed
            rem = maxOf(0f, rem - takeGuaranteed / shMul)
        }
        if (rem <= 0f) return WallHitOutcome.ABSORBED_SHIELD
        wallHitFlash = 1f
        tableShake = maxOf(tableShake, if (attacker?.isBoss == true) 0.55f else 0.22f)

        // Step 7: HP Loss + Lethal-Save (`wall_festival`) & Low-HP Threshold Hooks (`wallRepulsor` 60%/30%)
        val previousHp = hp
        val festival = bonuses.wallStar("wall_festival")
        val saved = festival > 0 && !wallLethalSaveUsed && hp - rem <= 0f
        if (saved) {
            wallLethalSaveUsed = true
            val healPercent = 5 * festival
            hp = maxOf(1f, maxHp * (healPercent / 100f))
            prismWalls.encore()
            onFeedbackEvent?.invoke("${StarportCatalog.wallSkin("wall_festival").name} · 免死并恢复 $healPercent% 耐久，好戏连台立即开启")
        } else {
            hp = maxOf(0f, hp - rem)
        }
        val ratio = hp / maxHp.coerceAtLeast(1f)
        val lossRatio = (previousHp - hp).coerceAtLeast(0f) / maxHp.coerceAtLeast(1f)
        if (!wallLowHpInvulnUsed && hp > 0f && ratio < 0.25f) {
            val invDur = bonuses.lowWall25InvulnSec
            if (invDur > 0f) {
                wallLowHpInvulnUsed = true
                wallInvincibleTimer = maxOf(wallInvincibleTimer, invDur)
                onFeedbackEvent?.invoke("★ 危急护体触发：${invDur.roundToInt()}s 整墙免疫所有伤害！")
            }
        }
        // Only actual HP loss contributes. One hit can cross several thresholds;
        // leave a fractional remainder for the next hit, even if the wall heals.
        if (hp > 0f && lossRatio > 0f) {
            fun lossTriggers(total: Float, threshold: Float): Int =
                (total / threshold + .00001f).toInt()
            fun dispatchCrawler(x: Float, scale: Float) {
                val speed = .90f * CRAWLER_SPEED_SCALE * (1f + bonuses.skillSpeedBonus.coerceIn(0f, .8f))
                val damage = effectiveSkillAtk(ElementType.PHYSICAL) * scale *
                    (1f + (bonuses.perSkillGemDmgBonus["crawler"] ?: 0f))
                crawlers.emitCast(LiveCrawler(nextId++, x, WALL_Z + .05f, speed, damage, leavesFire = false))
            }
            if (bonuses.defLossCrawlerPct > 0f) {
                wallHpLossAccCrawler += lossRatio
                val waves = lossTriggers(wallHpLossAccCrawler, bonuses.defLossCrawlerPct)
                wallHpLossAccCrawler = (wallHpLossAccCrawler - waves * bonuses.defLossCrawlerPct).coerceAtLeast(0f)
                repeat(waves) { dispatchCrawler((attacker?.x ?: 0f).coerceIn(-.72f, .72f), 1.15f) }
            }
            if (bonuses.defLoss20CrawlerCount > 0) {
                wallHpLossAccCrawler20 += lossRatio
                val waves = lossTriggers(wallHpLossAccCrawler20, .20f)
                wallHpLossAccCrawler20 = (wallHpLossAccCrawler20 - waves * .20f).coerceAtLeast(0f)
                val count = bonuses.defLoss20CrawlerCount.coerceIn(1, 7)
                repeat(waves) {
                    repeat(count) { idx ->
                        dispatchCrawler(-.68f + idx * 1.36f / (count - 1).coerceAtLeast(1), 1.10f)
                    }
                }
            }
            if (bonuses.defLossAirstrikePct > 0f) {
                wallHpLossAccBarrage += lossRatio
                val waves = lossTriggers(wallHpLossAccBarrage, bonuses.defLossAirstrikePct)
                wallHpLossAccBarrage = (wallHpLossAccBarrage - waves * bonuses.defLossAirstrikePct).coerceAtLeast(0f)
                // Use the standard barrage with its full salvo and gems, without consuming its normal cooldown.
                repeat(waves) { triggerActiveSkill("star_barrage", 0f, continuation = it > 0) }
            }
        }
        if (saved) return WallHitOutcome.LETHAL_SAVED
        if (bonuses.wallRepulsorLv > 0 && hp > 0f) {
            val trigger = (!repulsor60Used && ratio <= 0.60f).also { if (it) repulsor60Used = true } ||
                (!repulsor30Used && ratio <= 0.30f).also { if (it) repulsor30Used = true }
            if (trigger) {
                effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, 0f, WALL_Z + 0.12f, radius = 1.15f, colorHex = 0xFF4CC9F0, life = 0.65f, maxLife = 0.65f))
                emitVfx(VfxEvent(VfxKind.ICE_SHATTER, 0f, WALL_Z + 0.22f, colorHex = 0xFF4CC9F0, scale = 2.0f))
                enemies.forEach { near ->
                    if (near.z <= 1.25f) {
                        tryCombatKnockback(near, 0.85f)
                        applyControl(near, ControlType.FREEZE, 2.0f)
                        applyDamage(near, atkNow * (1.2f + bonuses.wallRepulsorLv * 0.25f), ElementType.ICE, "cryo", allowProc = false)
                    }
                }
                onFeedbackEvent?.invoke("🛡 脉冲推斥救场炮触发！全宽击退并冻结贴墙怪潮！")
            }
        }
        return WallHitOutcome.HP_DAMAGED
    }

    /** A distinct HP component must not be multiplied again by crit, hit gems or skill bonuses. */
    internal fun applyNonGemPercent(e: LiveEnemy, amount: Float, element: ElementType, sourceSkill: String): Float {
        if (e.hp <= 0f || e.revivingSec > 0f || e.burrowed || amount <= 0f) return 0f
        if (e.aboveGround && StarportCatalog.skillMap[sourceSkill]?.hitsFlying == false) return 0f
        return applyDirectPercentDamage(e, minOf(amount, bonuses.panelAttack() * NON_GEM_PERCENT_CAP), element, sourceSkill)
    }

    /**
     * Direct L2 %HP damage pipeline (电百/温百/风百/车百/跃迁百/燃百, strictly capped at L2_PERCENT_ATK_CAP_MUL = 150,000× ATK):
     * Applies exact honest %HP damage respecting elemental immunities, strippable Boss DR, & shields
     * WITHOUT erroneously inflating %HP ticks by generic elemental/status/output multipliers!
     */
    private fun applyDirectPercentDamage(
        e: LiveEnemy, amount: Float, element: ElementType, sourceSkill: String, statusPortion: Float = 0f,
        skillBurn: Boolean = false,
    ): Float {
        if (e.hp <= 0f || amount <= 0f) return 0f
        if (element == ElementType.PHYSICAL && e.spec.absoluteImmunePhysical) return 0f
        if (element != ElementType.PHYSICAL && e.spec.absoluteImmuneAllElem && e.brokenTimer <= 0f) return 0f
        var mul = 1f
        if (element == ElementType.FIRE && e.spec.immuneFire) {
            val srcLv = skillLevels[sourceSkill] ?: 0
            if (srcLv >= 31 && (sourceSkill == "thermo" || sourceSkill == "napalm")) mul = 0.45f else return 0f
        }
        if (element == ElementType.FIRE && StageMutator.FLAME_BASTION in stage.mutators) {
            val srcLv = skillLevels[sourceSkill] ?: 0
            mul *= if (srcLv >= 31) 0.82f else 0.60f
        }
        if (e.strippableDrStacks > 0) mul *= (1f - minOf(0.85f, e.strippableDrStacks * 0.20f))
        if (statusPortion > 0f) {
            // A percentage burn cannot use critical damage to exceed its panel-ATK ceiling.
            val critical = if (rollCritical(e)) bonuses.critDmg else 1f
            val gemBurn = sourceSkill != "napalm" && !skillBurn
            val cap = if (gemBurn) L2_PERCENT_ATK_CAP_MUL else NON_GEM_PERCENT_CAP
            val capped = minOf(amount * critical, bonuses.panelAttack() * cap)
            val tick = capped * statusPortion * mul
            if (tick <= 0f) return 0f
            if (e.isBoss && gemBurn) bossProbe?.burn(e, sourceSkill, tick, statusPortion)
            val damage = resolveGemDamage(e, tick, statusPortion, statusTick = true, frostbiteTick = false)
            applyLoss(e, damage, 1f)
            if (damage == tick) showPercentDamage(e, damage.toDouble())
            e.lastHitSkill = sourceSkill
            e.hitFlash = 0.14f
            recordDamage(sourceSkill, damage.toDouble())
            return damage
        }
        val dmg = amount * mul
        if (dmg <= 0f) return 0f
        applyLoss(e, dmg, 1f)
        showPercentDamage(e, dmg.toDouble())
        e.lastHitSkill = sourceSkill
        recordDamage(sourceSkill, dmg.toDouble())
        return dmg
    }

    /**
     * Rule 2, 3, 5, 10 unified damage pipeline (ZERO fixed DEF armor; 5D monster toughness + 5-tier % caps!).
     * Returns applied damage (`negative` encodes critical hit so zero object allocation per hit!).
     */
    fun applyDamage(
        e: LiveEnemy,
        base: Float,
        element: ElementType,
        sourceSkill: String,
        allowProc: Boolean = true,
        isProjectile: Boolean = false,
        absoluteHit: Boolean = false,
        gemProcRate: Float = if (allowProc) 1f else 0f,
        // Multi-hit skills have their own hit effects without rolling generic crit/HP bonuses.
        triggerSkillHit: Boolean = allowProc,
        // Negative damage rolls crit and execution independently. Only frostbite rolls teleport too.
        frostbiteTick: Boolean = false,
        statusTick: Boolean = frostbiteTick,
        fromFront: Boolean = true,
        explosion: Boolean = !statusTick && (sourceSkill == "thermo" || sourceSkill == "star_barrage"),
        neutral: Boolean = false,
        // Only impacts that already show hit numbers supply their visual source.
        impact: LiveBullet? = null,
        includesPercent: Boolean = false,
    ): Float {
        if (e.hp <= 0f || base <= 0f) return 0f
        // Strict Ground vs Non-Ground Skill rule: ground-only skills NEVER damage flying units!
        if (e.aboveGround && StarportCatalog.skillMap[sourceSkill]?.hitsFlying == false) {
            return 0f
        }
        // Rule 10 Dimension 2: Absolute Immunity (STRICTLY NEVER bypassed by Armguard ignoreSoftDr!)
        if (!neutral && element == ElementType.PHYSICAL && e.spec.absoluteImmunePhysical) {
            return 0f
        }
        if (!neutral && element != ElementType.PHYSICAL && e.spec.absoluteImmuneAllElem && e.brokenTimer <= 0f) {
            return 0f
        }
        var fireImmunePierceMul = 1f
        if (!neutral && element == ElementType.FIRE && e.spec.immuneFire) {
            val srcMetaLv = skillLevels[sourceSkill] ?: 0
            if (srcMetaLv >= 31 && (sourceSkill == "thermo" || sourceSkill == "napalm")) {
                fireImmunePierceMul = if (sourceSkill == "thermo") 0.45f else 0.40f
            } else {
                return 0f
            }
        }
        // Rule 10 Dimension 4: Projectile Evasion (e.g. 烈焰掌控者 35%, 棱镜幻影 50%; skipped if absoluteHit)
        if (isProjectile && !absoluteHit && e.spec.evasionChance > 0f &&
            rng.nextFloat() < e.spec.evasionChance - (if (e.evasionDownUntil > elapsedSec) e.evasionDown else 0f)) {
            return 0f
        }
        // FLAME_BASTION mutator: -40% fire damage taken (Lv.31 fire skills pierce half of it!)
        if (!neutral && element == ElementType.FIRE && StageMutator.FLAME_BASTION in stage.mutators) {
            val srcMetaLv = skillLevels[sourceSkill] ?: 0
            fireImmunePierceMul *= if (srcMetaLv >= 31) 0.82f else 0.60f
        }

        var dmg = base * fireImmunePierceMul * tactics.damageMultiplier(e, element, isProjectile && fromFront)
        // Rule 3 Gun Zone A × Zone B already computed inside computeGunShotBaseDamage(); here apply Distance (1.1/1.0/0.9) & FrontShield ONLY!
        if (sourceSkill == "gun" && impact?.gunIceShard != true) {
            dmg *= GUN_BASE_FIREPOWER_MUL * distanceMultiplierFor(e.z)
            if (skinGroupA.markedTarget == e.id && hasSkin("skin_gun_g1")) {
                dmg *= (1f + 0.05f + skinStar("skin_gun_g1") * 0.05f) // 绯红御冠: +10%..+30% final gun dmg!
            }
            if (!neutral && element == ElementType.PHYSICAL && e.spec.frontShieldRatio > 0f) {
                dmg *= (1f - e.spec.frontShieldRatio).coerceAtLeast(0.15f)
            }
        } else if (!neutral) {
            // Non-gun skills apply their matching elemental / physical multiplier!
            dmg *= 1f + bonuses.elementDamageBonus(element)
        }
        // Elemental Trial mode modifier (1.80× matching element / 0.55× off-element!)
        val trialEl = modeConfig.trialElement
        if (!neutral && modeConfig.mode == SortieMode.TRIAL && trialEl != null) {
            dmg *= if (element == trialEl) 1.80f else 0.55f
        }
        // Situational authentic gem multipliers (前5波 / 高血70%+ / 近墙400 / 低墙血 / 爆炸 / 输出 / 浮动 / 新技增伤 / 异常 / 首领!)
        if (bonuses.first5WaveDmgBonus > 0f && wave <= 5) dmg *= (1f + bonuses.first5WaveDmgBonus)
        if (bonuses.fullHpDmgBonus > 0f && e.hp > e.maxHp * 0.70f) dmg *= (1f + bonuses.fullHpDmgBonus)
        if (bonuses.nearWall400DmgBonus > 0f && e.z <= 1.25f) dmg *= (1f + bonuses.nearWall400DmgBonus)
        if (bonuses.lowWallHpDmgBonus > 0f && hp < maxHp * 0.30f) dmg *= (1f + bonuses.lowWallHpDmgBonus)
        if (bonuses.allExplosionDmgBonus > 0f && explosion) {
            dmg *= (1f + bonuses.allExplosionDmgBonus)
        }
        if (bonuses.outputDmgBonus > 0f) dmg *= (1f + bonuses.outputDmgBonus)
        if (bonuses.outputFluctMax > 0f) {
            val minRoll = bonuses.gemSecondary("out_fluct_ag").takeIf { it < 0f } ?: -.20f
            val fluct = minRoll + rng.nextFloat() * (bonuses.outputFluctMax - minRoll)
            dmg *= (1f + fluct).coerceAtLeast(0.50f)
        }
        if (bonuses.perSkillLearnedDmg > 0f && activeSkills.isNotEmpty()) {
            dmg *= (1f + activeSkills.size * bonuses.perSkillLearnedDmg)
        }
        val hasStatus = e.hasNegativeStatus()
        if (hasStatus && sourceSkill == "singularity") dmg *= 1f + bonuses.windStatusDamage
        if (bonuses.statusDmgBonus > 0f && hasStatus) dmg *= (1f + bonuses.statusDmgBonus)
        if (e.isFrozenAny && ((coreEffectStar("core_cryo") >= 5) || (hasSkin("cmd_glacier") && skinStar("cmd_glacier") >= 5))) {
            dmg *= 1.20f
        }
        if (!neutral && element in e.spec.weakElements) dmg *= 1.35f

        // The bracer rolls to bypass ordinary reductions, never absolute immunities or boss stacks.
        val ignore = castBypass ?: rollBypass()
        val softRemain = if (ignore) 0f else 1f
        if (isProjectile && e.spec.softDrProjectile > 0f) dmg *= (1f - e.spec.softDrProjectile * softRemain).coerceAtLeast(0.05f)
        if (!neutral && element != ElementType.PHYSICAL && e.spec.softDrElemental > 0f) dmg *= (1f - e.spec.softDrElemental * softRemain).coerceAtLeast(0.05f)
        if (!neutral && element == ElementType.PHYSICAL && e.spec.immunePhysicalRatio > 0f) dmg *= (1f - e.spec.immunePhysicalRatio * softRemain).coerceAtLeast(0.05f)
        if (!neutral && element == ElementType.ENERGY && e.spec.immuneEnergyRatio > 0f) dmg *= (1f - e.spec.immuneEnergyRatio * softRemain).coerceAtLeast(0.05f)
        if (!neutral && element == ElementType.ICE && e.spec.immuneIceRatio > 0f) dmg *= (1f - e.spec.immuneIceRatio * softRemain).coerceAtLeast(0.05f)

        // Rule 10 Dimension 3: Strippable Final DR (20% per stack, max 85%, stripped by killing minions!)
        if (e.strippableDrStacks > 0) {
            dmg *= (1f - minOf(0.85f, e.strippableDrStacks * 0.20f))
        }
        if (e.isBoss || e.isElite) dmg *= (1f + bonuses.bossDmgBonus)
        if (e.shockTimer > 0f) dmg *= if ((skillLevels["arc"] ?: 0) >= 22) 1.35f else 1.18f
        var vulnerability = if (e.vulnerableTimer > 0f) e.vulnerablePct else 0f
        if (e.coralStacks > 0) vulnerability += e.coralStacks * (coral?.perLayer ?: 0f)
        if (e.coralAftershock > 0f) vulnerability += .30f
        if (vulnerability > 0f) dmg *= 1f + vulnerability
        dmg *= prismWalls.showDamageScale(e)
        if (e.bladeWoundStacks > 0 && e.grievousTimer > 0f) dmg *= 1f + e.bladeWoundStacks * bonuses.bladeGrievousPct
        // Independent Final Damage multiplier
        val finalBonus = bonuses.finalDmgBonus + (bonuses.prismaticFinalDamageBySkill[sourceSkill] ?: 0f)
        if (finalBonus > 0f) dmg *= 1f + finalBonus

        if (sustainedFire > 1) dmg *= sustainedFire

        // Rule 5 L1 Generic % (Helmet 伤百).
        var percentHit = includesPercent
        if (allowProc && bonuses.pctHpGeneric > 0f) {
            val extra = calcL1PercentDamage(e.maxHp, bonuses.pctHpGeneric, bonuses.panelAttack(),
                isCritPercent = false, genericCapMul = bonuses.pctHpGenericAtkCapMul)
            dmg += extra
            if (extra > 0f) percentHit = true
        }

        // Rule 2 & Rule 5: Base Crit 125% (1.25×) + Boots 满血必暴 + L1 Crit % (暴百 8%, strictly capped at 5× ATK!) + Gun Lv.31!
        var isCrit = false
        if ((allowProc || statusTick) && rollCritical(e)) {
            isCrit = true
            val gunLv31Crit = if (sourceSkill == "gun" && impact?.gunIceShard != true && (skillLevels["gun"] ?: 0) >= 31) 0.60f else 0f
            dmg *= (bonuses.critDmg + gunLv31Crit)
            if (allowProc && bonuses.pctHpCrit > 0f) {
                val extra = calcL1PercentDamage(e.maxHp, bonuses.pctHpCrit, bonuses.panelAttack(), isCritPercent = true, critCapMul = bonuses.pctHpCritAtkCapMul)
                dmg += extra
                if (extra > 0f) percentHit = true
            }
            if (allowProc && bonuses.critHealWall > 0f && critHealCd <= 0f) {
                hp = minOf(maxHp, hp + bonuses.critHealWall)
                critHealCd = 0.65f
            }
        }

        // Authentic Gun on-hit control gems (护臂 磁枪眩晕 / 战靴 磁枪冻结 & 磁枪重伤)
        if (allowProc && sourceSkill == "gun") {
            if (bonuses.gunStunChance > 0f && rng.nextFloat() < bonuses.gunStunChance)
                applyControl(e, ControlType.STUN, bonuses.gemSecondary("gun_stun", 1f))
            if (bonuses.gunFreezeChance > 0f && rng.nextFloat() < bonuses.gunFreezeChance)
                applyIceFreeze(e, bonuses.gemSecondary("gun_freeze", 1f))
            if (bonuses.gunGrievousChance > 0f && rng.nextFloat() < bonuses.gunGrievousChance)
                applyGrievous(e, bonuses.gemSecondary("gun_grievous", 3f))
        }
        // Arc derivatives may be ineligible for recursive procs but still ignite their targets.
        if (sourceSkill == "arc" && element == ElementType.ELECTRIC && dmg > 0f) igniteFromArc(e)
        if (triggerSkillHit) {
            if (element == ElementType.ICE && bonuses.iceGemFrostbiteStacks > 0) {
                applyFrostbite(e, bonuses.iceGemFrostbiteStacks, 10f)
            }
            when (sourceSkill) {
                "antimatter" -> {
                    if (bonuses.beamStunChance > 0f && rng.nextFloat() < bonuses.beamStunChance)
                        applyControl(e, ControlType.STUN, bonuses.gemSecondary("beam_stun_a", 1f))
                    if (e.isFrozenAny && bonuses.beamIceRefractChance > 0f && rng.nextFloat() < bonuses.beamIceRefractChance) {
                        enemies.firstOrNull { it.id != e.id && it.hp > 0f && !it.burrowed && hypot(it.x - e.x, it.z - e.z) < 0.85f }?.let { nb ->
                            effects.add(LiveEffect(nextId++, EffectKind.BEAM, e.x, e.z, nb.x, nb.z, radius = 0.06f, colorHex = 0xFF7DD3FC, life = 0.25f, maxLife = 0.25f))
                            applyDamage(nb, base * 0.45f, ElementType.ENERGY, "antimatter", allowProc = false)
                        }
                    }
                }
                "orbital_laser" -> {
                    var count = bonuses.gemValue("laser_refract_a").toInt()
                    if (count > 0) {
                        // The tabletop uses 1.25 logical units for 400 range.
                        val share = bonuses.gemSecondary("laser_refract_a")
                        for (nb in enemies) {
                            if (nb === e || nb.hp <= 0f || nb.burrowed || hypot(nb.x - e.x, nb.z - e.z) > .3125f) continue
                            effects.add(LiveEffect(nextId++, EffectKind.BEAM, e.x, e.z, nb.x, nb.z, radius = .048f, colorHex = 0xFFFDE047, life = .28f, maxLife = .28f))
                            applyDamage(nb, base * share, ElementType.ENERGY, sourceSkill, allowProc = false)
                            if (--count <= 0) break
                        }
                    }
                    if (e.isFrozenAny && bonuses.laserIceRefractChance > 0f && rng.nextFloat() < bonuses.laserIceRefractChance) {
                        enemies.firstOrNull { it.id != e.id && it.hp > 0f && !it.burrowed && hypot(it.x - e.x, it.z - e.z) < 0.85f }?.let { nb ->
                            effects.add(LiveEffect(nextId++, EffectKind.BEAM, e.x, e.z, nb.x, nb.z, radius = 0.06f, colorHex = 0xFFFDE047, life = 0.25f, maxLife = 0.25f))
                            applyDamage(nb, base * 0.45f, ElementType.ENERGY, "orbital_laser", allowProc = false)
                        }
                    }
                }
                "quantum_orb" -> {
                    if (bonuses.orbIgniteSec > 0f && !e.spec.immuneFire) {
                        e.burnTimer = maxOf(e.burnTimer, negativeDuration(e, bonuses.orbIgniteSec))
                        e.burnDps = maxOf(e.burnDps, effectiveAtk() * 0.16f)
                    }
                }
                "arc" -> {
                    if (bonuses.arcSpawnOrbJumps > 0) spawnPlainOrb(e, bonuses.arcSpawnOrbJumps, fromArc = true)
                }
                "vibro_blade" -> {
                    if (bonuses.bladeGrievousPct > 0f) {
                        applyGrievous(e, 10f)
                        if (e.grievousTimer > 0f) {
                            val maxStacks = bonuses.gemSecondary("blade_grievous_p").toInt().takeIf { it > 0 } ?: 5
                            e.bladeWoundStacks = minOf(e.bladeWoundStacks + 1, maxStacks)
                            e.bladeWoundTimer = negativeDuration(e, 10f)
                        }
                    }
                }
            }
        }

        val shieldMul = when {
            element == ElementType.ELECTRIC && sourceSkill == "gun" && gunBulletPath == BulletPath.ELECTRIC &&
                gunElementTier > 0 -> 2.10f // Upgrade doubles the +55% shield bonus only.
            element == ElementType.ELECTRIC || element == ElementType.ENERGY -> 1.55f
            else -> 1f
        } * (1f + bonuses.shieldBreakBonus)
        val beforeExecution = dmg
        dmg = resolveGemDamage(e, dmg, gemProcRate, statusTick, frostbiteTick, shieldMul)
        // The bracer rolls on Zero Field damage, not every freeze from every skill.
        // Continuous fields use the same time-normalized proc weight as other hit gems.
        if (sourceSkill == "zero_field" && dmg > 0f && bonuses.deepFreezeChance > 0f &&
            rng.nextFloat() < bonuses.deepFreezeChance * (if (gemProcRate > 0f) gemProcRate.coerceAtMost(1f) else 1f)) {
            applyControl(e, ControlType.DEEP_FREEZE, 1.35f)
        }
        applyLoss(e, dmg, shieldMul)
        // A mixed hit has one final number. Execution takes precedence only if it raised
        // the damage. A rolled gem that changed nothing leaves the original style intact.
        if (impact != null) {
            val style = when {
                dmg > beforeExecution -> DamageStyle.EXECUTION
                percentHit -> DamageStyle.PERCENT
                else -> DamageStyle.STANDARD
            }
            emitImpact(e, impact, dmg, isCrit, style)
        } else if (percentHit && dmg == beforeExecution) {
            showPercentDamage(e, dmg.toDouble())
        }
        if (!statusTick && dmg > 0f) skillContactSink?.contact(e, sourceSkill, isCrit)
        e.lastHitSkill = sourceSkill
        e.hitFlash = 0.14f
        e.knockbackAnim = maxOf(e.knockbackAnim, (if (isCrit) 0.9f else 0.45f) * KNOCKBACK_EFFECT_SCALE)
        recordDamage(sourceSkill, dmg.toDouble())
        if (triggerSkillHit) recordSkillHitForSkins(sourceSkill, e)
        return if (isCrit) -dmg else dmg
    }

    private fun emitImpact(e: LiveEnemy, shot: LiveBullet, amount: Float, crit: Boolean, style: DamageStyle) {
        val blade = shot.sourceSkill == "vibro_blade"
        val cryo = shot.sourceSkill == "cryo"
        val color = when {
            blade -> 0xFF2DD4BFL
            cryo -> 0xFF4CC9F0L
            crit -> 0xFFFACC15L
            else -> shot.colorHex
        }
        emitVfx(VfxEvent(
            if (crit) VfxKind.CRIT_HIT else VfxKind.HIT,
            if (blade) e.x else shot.x, if (blade) e.z else shot.z,
            y = if (blade) .12f else shot.y + .04f, colorHex = color,
            scale = if (crit) 1.35f else if (blade || cryo) 1f else .85f,
            damage = amount.roundToLong(), damageStyle = style,
        ))
    }

    private fun rollCritical(e: LiveEnemy): Boolean {
        if (bonuses.fullHpGuaranteedCrit && e.preciseHp >= e.preciseMaxHp) return true
        val extraShockCrit = if (e.shockTimer > 0f && coreEffectStar("core_arc") >= 5) .15f else 0f
        return rng.nextFloat() < (bonuses.critRate + extraShockCrit + bonusCritForNextCall).coerceAtMost(.95f)
    }

    private fun resolveGemDamage(
        e: LiveEnemy, damage: Float, gemProcRate: Float, statusTick: Boolean, frostbiteTick: Boolean,
        shieldMul: Float = 1f,
    ): Float {
        var dmg = damage
        if (dmg > 0f && gemProcRate > 0f && !e.isBoss && !e.isElite) {
            val ikChance = (bonuses.instantKillChance * gemProcRate).coerceIn(0f, 1f)
            val tpChance = (bonuses.teleportChance * gemProcRate).coerceIn(0f, 1f)
            // A capped kill can leave the target alive. Each layer rolls both gems even
            // when another hit just triggered them. The ordinary hit cooldowns still apply elsewhere.
            val kill = ikChance > 0f && (statusTick || e.instakillIcd <= 0f) && rng.nextFloat() < ikChance
            if (kill) {
                val instakillCap = calcInstakillCap(bonuses.panelAttack(), bonuses.instantKillAtkCapMul)
                val pool = e.preciseHp + e.preciseShield
                // Round up only the remaining pool, never the cap. A Float rounded down could
                // leave a tiny sliver of HP on an otherwise lethal roll.
                val target = pool.toFloat().let { if (it.toDouble() < pool) Math.nextUp(it) else it }
                dmg = maxOf(dmg, minOf(target, instakillCap))
                val shieldCost = e.preciseShield / shieldMul
                if (damage - shieldCost < e.preciseHp && dmg - shieldCost >= e.preciseHp) {
                    instakillFinishes++
                    if (elapsedSec >= nextExecutionNotice) {
                        nextExecutionNotice = elapsedSec + .24f
                        emitVfx(VfxEvent(VfxKind.GEM_EXECUTE, e.x, e.z, y = e.y + .10f))
                    }
                } else if (dmg > damage && elapsedSec >= nextCappedNotice) {
                    nextCappedNotice = elapsedSec + .85f
                    emitVfx(VfxEvent(VfxKind.GEM_CAPPED, e.x, e.z, y = e.y + .10f))
                }
                // Debounces only the flash. Status rolls never consume the direct-hit cooldown.
                if (!statusTick || e.statusFlashCooldown <= 0f) {
                    effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, e.x, e.z, radius = 0.30f, colorHex = 0xFFEF4444, life = 0.36f, maxLife = 0.36f))
                    if (statusTick) e.statusFlashCooldown = .4f
                }
                if (!statusTick) e.instakillIcd = 0.40f
                instakillProcs++
            }
            val canRollTeleport = frostbiteTick || (!statusTick && !kill && e.teleportIcd <= 0f && e.z < 2.45f)
            if (tpChance > 0f && canRollTeleport && !advancedWalls.rooted(e) && rng.nextFloat() < tpChance && e.z < 2.45f) {
                val oldZ = e.z
                effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, e.x, oldZ, radius = 0.24f, colorHex = 0xFF38BDF8, life = 0.32f, maxLife = 0.32f))
                e.z = SPAWN_Z - 0.08f
                e.attackCooldown = maxOf(e.attackCooldown, 0.85f)
                e.teleportIcd = 0.75f
                teleportProcs++
                if (elapsedSec >= nextTeleportNotice) {
                    nextTeleportNotice = elapsedSec + .32f
                    emitVfx(VfxEvent(VfxKind.GEM_TELEPORT, e.x, oldZ, y = e.y + .10f))
                }
                effects.add(LiveEffect(nextId++, EffectKind.SHOCKWAVE, e.x, e.z, radius = 0.28f, colorHex = 0xFF7DD3FC, life = 0.38f, maxLife = 0.38f))
            }
        }

        return dmg
    }

    private fun applyLoss(e: LiveEnemy, damage: Float, shieldMul: Float) {
        if (damage > 0f && e.orbConductsUntil > elapsedSec && e.paralyzeTimer > 0f &&
            !e.isCcImmune && !resolvingOrbSpark) conductOrbSpark(e)
        var rem = damage.toDouble()
        if (e.shield > 0f) {
            val shield = e.preciseShield
            val shieldDamage = rem * shieldMul
            if (shieldDamage <= shield) {
                e.preciseShield = shield - shieldDamage
                return
            }
            e.preciseShield = 0.0
            rem -= shield / shieldMul
        }
        if (rem > 0.0) e.preciseHp -= rem
    }

    private fun pickTarget(
        laneSign: Int,
        maxZ: Float = GUN_RANGE_Z,
        canHitFlying: Boolean = true,
        originX: Float = if (isCoop && laneSign < 0) -0.44f else if (isCoop && laneSign > 0) 0.44f else 0f,
    ): LiveEnemy? {
        val bx = aimBeaconX
        val bz = aimBeaconZ
        var fallback: LiveEnemy? = null
        var best: LiveEnemy? = null
        var distance = Float.POSITIVE_INFINITY
        // Preserve encounter order on ties and fall back to either lane when ours is empty.
        for (e in enemies) {
            if (e.hp <= 0f || e.burrowed || (!canHitFlying && e.aboveGround)) continue
            if (!isWithinArcRange(e.x, e.z, originX, maxZ)) continue
            if (bx != null && bz != null && laneSign <= 0) {
                val d = hypot(e.x - bx, e.z - bz)
                if (d < distance) {
                    distance = d
                    best = e
                }
                continue
            }
            if (laneSign != 0 && (fallback == null || e.z < fallback.z)) fallback = e
            if ((laneSign < 0 && e.x > 0.08f) || (laneSign > 0 && e.x < -0.08f)) continue
            if (best == null || e.z < best.z) best = e
        }
        return best ?: fallback
    }

    /** The caller verifies the practice mode and wave objective before authorizing this settlement. */
    fun finishTraining() {
        if (!running || isCoop || (overlay != BattleOverlay.NONE && overlay != BattleOverlay.PAUSED)) return
        trainingSettlement = true
        finish(victory = false)
    }

    fun finish(victory: Boolean) {
        if (!running && overlay == BattleOverlay.RESULT) return
        running = false
        paused = true
        overlay = BattleOverlay.RESULT
        clearBattlePrompts()
        val hpPct = ((hp / maxHp.coerceAtLeast(1f)) * 100f).roundToInt().coerceIn(0, 100)
        val stars = when {
            !victory -> 0
            hpPct >= 95 -> 3
            hpPct >= 50 -> 2
            else -> 1
        }
        val modeTitle = when {
            isCoop -> "星际救援 · 2P 协防"
            modeConfig.mode == SortieMode.ELITE -> "主线精英 · 第 ${stage.id} 关"
            modeConfig.mode == SortieMode.RESCUE -> "环球救援 · 难度 ${GlobalRescue.difficultyOf(stage.id)}"
            modeConfig.mode == SortieMode.FOG_MAZE -> "迷雾深空 · 节点突围"
            modeConfig.mode == SortieMode.TRIAL -> "元素试炼 · ${modeConfig.trialElement?.displayName ?: "全系"}专场"
            modeConfig.mode == SortieMode.ENDLESS -> "无尽防线 · 极限波次"
            else -> stage.name
        }
        val damageSources = dpsMap.entries.filter { it.value > 0f }.sortedByDescending { it.value }.map { it.key to it.value }
        val modeGold = when {
            modeConfig.mode == SortieMode.RESCUE -> 0
            modeConfig.mode == SortieMode.ENDLESS -> 1200 + wave * 620
            modeConfig.mode == SortieMode.ELITE -> if (victory) 3600 + stage.id * 950 else 950 + wave * 180
            modeConfig.mode == SortieMode.TRIAL -> if (victory) 3000 + stage.id * 700 else 850 + wave * 150
            modeConfig.mode == SortieMode.FOG_MAZE -> if (victory) 2600 + stage.id * 650 else 750 + wave * 140
            else -> if (victory) RewardRules.campaignVictoryGold(stage.id) else 800 + wave * 120
        }
        val modeDiamonds = when {
            modeConfig.mode == SortieMode.RESCUE -> 0
            trainingSettlement -> 0
            modeConfig.mode == SortieMode.ENDLESS -> RewardRules.endlessDiamonds(wave)
            modeConfig.mode == SortieMode.ELITE -> if (victory) 75 else 0
            modeConfig.mode == SortieMode.TRIAL -> if (victory) 65 else 0
            modeConfig.mode == SortieMode.FOG_MAZE -> if (victory) 55 else 0
            else -> if (victory) 50 + stars * 15 else 0
        }
        val modePotions = when {
            modeConfig.mode == SortieMode.RESCUE -> 0
            modeConfig.mode == SortieMode.ELITE -> if (victory) 3 else 1
            modeConfig.mode == SortieMode.FOG_MAZE -> if (victory) 2 else 0
            else -> if (victory) 2 else 0
        }
        val modeGems = when {
            modeConfig.mode == SortieMode.RESCUE -> if (victory) GlobalRescue.GEM_COUNT else 0
            trainingSettlement -> 1
            modeConfig.mode == SortieMode.ELITE -> if (victory) 3 else 1
            modeConfig.mode == SortieMode.ENDLESS -> (1 + wave / 4).coerceAtMost(6)
            else -> if (victory) (if (isCoop) 4 else 2) else 1
        }
        val procBadge = if (teleportProcs > 0 || instakillProcs > 0) "（传送×$teleportProcs · 秒杀触发×$instakillProcs · 秒杀击杀×$instakillFinishes）" else ""
        val diagnosis = if (trainingSettlement) {
            "训练完成 · 已到达第 ${wave} 波，按基础奖励结算。"
        } else if (victory) {
            when {
                stage.id == StarportCatalog.stages.last().id && modeConfig.mode == SortieMode.CAMPAIGN ->
                    "♛ 第 ${stage.id} 关《${stage.name}》通关$procBadge！150 关主线已完成，可前往无尽防线继续挑战。"
                stage.id == 100 && modeConfig.mode == SortieMode.CAMPAIGN ->
                    "第 100 关《${stage.name}》通关$procBadge！继续前往第 101 关。"
                stage.id >= 81 && modeConfig.mode == SortieMode.CAMPAIGN && procBadge.isNotEmpty() ->
                    "✦ 终局怪海突围成功$procBadge"
                else -> procBadge.trim()
            }
        } else {
            procBadge + buildDefeatDiagnosis()
        }
        val summary = BattleResultSummary(
            victory = victory || (!trainingSettlement && modeConfig.mode == SortieMode.ENDLESS && wave >= 5),
            stageName = modeTitle,
            isCoop = isCoop,
            stars = stars,
            hpPercent = hpPct,
            kills = kills,
            durationSec = elapsedSec.roundToInt().coerceAtLeast(1),
            reachedWave = wave,
            maxWaves = maxWaves,
            dpsBreakdown = damageSources,
            rewardGold = modeGold,
            rewardDiamonds = modeDiamonds,
            rewardPotions = modePotions,
            rewardGems = modeGems,
            serverValidated = false,
            diagnosis = diagnosis,
        )
        lastResult = summary
        onBattleFinished?.invoke(summary)
    }

    /** Generates targeted late-game Skill × Gem counter-build advice on defeat so players know how to break walls! */
    private fun buildDefeatDiagnosis(): String {
        val muts = stage.mutators
        return when {
            stage.id >= 81 && (bonuses.teleportChance <= 0f || bonuses.instantKillChance <= 0f) ->
                "战术复盘：第 81–150 关为【终局超厚血装甲怪海】！纯伤害清怪极易压墙，强推佩戴足具【传送宝石(2%–4%)】+ 裤子【秒杀宝石(1%–3%)】配高频穿透/多段技能破局！"
            StageMutator.RAPID_REGEN in muts && (stage.id == 99 || (bonuses.gunGrievousChance <= 0f && bonuses.bladeGrievousPct <= 0f)) ->
                "每秒回复最大生命的 0.5%，每秒最多 100 万。重伤使实际回血减半，感电或重伤可阻止回盾。"
            StageMutator.REGEN_SHIELD in muts && bonuses.shieldBreakBonus < 0.20f ->
                "重装再生盾每 12 秒回复 6% 护盾，146 关起每次最多 420 万。重伤或感电可以阻止回盾。"
            StageMutator.FLAME_BASTION in muts && coreEffectStar("core_thermo") > 0 && (skillLevels["thermo"] ?: 0) < 31 ->
                "战术复盘：本关带【烈焰壁垒】火抗极高！建议临时切换冰/电预设核心，或将星火熔爆弹升至 Lv.31 破火免。"
            StageMutator.DUAL_BOSS in muts && bonuses.pctHpCrit <= 0f ->
                "战术复盘：终局【双王降临】血量极厚！建议切至「BOSS百爆预设」配齐【暴百 + 齐射 + 穿透】与城墙脉冲救场炮。"
            StageMutator.FRENZY in muts && bonuses.teleportChance <= 0f && bonuses.ccDurationBonus <= 0f ->
                "战术复盘：【狂暴推进】压墙极快！建议带极寒霜域 + 【传送/秒杀/控时】宝石，或换上【极寒晶壁】城墙皮肤。"
            bonuses.wallRepulsorLv <= 0 && stage.id >= 15 ->
                "战术复盘：防线承受高压！可先去【技能防线】加固城墙解锁「脉冲推斥救场炮」，或去【宝石装备】3合1升品宝石与装备共鸣。"
            else ->
                "可通过环球救援、元素试炼或雾境迷宫获取宝石、手册与技能碎片，强化后再战第 ${stage.id} 关！"
        }
    }

    private val freezeDecay: Float
        get() = if (StageMutator.FROST_RESIST in stage.mutators) 1.65f else 1f

    fun snapshot(rttMs: Int = 24): BattleHudSnapshot {
        val threats = threatHud(enemies, elapsedSec, modeConfig.mode == SortieMode.ENDLESS, freezeDecay)
        val boss = threats.firstOrNull { it.isBoss }
        val mech = StarportCatalog.cosmetics.firstOrNull { it.id == bonuses.mechId }
        val hudStageName = when {
            isCoop -> "星际救援 · 2P 双防线"
            modeConfig.mode == SortieMode.ELITE -> "主线精英 · 第 $wave/$maxWaves 波"
            modeConfig.mode == SortieMode.RESCUE -> "环球救援 · 难度 ${GlobalRescue.difficultyOf(stage.id)}"
            modeConfig.mode == SortieMode.FOG_MAZE -> "迷雾深空 · 节点战"
            modeConfig.mode == SortieMode.TRIAL -> "${modeConfig.trialElement?.displayName ?: ""}试炼"
            modeConfig.mode == SortieMode.ENDLESS -> "无尽防线 · 第 $wave 波"
            else -> stage.name
        }
        return BattleHudSnapshot(
            running = running,
            isCoop = isCoop,
            paused = paused,
            stageId = stage.id,
            stageName = hudStageName,
            biome = stage.biome,
            wave = wave,
            maxWaves = maxWaves,
            activeEnemyCount = enemies.size,
            totalRunMonsters = totalRunMonsters,
            totalSpawnedMonsters = totalSpawnedMonsters,
            waveTotalSpawn = waveTotalSpawn,
            waveSpawned = waveSpawned,
            queuedMinions = if (running && soloCampaign) waveQueue.size else 0,
            nextWaveCountdown = if (running && betweenWaves()) {
                ceil(clearWaveDelay - clearFieldSec - 0.0001f).toInt().coerceAtLeast(1)
            } else 0,
            hp = hp,
            maxHp = maxHp,
            shieldHp = shieldHp,
            guaranteedShieldHp = guaranteedShieldHp,
            wallInvincibleSec = wallInvincibleTimer,
            engineerRepairSec = engineer.visibleSeconds,
            wallCooldowns = wallCooldownHud(),
            infiniteFirepowerSec = infiniteFirepowerTimer,
            draftMode = modeConfig.draftMode,
            draftPicksLeft = draftPicksLeft,
            allyHp = allyHp,
            allyMaxHp = allyMaxHp,
            allyAiTakeover = allyAiTakeover,
            allyReconnectSec = ceil(allyReconnectSec).toInt(),
            level = level,
            xp = xp,
            xpNeed = xpNeed,
            kills = kills,
            speedMultiplier = speedMultiplier,
            mechCharge = mechCharge,
            mechActiveSec = mechActiveSec,
            mechName = mech?.name ?: "赤焰泰坦",
            threats = threats,
            activeBossName = boss?.name,
            activeBossHpRatio = boss?.hpRatio ?: 0f,
            bossEnraged = boss?.enraged == true,
            bossEnrageSecLeft = boss?.enrageSeconds ?: 0,
            elapsedSec = elapsedSec.toInt().coerceAtLeast(0),
            nextMilestoneLabel = when {
                modeConfig.mode == SortieMode.ENDLESS -> "无尽 ${formatClock(elapsedSec)}"
                siegeEnabled && siegeSecondsLeft == 0 -> "围攻中 · 1%/秒"
                siegeEnabled && siegeClock >= SIEGE_START_SEC - 90 ->
                    "围攻 ${formatClock((siegeSecondsLeft ?: 0).toFloat())}"
                sustainedFire > 1 -> "终波集火 ×$sustainedFire"
                nextEventIndex < eventPlan.size -> milestoneLabel().orEmpty()
                boss != null && !boss.enraged -> "狂暴 ${formatClock(maxOf(0f, BOSS_ENRAGE_TIME_SEC - elapsedSec))}"
                boss != null && boss.enraged -> "🔥 狂暴中"
                else -> "终局清场"
            },
            skillSlots = activeSkills.take(5).mapNotNull { sid ->
                val sk = StarportCatalog.skillMap[sid] ?: return@mapNotNull null
                val tier = skillRunTier[sid] ?: 1
                val maxCd = skillCooldown(sid)
                ActiveSkillSlotHud(sid, sk.name.take(4), sk.element.color, maxOf(0f, cooldowns[sid] ?: 0f), tier, maxCd)
            },
            selectedAffixes = selectedAffixes.toList(),
            overlay = overlay,
            draftOptions = draftOptions,
            hoverDraftIndex = hoverDraftIndex,
            freeRefreshLeft = freeRefreshLeft,
            coopDraftCountdownSec = ceil(coopDraftTimer).toInt().coerceAtLeast(1),
            airdropRewards = airdropRewards,
            activeSupplyPodReady = activeSupplyPod != null,
            activeSupplyPodLabel = activeSupplyPod?.sourceLabel ?: "",
            wallBlocksLeft = remainingImmunities,
            wallImpact = if (elapsedSec - wallImpactTime < 0.95f) {
                WallImpactHud(impactHpLoss, impactShieldLoss, impactBlocks, impactProtection)
            } else null,
            gunBurst = gunBurst,
            gunVolley = gunVolley,
            gunPierce = gunPierce,
            gunAmmo = gunAmmo,
            gunMagCapacity = gunMagCapacity,
            gunReloadLeft = gunReloadLeft,
            gunReloadDuration = gunReloadDuration,
            gunElement = gunElement,
            gunBulletPathLabel = gunBulletPath.badgeLabel,
            result = lastResult,
            rttMs = rttMs,
        )
    }
}
