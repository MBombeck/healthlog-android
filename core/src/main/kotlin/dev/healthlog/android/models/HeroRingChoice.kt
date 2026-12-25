package dev.healthlog.android.models

import dev.healthlog.android.util.fromRawValue

/** Which rings the row of scores shows and in what order. The rules are those of the server, so the picker and the page never disagree. */
object HeroRingChoice {
    /** For everyone who never chose. */
    val defaultChosen: List<HeroRingID> = listOf(HeroRingID.healthScore, HeroRingID.sleepScore, HeroRingID.readiness)

    /** What the row held before server 1.51 for the same people. The server fills it up to three. */
    val legacyDefault: List<HeroRingID> = listOf(HeroRingID.healthScore, HeroRingID.medCompliance)

    /** Both defaults as the server resolves them, the one of 1.50 filled to three: what an account holds that never chose a ring. */
    val neverChosen: List<List<HeroRingID>> by lazy { listOf(defaultChosen, chosen(resolved = null, storedOrder = legacyDefault.map { it.rawValue })) }

    val catalogue: List<HeroRingID> = listOf(
        HeroRingID.healthScore, HeroRingID.sleepScore, HeroRingID.readiness, HeroRingID.recovery, HeroRingID.medCompliance, HeroRingID.cycle,
    )

    fun isOpen(featureKeys: String?): Boolean = ServerFeatureKeys.isOpen(ServerFeatureKey.dashboardHeroRings, stored = featureKeys)

    fun maximum(heroRingsOpen: Boolean, offered: List<HeroRingID>): Int = if (heroRingsOpen) maxOf(1, offered.size) else HeroRingID.maxOrderLength

    /** What the picker begins with: what the server resolved, else the stored order read by its rule. */
    fun chosen(resolved: List<HeroRingID>?, storedOrder: List<String>?): List<HeroRingID> {
        if (!resolved.isNullOrEmpty()) return resolved.distinct()
        val stored = storedOrder.orEmpty().mapNotNull { HeroRingID.entries.fromRawValue(it) }.distinct()
        if (stored.isEmpty()) return defaultChosen
        if (stored == legacyDefault) return stored + defaultChosen.filter { it !in stored }.take(defaultChosen.size - stored.size)
        return stored
    }

    /** The cycle only where the server offers it, or where somebody already chose it. */
    fun offered(choices: List<HeroRingID>?, chosen: List<HeroRingID>): List<HeroRingID> {
        val base = choices ?: catalogue.filter { it != HeroRingID.cycle }
        return catalogue.filter { it in base || it in chosen }
    }

    /** The two fields of the layout that store a choice. */
    data class Fields(val selected: List<String>, val order: List<String>)

    fun fields(chosen: List<HeroRingID>): Fields {
        val rings = if (chosen.isEmpty()) defaultChosen else chosen.distinct()
        return Fields(selected = rings.filter { it != HeroRingID.healthScore }.map { it.rawValue }, order = rings.map { it.rawValue })
    }

    /** Adds the ring at the end or takes it out. The last one stays. */
    fun toggling(ring: HeroRingID, `in`: List<HeroRingID>, maximum: Int): List<HeroRingID> = when {
        ring in `in` -> if (`in`.size > 1) `in` - ring else `in`
        `in`.size < maximum -> `in` + ring
        else -> `in`
    }

    /** One place earlier (-1) or later (+1). At an end nothing moves. */
    fun moving(ring: HeroRingID, by: Int, `in`: List<HeroRingID>): List<HeroRingID> {
        val from = `in`.indexOf(ring)
        val to = from + by
        if (from < 0 || to !in `in`.indices) return `in`
        return `in`.toMutableList().also { it[from] = `in`[to]; it[to] = ring }
    }
}
