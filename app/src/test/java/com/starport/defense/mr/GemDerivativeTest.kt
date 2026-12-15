package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.engine.BattleSimulation
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveEnemy
import com.starport.defense.mr.domain.engine.BattleSimulation.LiveOrb
import com.starport.defense.mr.domain.model.CombatBonuses
import com.starport.defense.mr.domain.model.ElementType
import org.junit.Assert.*
import org.junit.Test

class GemDerivativeTest {
    private val catalog = StarportCatalog
    private val grunt = catalog.enemyMap.getValue("sw_grub").copy(
        weakElements = emptySet(), negativeDurReduce = 0f,
    )
    private fun target(id: Int, hp: Float = 100_000f, dodge: Float = 0f) =
        LiveEnemy(id, grunt.copy(evasionChance = dodge), 0f, 1f, 0f, hp, hp, 0f, 0f, 0, stunTimer = 8f)

    private fun gear(key: String, rank: Int) =
        catalog.createGemFromTemplate(catalog.affixByKey.getValue(key), rank, key)

    private fun sim(stats: CombatBonuses) = BattleSimulation(227L).apply {
        start(catalog.stages.first(), stats, mapOf("gun" to 1, "star_barrage" to 1, "arc" to 1), false)
        activeSkills.clear()
        enemies.clear()
        cooldowns["gun"] = 999f
    }

    private fun fragments(
        pants: Int = 7, air: Int = 7, shocked: Boolean = true, hp: Float = 100_000f,
        neutral: Boolean = false, dodge: Float = 0f, blocks: Int = 0,
    ): Float {
        val gem = gear("barrage_frag_p", pants)
        val s = sim(CombatBonuses(atkFlat = 1, critRate = 0f, equippedGems = mapOf(gem.affixKey to gem),
            pctHpAirstrike = if (air > 0) gear("airstrike_pct", air).value else 0f))
        s.activeSkills.add("star_barrage")
        s.cooldowns["star_barrage"] = 0f
        s.takenEntryIds.add("barrage_nuke")
        s.enemies.add(target(701, 1f))
        s.step(.01f)
        // Let the original explosion finish before either shard can hit the new target.
        val pair = s.bullets.filter { it.fragment && !it.neutralFragment }
        assertEquals(2, pair.size)
        s.activeSkills.clear()
        s.enemies.clear()
        s.pools.clear()
        s.bullets.clear()
        s.dpsMap.clear()
        val next = target(702, hp, dodge).apply {
            if (shocked) shockTimer = 2f
            blocksLeft = blocks
        }
        s.enemies.add(next)
        s.bullets.addAll(pair.map { it.copy(x = next.x, z = next.z, neutralFragment = neutral) })
        s.step(.01f)
        assertTrue(s.bullets.none { it.fragment })
        return s.dpsMap["star_barrage"] ?: 0f
    }

    @Test fun pantsShardsCheckTheActualVictimAndApplyOneCappedComponentEach() {
        for (rank in 4..7) {
            val base = fragments(pants = rank, air = 0)
            assertEquals(8_000f, fragments(pants = rank, air = 6) - base, .05f)
            assertEquals(16_000f, fragments(pants = rank) - base, .05f)
        }
        assertEquals(200_000f, fragments(hp = 5_000_000f) - fragments(air = 0, hp = 5_000_000f), .1f)
    }

    @Test fun noShockedHitMeansNoAirstrikeBonusAndLegacyNeutralFragmentsStaySeparate() {
        assertEquals(fragments(air = 0, shocked = false), fragments(shocked = false), .001f)
        assertEquals(fragments(air = 0, neutral = true), fragments(neutral = true), .001f)
        assertEquals(0f, fragments(dodge = 1f), .001f)
        assertEquals(0f, fragments(blocks = 2), .001f)
    }

    @Test fun actualArcOrbIgnitesTheNextVictimOnceAndRefreshesInsteadOfStacking() {
        for (rank in 4..7) {
            val s = sim(CombatBonuses(atkFlat = 100, critRate = 0f,
                pctHpElecBurn = gear("elec_burn_pct", 7).value,
                arcSpawnOrbJumps = gear("arc_spawn_orb_g", rank).value.toInt()))
            val first = target(803)
            val second = target(804).apply { x = .06f }
            s.enemies.addAll(listOf(first, second))
            s.applyDamage(first, 10f, ElementType.ELECTRIC, "arc")
            assertTrue(s.orbs.single().fromArc)
            s.step(.01f)
            assertEquals(0f, second.elecBurnTimer, .001f)
            s.step(.01f)
            assertTrue(second.elecBurnTimer in 4.9f..5f)
            assertEquals(second.maxHp, second.elecBurnSnapshotHp, 0f)
            repeat(6) { s.step(.01f) }
            assertTrue(s.orbs.isEmpty())
            val prev = second.hp
            s.tickNegativeDamage(second, 1f)
            assertEquals(500f, prev - second.hp, .05f)
        }
    }

    @Test fun nonArcOrbsAndEvadedBouncesDoNotApplyArcBurn() {
        for (arc in listOf(false, true)) {
            val s = sim(CombatBonuses(atkFlat = 100, critRate = 0f, pctHpElecBurn = .025f))
            val enemy = target(903, dodge = if (arc) 1f else 0f)
            s.enemies.add(enemy)
            s.orbs.add(LiveOrb(904, enemy.x, enemy.z, enemy.id, 1, 10f, 2f, isSecondary = true, fromArc = arc))
            s.step(.01f)
            assertEquals(0f, enemy.elecBurnTimer, 0f)
        }
    }
}
