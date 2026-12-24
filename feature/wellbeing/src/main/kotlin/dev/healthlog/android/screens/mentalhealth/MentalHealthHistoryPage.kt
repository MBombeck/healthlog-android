package dev.healthlog.android.screens.mentalhealth

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLErrorState
import dev.healthlog.android.designsystem.HLHistoryRow
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.HlSheetPresentation
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.mentalhealth.AssessmentWording
import dev.healthlog.android.models.mentalhealth.MentalHealthAssessmentDTO
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.screens.shared.HistoryLineChart
import dev.healthlog.android.stores.MentalHealthStore
import dev.healthlog.android.stores.ScorePoint
import dev.healthlog.android.util.localized
import java.time.Instant

/** Scores on their whole scale, the last one with its band. */
@Composable
internal fun MentalHealthHistoryChart(instrument: MentalHealthInstrument, points: List<ScorePoint>, modifier: Modifier = Modifier) {
    val bands = points.associate { it.id to MentalWellbeingResult.bandLabel(instrument, it.band) }
    HistoryLineChart(
        title = localizedString("mentalHealth.history.chartTitle"),
        points = points.map { HistoryLineChart.Point(it.id, it.date, it.score.toDouble()) },
        yDomain = 0.0..instrument.maxScore.toDouble(),
        xValueLabel = localizedString("mentalHealth.lastResult"),
        yValueLabel = localizedString("mentalHealth.history.totalLabel"),
        annotation = { "${it.value.toInt()} (${bands[it.id]})" },
        accessibilityDescription = { "${MentalHealthDateFormat.short(it.date)}: ${it.value.toInt()}, ${bands[it.id]}" },
        modifier = modifier,
    )
}

/** "3 Dec 2026" */
internal fun MentalHealthDateFormat.short(date: Instant): String = HLDateFormat.date(date, HLDateFormat.Style.abbreviated)

internal fun MentalHealthDateFormat.short(raw: String): String = date(raw)?.let { short(it) } ?: raw

/** What one check-in of the history says. */
internal data class MentalHealthHistoryRowContent(val date: String, val score: Int, val band: String, val detail: String?) {
    companion object {
        fun of(row: MentalHealthAssessmentDTO) = MentalHealthHistoryRowContent(
            date = MentalHealthDateFormat.short(row.takenAt),
            score = row.totalScore,
            band = MentalWellbeingResult.bandLabel(row.instrument, row.severityBand),
            detail = HLRowDetail.text(
                if (row.item9Flagged) localized("mentalHealth.history.flaggedBadge") else null,
                if (row.wording == AssessmentWording.unvalidatedTranslation) localized("mentalHealth.wording.historyUnvalidated") else null,
                if (row.isAppleHealthScoreOnly) localized("mentalHealth.history.appleHealthScoreOnly") else null,
            ),
        )
    }
}

internal object MentalHealthInstrumentHistoryPage {
    /** By the moment the check-in was taken. */
    fun newestFirst(rows: List<MentalHealthAssessmentDTO>): List<MentalHealthAssessmentDTO> =
        rows.sortedByDescending { MentalHealthDateFormat.date(it.takenAt) ?: Instant.MIN }
}

/** One questionnaire over time: the line, and under it every check-in. */
@Composable
fun MentalHealthInstrumentHistoryPage(instrument: MentalHealthInstrument, store: MentalHealthStore, onBack: () -> Unit) {
    LaunchedEffect(instrument) { store.loadDetail(instrument) }
    val rows = MentalHealthInstrumentHistoryPage.newestFirst(store.detailHistory)
    val chartTitle = localizedString("mentalHealth.history.chartTitle")
    HLNavigationPage(onBack, title = localizedString("mentalHealth.card.history")) {
        HLPage(Modifier.testTag("mentalHealth.history.page")) {
            if (rows.isEmpty() && store.isDetailLoading) {
                Box(Modifier.fillMaxWidth().heightIn(min = 180.dp), Alignment.Center) { ProgressView(Modifier.semantics { contentDescription = chartTitle }) }
            } else if (rows.isEmpty() && store.detailError != null) {
                LoadError(store, instrument)
            } else {
                if (store.isDetailLoading) {
                    ProgressView(Modifier.semantics { contentDescription = chartTitle }, controlSize = ControlSize.small)
                } else if (store.detailError != null) {
                    LoadError(store, instrument)
                }
                val points = rows.mapNotNull { row -> MentalHealthDateFormat.date(row.takenAt)?.let { ScorePoint(row.id, it, row.totalScore, row.severityBand) } }
                MentalHealthHistoryChart(instrument, points)
                HLCard(layout = HLCardLayout.rows) { for (row in rows) key(row.id) { MentalHealthDetailHistoryRow(row, store) } }
            }
        }
    }
}

@Composable
private fun LoadError(store: MentalHealthStore, instrument: MentalHealthInstrument) =
    HLErrorState(retry = { store.loadDetail(instrument) }, message = localizedString("mentalHealth.historyLoadErrorHint"))

/** A check-in that showed where help is opens it again. */
@Composable
private fun MentalHealthDetailHistoryRow(row: MentalHealthAssessmentDTO, store: MentalHealthStore) {
    var showCrisis by rememberSaveable { mutableStateOf(false) }
    val content = MentalHealthHistoryRowContent.of(row)
    val history = @Composable { HLHistoryRow(content.date, HLValueFormat.number(content.score.toDouble(), fractionDigits = 0..0), detail = content.detail, status = HLRowStatus(content.band)) }
    if (row.item9Flagged) {
        HLRowButton({ showCrisis = true }, Modifier.testTag("mentalHealth.history.resources"), label = history)
    } else {
        history()
    }
    Sheet(showCrisis, onDismiss = { showCrisis = false }) {
        HlSheetPresentation(HLSheetSize.Standard)
        HLPage { MentalHealthCrisisCard(store.crisisSet(forHistoryRow = row)) }
    }
}

// inlined: chartPoints, bandByID, bandLabel, errorState, historyRow, content: in the chart and in the page
