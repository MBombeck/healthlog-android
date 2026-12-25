package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.InsightsLayout
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.RecoveryInsightsDTO
import dev.healthlog.android.models.displayName
import dev.healthlog.android.models.shortDisplayName
import dev.healthlog.android.util.localized

/** One page of the insights: the overview, a metric, or one that shows more than a metric. It names its place in the pager and in the strip. */
sealed interface InsightsTabSelection {
    data object Overview : InsightsTabSelection

    data class Metric(val kind: MetricKind) : InsightsTabSelection

    data class Special(val page: InsightsSpecialPage) : InsightsTabSelection

    val title: String
        get() = when (this) {
            Overview -> localized("Overview")
            is Metric -> kind.displayName
            is Special -> page.title
        }

    /** The title on the pill, shorter where the name of the page is long. */
    val pillTitle: String
        get() = when {
            this == Metric(MetricKind.spo2) -> localized("insights.tabStrip.pill.spo2")
            this is Metric -> kind.shortDisplayName
            else -> title
        }

    /** The page of the variability is named after the measure it shows. */
    fun naming(hrvShownAs: MetricKind): InsightsTabSelection = if (this == Metric(MetricKind.hrv)) Metric(hrvShownAs) else this

    val tabStripPillIdentifier: String
        get() = when (this) {
            Overview -> "insights.tabStrip.pill.overview"
            is Metric -> "insights.tabStrip.pill.${kind.rawValue}"
            is Special -> "insights.tabStrip.pill.${page.name}"
        }

    companion object {
        /** The overview, what a wearable reports, then the person's own order as far as there is something to show. */
        fun ordered(
            layout: InsightsLayout,
            availableKinds: Set<MetricKind>,
            availableSpecials: Set<InsightsSpecialPage> = emptySet(),
            recoveryKinds: List<MetricKind> = emptyList(),
        ): List<InsightsTabSelection> {
            val entries = LinkedHashSet<InsightsTabSelection>()
            entries += Overview
            recoveryKinds.filter { it in InsightsCategoryGroups.recoveryKinds }.mapTo(entries, ::Metric)
            for (tile in layout.visibleTiles) {
                val kind = InsightsTabSlug.metricKind(forSlug = tile.id)
                val page = InsightsSpecialPage.page(forSlug = tile.id)
                if (kind != null) {
                    if (kind in availableKinds) entries += Metric(kind)
                } else if (page != null && page in availableSpecials) {
                    entries += Special(page)
                }
            }
            // The server keeps no place for the recordings of the heart.
            if (InsightsSpecialPage.ecg in availableSpecials) entries += Special(InsightsSpecialPage.ecg)
            return categoryContiguous(entries.toList())
        }

        /** The members of a group stand together, where the first of them stood. A swipe then goes through a whole group. */
        fun categoryContiguous(entries: List<InsightsTabSelection>): List<InsightsTabSelection> =
            entries.groupBy { InsightsCategoryGroups.category(it) ?: it }.values.flatten()
    }
}

/** The pages of what a wearable reports have no place in the layout, they are known by their kind. */
val InsightsCategoryGroups.recoveryKinds: Set<MetricKind> get() = RecoveryInsightsDTO.familyOrder.toSet()

fun InsightsCategoryGroups.category(`for`: InsightsTabSelection): InsightsMetricCategory? = when (`for`) {
    InsightsTabSelection.Overview -> null
    is InsightsTabSelection.Metric -> if (`for`.kind in recoveryKinds) InsightsMetricCategory.recovery else category(`for` = `for`.kind)
    is InsightsTabSelection.Special -> if (`for`.page == InsightsSpecialPage.ecg) InsightsMetricCategory.heart else category(forSlug = `for`.page.slug)
}

/** What the strip draws: a pill for a page, or one for a whole group that opens the list of its pages. */
sealed interface InsightsStripEntry {
    data class Page(val selection: InsightsTabSelection) : InsightsStripEntry

    data class Group(val category: InsightsMetricCategory, val members: List<InsightsTabSelection>) : InsightsStripEntry

    /** Whether the pill stands for that page. */
    fun hosts(selection: InsightsTabSelection): Boolean = when (this) {
        is Page -> this.selection == selection
        is Group -> selection in members
    }

    companion object {
        /** A group of one is a plain pill: a list with one entry helps nobody. */
        fun strip(from: List<InsightsTabSelection>): List<InsightsStripEntry> = from.groupBy { InsightsCategoryGroups.category(it) ?: it }.map { (key, members) ->
            if (key is InsightsMetricCategory && members.size > 1) Group(key, members) else Page(members.first())
        }
    }
}

// inlined: overview, flat, special, group, selection, category, InsightsStripAnchor, scrollAnchor: InsightsStripEntry.hosts tells which pill belongs to a page
// inlined: InsightsPagerPage, InsightsPagerPageID, pages, page, scrollIdentity: a selection is the page and its key, there is one page for each
