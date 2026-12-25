package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLBlockFailure
import dev.healthlog.android.designsystem.HLBlockLoading
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStepperHeader
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.IntradayPulseDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.repositories.series
import dev.healthlog.android.screens.insights.IntradayPulseMath
import dev.healthlog.android.stores.IntradayPulseStore
import dev.healthlog.android.stores.load
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import java.time.ZoneId

/** The curve of one day on the page of the pulse, day by day. */
@Composable
fun IntradayPulseBlock(store: IntradayPulseStore, zone: ZoneId, units: UnitPreferences) {
    val identifier = "insights.metric.pulse.intraday"
    if (!store.hasContent && !store.isPinnedToPastDay && !store.loadFailed) {
        // An answered day without a reading is no card. Before the answer the place is kept quietly.
        if (!store.hasSettledOnce) IntradayLoading("$identifier.loading")
        return
    }
    HLCard(localizedString("insights.intraday.title"), Modifier.testTag(identifier)) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            IntradayNavigator(
                IntradayPulseBlock.dayLabel(store.isOnToday(zone), store.visibleDateKey(zone)), canGoNext = !store.isOnToday(zone), identifier,
                previous = { Task { store.goToPreviousDay(zone) } },
                next = { Task { store.goToNextDay(zone) } },
            )
            val day = store.dayOnScreen(zone)
            if (day != null) IntradayCaption(day, "$identifier.coverage")
            when {
                day?.hasContent == true -> IntradayPulseChartView(day, units)
                store.isLoading -> HLBlockLoading(HLChartStyle.heightRegular)
                store.loadFailed -> HLBlockFailure(message = localizedString("insights.intraday.loadFailed"), retryIdentifier = "$identifier.retry") { store.load(zone) }
                else -> HLEmptyNote(localizedString("insights.intraday.empty"), Modifier.testTag("$identifier.empty"))
            }
            HLSourcesLink(MedicalSourceTopic.HealthStatus)
        }
    }
}

@Composable
internal fun IntradayLoading(identifier: String) =
    Box(Modifier.fillMaxWidth().padding(vertical = HLLayout.cardInset).testTag(identifier), Alignment.Center) { ProgressView() }

@Composable
internal fun IntradayNavigator(title: String, canGoNext: Boolean, identifier: String, previous: () -> Unit, next: () -> Unit) = HLStepperHeader(
    title,
    previousLabel = localizedString("insights.intraday.previousDay"),
    nextLabel = localizedString("insights.intraday.nextDay"),
    canGoNext = canGoNext,
    identifier = identifier,
    previous = previous,
    next = next,
)

/** The most telling true sentence about the day: the tense part of it, that only hours are left, or how much it rests on. */
@Composable
internal fun IntradayCaption(day: IntradayPulseDTO, coverageIdentifier: String) {
    val tension = day.tension?.part?.let(IntradayPulseBlock::tensionKey)
    val coverage = IntradayPulseMath.coverage(day.series, day.bucketMinutes)
    when {
        tension != null -> Text(localizedString(tension), HLTextRole.rowSubtitle)
        day.grain == IntradayPulseDTO.Resolution.hourly -> Text(localizedString("insights.intraday.hourlyNote"), HLTextRole.rowSubtitle)
        coverage != null -> Text(
            if (coverage.readingCount == 1) {
                localizedString("insights.intraday.coverage.one %lld", coverage.hours)
            } else {
                localizedString("insights.intraday.coverage.many %lld %lld", coverage.readingCount, coverage.hours)
            },
            HLTextRole.footnote, Modifier.testTag(coverageIdentifier),
        )
    }
}

object IntradayPulseBlock {
    fun isAvailable(`for`: MetricKind): Boolean = `for` == MetricKind.pulse

    fun tensionKey(part: IntradayPulseDTO.PartOfDay): String? = when (part) {
        IntradayPulseDTO.PartOfDay.morning -> "insights.intraday.tension.morning"
        IntradayPulseDTO.PartOfDay.afternoon -> "insights.intraday.tension.afternoon"
        IntradayPulseDTO.PartOfDay.evening -> "insights.intraday.tension.evening"
        IntradayPulseDTO.PartOfDay.night -> "insights.intraday.tension.night"
        IntradayPulseDTO.PartOfDay.unknown -> null
    }

    /** "Heute", or the short date of the day somebody stepped to. */
    fun dayLabel(isOnToday: Boolean, key: String): String =
        if (isOnToday) localized("insights.intraday.today") else CalendarDate.localDay(key)?.let { HLDateFormat.dayMonth(it) } ?: key
}
// inlined: navigator, caption, captionText, content, card, zone, keyParser, isOnToday: the composables above, shared with IntradayVitalBlock
// inlined: insights.metric.pulse.intraday.loading, insights.metric.pulse.intraday.coverage, insights.metric.pulse.intraday.empty: "$identifier.loading" and the like, the block of a vital sign shares them
// inlined: HLLayout.cardInset 0 of 1, role rowSubtitle 1 of 2, role footnote 0 of 1: both blocks share the caption
