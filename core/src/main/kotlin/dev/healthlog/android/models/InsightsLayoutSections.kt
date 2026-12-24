package dev.healthlog.android.models

/** The sections of the overview, in the order of the server. */
object InsightsLayoutSectionId {
    const val wellnessScores = "wellness-scores"
    const val dailyBriefing = "daily-briefing"
    const val vitals = "vitals"
    const val trends = "trends"
    const val periodReview = "period-review"
    const val cycleSummary = "cycle-summary"
    const val signals = "signals"
    const val rhythmEvents = "rhythm-events"
    const val healthStatus = "health-status"
    const val breathing = "breathing"
    const val labsChanges = "labs-changes"
    const val ecg = "ecg"

    val allInDefaultOrder: List<String> = listOf(
        wellnessScores, dailyBriefing, vitals, trends, periodReview, cycleSummary, signals, rhythmEvents, healthStatus, breathing, labsChanges, ecg,
    )

    val known: Set<String> = allInDefaultOrder.toSet()

    val defaultSections: List<InsightsLayoutSection>
        get() = allInDefaultOrder.mapIndexed { order, id -> InsightsLayoutSection(id = id, visible = true, order = order) }
}

/** What to draw and to edit: the known sections in the stored order, and behind them the ones the layout never spoke of. */
val InsightsLayout.resolvedSections: List<InsightsLayoutSection>
    get() {
        if (sections.isNullOrEmpty()) return InsightsLayoutSectionId.defaultSections
        val kept = sections.filter { it.id in InsightsLayoutSectionId.known }.distinctBy { it.id }.sortedBy { it.order }
        val seen = kept.map { it.id }.toSet()
        val missing = InsightsLayoutSectionId.allInDefaultOrder.filter { it !in seen }.map { InsightsLayoutSection(it, visible = true, order = 0) }
        return (kept + missing).mapIndexed { order, row -> row.copy(order = order) }
    }

val InsightsLayout.visibleSectionIds: List<String>
    get() = resolvedSections.filter { it.visible }.map { it.id }

/** False for a section this app does not have. */
fun InsightsLayout.isSectionVisible(id: String): Boolean = resolvedSections.firstOrNull { it.id == id }?.visible ?: false

fun InsightsLayout.reorderingSections(newOrder: List<String>): InsightsLayout {
    val remaining = resolvedSections.toMutableList()
    val output = mutableListOf<InsightsLayoutSection>()
    for (id in newOrder) {
        val index = remaining.indexOfFirst { it.id == id }
        if (index >= 0) output += remaining.removeAt(index).copy(order = output.size)
    }
    val baseOrder = output.size
    remaining.forEachIndexed { offset, row -> output += row.copy(order = baseOrder + offset) }
    return InsightsLayout(version = version, sections = output, tiles = tiles)
}

/** Resolves first, so the first switch on a layout without sections writes all of them. */
fun InsightsLayout.togglingSectionVisibility(forId: String): InsightsLayout {
    if (forId !in InsightsLayoutSectionId.known) return this
    val updated = resolvedSections.map { if (it.id == forId) it.copy(visible = !it.visible) else it }
    return InsightsLayout(version = version, sections = updated, tiles = tiles)
}
