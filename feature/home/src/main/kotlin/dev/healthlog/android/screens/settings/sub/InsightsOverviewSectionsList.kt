package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.offset
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLReorderableRows
import dev.healthlog.android.designsystem.HLRowMetrics
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.InsightsLayoutSectionId
import dev.healthlog.android.models.isSectionVisible
import dev.healthlog.android.stores.InsightsLayoutStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized

/** The sections of the overview: which of them show, and in which order. */
@Composable
fun InsightsOverviewSectionsList(store: InsightsLayoutStore, scroll: ScrollableState) {
    val shown = store.sections.map { it.id }.filter { it !in InsightsOverviewSectionsList.webOnlySectionIDs }
    Section(header = { HLSectionHeader(localizedString("Overview sections")) }) {
        ReorderableToggles(
            shown, scroll, InsightsOverviewSectionsList::label, identifier = { "settings.insights.section.$it" },
            isOn = store.layout::isSectionVisible, onToggle = { Task { store.toggleSectionVisible(forId = it) } },
        ) { order ->
            Task { store.reorderSections(InsightsOverviewSectionsList.merge(shown = order, into = store.sections.map { it.id }, hidden = InsightsOverviewSectionsList.webOnlySectionIDs)) }
        }
    }
}

/** A list of switches whose rows can be moved. */
@Composable
internal fun ReorderableToggles(
    ids: List<String>, scroll: ScrollableState, label: (String) -> String, identifier: (String) -> String, isOn: (String) -> Boolean, onToggle: (String) -> Unit, onMove: (List<String>) -> Unit,
) = HLReorderableRows(ids, key = { it }, onMove = onMove, scroll = scroll, modifier = Modifier.fillingTheSection()) { _, id, handle ->
    Row(horizontalArrangement = Arrangement.spacedBy(HLRowMetrics.gap), verticalAlignment = Alignment.CenterVertically) {
        HLSettingsToggleRow(title = label(id), description = null, isOn = isOn(id), onChange = { onToggle(id) }, modifier = Modifier.weight(1f), accessibilityID = identifier(id))
        handle()
    }
}

/** The rows bring the insets of a section with them, so they reach to the edges of the one around them. */
private fun Modifier.fillingTheSection() = layout { measurable, constraints ->
    val side = HLLayout.cardInset.roundToPx()
    val above = (HLLayout.rowSpacing / 2).roundToPx()
    val rows = measurable.measure(constraints.offset(horizontal = side * 2))
    layout(rows.width - side * 2, rows.height - above * 2) { rows.place(-side, -above) }
}

object InsightsOverviewSectionsList {
    /** The web draws them on its overview, this app has them elsewhere: they are not offered and keep their place. */
    val webOnlySectionIDs: Set<String> = setOf(InsightsLayoutSectionId.periodReview, InsightsLayoutSectionId.ecg)

    private val labelKeys = mapOf(
        InsightsLayoutSectionId.wellnessScores to "Your health scores",
        InsightsLayoutSectionId.dailyBriefing to "Daily briefing",
        InsightsLayoutSectionId.vitals to "Vitals",
        InsightsLayoutSectionId.trends to "Trends",
        InsightsLayoutSectionId.periodReview to "Period review",
        InsightsLayoutSectionId.cycleSummary to "Cycle summary",
        InsightsLayoutSectionId.signals to "Signals of the day",
        InsightsLayoutSectionId.rhythmEvents to "Heart rhythm events",
        InsightsLayoutSectionId.healthStatus to "Health status",
        InsightsLayoutSectionId.breathing to "Breathing during sleep",
        InsightsLayoutSectionId.labsChanges to "Lab changes",
        InsightsLayoutSectionId.ecg to "ECG recordings",
    )

    fun label(id: String): String = labelKeys[id]?.let { localized(it) } ?: id

    /** [into] with its rows in the order of [shown]; the [hidden] ones stay where they are. */
    fun merge(shown: List<String>, into: List<String>, hidden: Set<String>): List<String> {
        val next = shown.iterator()
        return into.map { if (it in hidden || !next.hasNext()) it else next.next() }
    }
}

// inlined: row, binding, move, write, shownSections: in the list above
// omitted: group, InsightsOverviewColumns, windowSizeClass, settings.insights.sections.leading, settings.insights.sections.trailing: the two columns of an iPad
// inlined: HLRowTitle: title of the row
// omitted: settings_insights_sections_leading, settings_insights_sections_trailing: the two columns of an iPad
