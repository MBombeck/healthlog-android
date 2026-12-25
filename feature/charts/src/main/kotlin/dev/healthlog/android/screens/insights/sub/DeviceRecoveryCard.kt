package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSparkline
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.label
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.screens.mood.filter
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import java.time.Instant

/** The score of a maker, named after the maker and in its own scale. */
object DeviceRecoveryPresentation {
    const val courseDays = 14
    const val polarScaleMax = 6

    fun label(`for`: MeasurementSource): String? = when (`for`) {
        MeasurementSource.whoop -> localized("measurements.typeRecoveryScoreWhoop")
        MeasurementSource.oura -> localized("measurements.typeRecoveryScoreOura")
        MeasurementSource.polar -> localized("measurements.typeRecoveryScorePolar")
        else -> null
    }

    fun sleepScoreLabel(`for`: MeasurementSource): String? = when (`for`) {
        MeasurementSource.oura -> localized("measurements.typeSleepScoreOura")
        MeasurementSource.garmin -> localized("measurements.typeSleepScoreGarmin")
        MeasurementSource.withings -> localized("measurements.typeSleepScoreWithings")
        else -> null
    }

    /** The maker's name for the score of the sleep. Null leaves the name of the metric. */
    fun pageTitle(kind: MetricKind, latestSource: MeasurementSource?): String? =
        if (kind == MetricKind.sleepScore && latestSource != null) sleepScoreLabel(latestSource) else null

    fun brand(`for`: MeasurementSource): String? = when (`for`) {
        MeasurementSource.whoop -> localized("WHOOP")
        MeasurementSource.oura -> localized("Oura")
        MeasurementSource.polar -> localized("Polar")
        else -> null
    }

    /** Polar speaks in six steps, the server keeps 0 to 100. */
    fun polarStatus(stored: Double): Int = (1 + stored / 100 * (polarScaleMax - 1)).rounded().toInt()

    fun valueText(stored: Double, source: MeasurementSource): String = when (source) {
        MeasurementSource.polar -> localized("insights.deviceScores.valueOfScale %lld %lld", polarStatus(stored), polarScaleMax)
        MeasurementSource.whoop -> HLNumberFormat.percent(stored.rounded().toInt())
        else -> stored.rounded().toInt().toString()
    }

    data class Reading(val source: MeasurementSource, val label: String, val latest: Double, val latestAt: Instant, val course: List<Double>)

    /** The newest score of a maker with a name, and its last days alone: two makers never share a course. */
    fun reading(rows: List<Measurement>, now: Instant = HLClock.now()): Reading? {
        val recovery = rows.filter { it.kind == MetricKind.recoveryScore }.sortedByDescending { it.recordedAt }
        val newest = recovery.firstOrNull { label(it.source) != null } ?: return null
        val since = now.addingTimeInterval(-courseDays * 86_400.0)
        return Reading(
            source = newest.source,
            label = label(newest.source) ?: return null,
            latest = newest.value.primaryComponent,
            latestAt = newest.recordedAt,
            course = recovery.filter { it.source == newest.source && it.recordedAt >= since }.map { it.value.primaryComponent }.reversed(),
        )
    }
}

@Composable
fun DeviceRecoveryCard(reading: DeviceRecoveryPresentation.Reading) =
    HLCard(modifier = Modifier.testTag("insights.deviceRecovery.${reading.source.rawValue}").semantics(mergeDescendants = true) {}) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            Text(DeviceRecoveryPresentation.brand(reading.source) ?: reading.label, HLTextRole.cardTitle)
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                Text(DeviceRecoveryPresentation.valueText(reading.latest, reading.source), HLTextRole.tileValue, Modifier.alignByBaseline())
                Text(HLDateFormat.shortDayMonth(reading.latestAt), HLTextRole.footnote, Modifier.alignByBaseline())
            }
            if (reading.course.size >= 2) {
                HLSparkline(reading.course, Modifier.fillMaxWidth().height(64.dp).clearAndSetSemantics {})
                Text(localizedString("insights.scores.historyWindow %lld", DeviceRecoveryPresentation.courseDays), HLTextRole.footnote)
            }
        }
    }
