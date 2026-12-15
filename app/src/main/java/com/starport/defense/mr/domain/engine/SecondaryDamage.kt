package com.starport.defense.mr.domain.engine

/** All values are pre-crit, pre-resistance. Never use HP lost (which may include gem procs). */
internal object SecondaryDamage {
    const val SPLIT_RATIO = .40f
    const val BURSTS = 4
    fun gunBlast(primary: Float) = primary * .05f
    fun magnetic(attack: Float) = attack * .02f
    fun iceShard(attack: Float) = attack * .10f
    fun blast(body: Float) = body * .10f
    fun spark(body: Float) = body * .05f
    fun deathBlast(attack: Float) = attack * .20f

    fun split(primary: Float, level: Int, boosted: Boolean): Float {
        val research = if (level >= 22) 1.25f else 1f
        return primary * SPLIT_RATIO * research * if (boosted) 2f else 1f
    }
}
