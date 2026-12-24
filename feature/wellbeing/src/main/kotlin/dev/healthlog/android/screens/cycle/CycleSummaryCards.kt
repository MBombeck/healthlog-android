package dev.healthlog.android.screens.cycle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStatCell
import dev.healthlog.android.designsystem.HLStatGrid
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.cycle.CycleMaturity
import dev.healthlog.android.models.cycle.CyclePredictionDTO
import dev.healthlog.android.models.cycle.CycleRegularity
import dev.healthlog.android.models.cycle.CycleStatsDTO
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

internal object CyclePredictionSummary {
    sealed interface DisclaimerSource {
        data class Server(val text: String) : DisclaimerSource
        data object LocalFallback : DisclaimerSource
    }

    /** The server words the caveat; an answer without one still has one. */
    fun disclaimerSource(prediction: CyclePredictionDTO): DisclaimerSource =
        prediction.disclaimer.trimmingWhitespacesAndNewlines().let { if (it.isEmpty()) DisclaimerSource.LocalFallback else DisclaimerSource.Server(it) }

    fun showsFertility(prediction: CyclePredictionDTO, cyclesObserved: Int): Boolean = CycleMaturity.showsFertility(cyclesObserved, stillLearning = prediction.stillLearning)

    /** "10 Dec to 14 Dec", or the one day. */
    fun range(p: CyclePredictionDTO): String {
        val low = formatted(p.nextPeriodStartLow)
        val high = formatted(p.nextPeriodStartHigh)
        if (low != null && high != null && low != high) return localized("cycle.prediction.rangeFormat", low, high)
        return formatted(p.nextPeriodStart) ?: "—"
    }

    fun fertile(p: CyclePredictionDTO): String? {
        return localized("cycle.prediction.rangeFormat", formatted(p.fertileWindowStart) ?: return null, formatted(p.fertileWindowEnd) ?: return null)
    }

    fun formatted(key: String?): String? = key?.let { ProfileDay.startOfDay(forKey = it, timeZone = HLClock.zone()) }?.let { HLDateFormat.dayMonth(it) }
}

/** The next period as a span, and the fertile days once enough cycles are known. Always with what it is not. */
@Composable
internal fun CyclePredictionSummary(prediction: CyclePredictionDTO?, cyclesObserved: Int = CycleMaturity.minCyclesForFertility) {
    if (prediction == null || prediction.nextPeriodStart.isEmpty()) return
    val showsFertility = CyclePredictionSummary.showsFertility(prediction, cyclesObserved)
    HLSectionHeader(localizedString("cycle.prediction.title"), rank = HLSectionRank.area)
    HLCard {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
            HLFactGroup {
                HLFactRow(localizedString("cycle.prediction.nextPeriod"), CyclePredictionSummary.range(prediction))
                if (showsFertility) {
                    CyclePredictionSummary.fertile(prediction)?.let { HLFactRow(localizedString("cycle.prediction.fertileWindow"), it) }
                    CyclePredictionSummary.formatted(prediction.predictedOvulation)?.let { HLFactRow(localizedString("cycle.prediction.ovulation"), it) }
                }
            }
            if (prediction.stillLearning || !showsFertility) Text(localizedString("cycle.prediction.stillLearning"), HLTextRole.footnote)
            Text(
                when (val source = CyclePredictionSummary.disclaimerSource(prediction)) {
                    is CyclePredictionSummary.DisclaimerSource.Server -> source.text
                    CyclePredictionSummary.DisclaimerSource.LocalFallback -> localizedString("cycle.prediction.disclaimer.local")
                },
                HLTextRole.footnote,
                Modifier.padding(top = HLSpace.xs).testTag("cycle.prediction.disclaimer"),
            )
            HLSourcesLink(MedicalSourceTopic.Cycle)
        }
    }
}

// MARK: - Figures

internal object CycleStatsCard {
    fun cells(stats: CycleStatsDTO): List<HLStatCell> = cells(stats.avgLengthDays, stats.lengthVariabilityDays, stats.avgPeriodLengthDays)

    /** A figure the server does not know has no cell. */
    fun cells(avgLength: Int?, variability: Double?, avgPeriod: Int?): List<HLStatCell> = listOfNotNull(
        avgLength?.let { HLStatCell(localized("cycle.stats.cell.avgLength"), "$it", dayUnit(it)) },
        variability?.rounded()?.toInt()?.let { HLStatCell(localized("cycle.stats.variability"), "$it", dayUnit(it)) },
        avgPeriod?.let { HLStatCell(localized("cycle.stats.cell.avgPeriod"), "$it", dayUnit(it)) },
    )

    fun dayUnit(days: Int): String = localized(if (days == 1) "cycle.stats.cell.unit.day" else "cycle.stats.cell.unit.days")

    fun regularityLabel(regularity: CycleRegularity): String = when (regularity) {
        CycleRegularity.regular -> "cycle.stats.regularity.regular"
        CycleRegularity.irregular -> "cycle.stats.regularity.irregular"
        CycleRegularity.learning -> "cycle.stats.regularity.learning"
    }
}

/** Two cycles make the first average. */
@Composable
internal fun CycleStatsCard(stats: CycleStatsDTO?, cyclesObserved: Int) {
    if (stats == null || cyclesObserved < 2) return
    HLSectionHeader(localizedString("cycle.stats.title"), rank = HLSectionRank.area)
    HLCard {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
            val cells = CycleStatsCard.cells(stats)
            if (cells.isNotEmpty()) HLStatGrid(cells)
            HLFactRow(localizedString("cycle.stats.regularity"), localizedString(CycleStatsCard.regularityLabel(stats.regularityValue ?: CycleRegularity.learning)))
        }
    }
}

// MARK: - Instead of the ring, instead of the page

@Composable
internal fun CycleLearningCard() = MessageCard("cycle.learning.title", "cycle.learning.body")

/** No word of the server that could still be true. */
@Composable
internal fun CycleNoVerdictCard() = MessageCard("cycle.verdict.unavailable.title", "cycle.verdict.unavailable.body", Modifier.testTag("cycle.home.verdictUnavailable"))

@Composable
internal fun CycleTrackingOffCard() = MessageCard("cycle.unavailable.title", "cycle.unavailable.body")

@Composable
private fun MessageCard(title: String, body: String, modifier: Modifier = Modifier) = HLCard(localizedString(title), modifier) { Text(localizedString(body), HLTextRole.emptyMessage) }

// MARK: - Legend

/** Each mark of the calendar as it is drawn there. In three columns the words would break. */
@Composable
internal fun CycleCalendarLegend(suppressFertility: Boolean = false) {
    val entries = listOf(
        CycleMarkerSwatch.Kind.periodLogged to "cycle.legend.period",
        CycleMarkerSwatch.Kind.predictedPeriod to "cycle.legend.predictedPeriod",
        CycleMarkerSwatch.Kind.fertile to "cycle.legend.fertile",
        CycleMarkerSwatch.Kind.ovulation to "cycle.legend.ovulation",
        CycleMarkerSwatch.Kind.symptoms to "cycle.legend.symptoms",
        CycleMarkerSwatch.Kind.intercourse to "cycle.legend.intercourse",
        CycleMarkerSwatch.Kind.otherEntries to "cycle.legend.otherEntries",
        CycleMarkerSwatch.Kind.today to "cycle.legend.today",
    ).filter { (kind, _) -> !suppressFertility || kind != CycleMarkerSwatch.Kind.fertile && kind != CycleMarkerSwatch.Kind.ovulation }
    Column(Modifier.fillMaxWidth().padding(top = HLSpace.xs).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.sm)) {
        for (row in entries.chunked(legendColumns)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
                for ((kind, key) in row) {
                    Row(Modifier.weight(1f), Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically) {
                        CycleMarkerSwatch(kind, Modifier.size(16.dp))
                        Text(localizedString(key), HLTextRole.chartAxis)
                    }
                }
                repeat(legendColumns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private const val legendColumns = 2

// omitted: today: nothing in the card reads it
// inlined: disclaimerCaption, legendItem, columnCount: in the cards
// inlined: role emptyMessage 1 of 3: MessageCard is all three cards
