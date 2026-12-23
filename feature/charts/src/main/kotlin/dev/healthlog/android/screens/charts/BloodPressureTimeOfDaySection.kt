package dev.healthlog.android.screens.charts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.FeatureDisabledCard
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.HlContainerGap
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.ViewThatFits
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.BloodPressureTimeOfDay
import dev.healthlog.android.models.BloodPressureUnit
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.repositories.BloodPressureTimeOfDayRepository
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.isAtLeast
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.stores.partOfDayName
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.observed

/** The wording of the section and when it is there at all. */
object BloodPressureTimeOfDaySection {
    /** The blood pressure page only, and a server known to have the route. An unknown version answers no. */
    fun isAvailable(`for`: MetricKind, serverVersion: String?): Boolean =
        `for` == MetricKind.bloodPressure && serverVersion != null &&
            ServerVersionInfo(serverVersion).isAtLeast(BloodPressureTimeOfDayRepository.minimumServerVersion)

    // omitted: isAvailable with defaults: the views read the observed version

    fun name(part: BloodPressureTimeOfDay.Part): String = ChartDetailStore.partOfDayName(part)

    /** "04:00 bis 11:59", from the hours of the server, in the clock the person chose. */
    fun hours(part: BloodPressureTimeOfDay.PartSummary, defaults: UserDefaults = UserDefaults.standard): String = localized(
        "insights.bpTimeOfDay.hours %@ %@",
        HLTimeFormat.clock(minutesAfterMidnight = part.startHour * 60, defaults = defaults),
        HLTimeFormat.clock(minutesAfterMidnight = (part.endHour + 23) % 24 * 60 + 59, defaults = defaults),
    )

    fun readings(count: Int): String =
        if (count == 1) localized("insights.bpTimeOfDay.readings.one") else localized("insights.bpTimeOfDay.readings %lld", count)

    /** Null below the server's least number of readings. */
    fun pair(part: BloodPressureTimeOfDay.PartSummary, units: UnitPreferences): String? {
        val systolic = part.systolic ?: return null
        val diastolic = part.diastolic ?: return null
        return MetricValueFormatter.formatBloodPressure(systolic = systolic.toDouble(), diastolic = diastolic.toDouble(), units = units)
    }

    /** "Morgens minus abends: +6/+3 mmHg." */
    fun differenceLine(difference: BloodPressureTimeOfDay.Difference, units: UnitPreferences): String = localized(
        "insights.bpTimeOfDay.difference %@ %@ %@",
        signed(difference.systolic, units), signed(difference.diastolic, units), units.bloodPressure.unitSuffix,
    )

    /** A rise with its sign, a fall with the minus of the language, zero bare. */
    fun signed(mmHg: Int, units: UnitPreferences): String {
        val text = HLNumberFormat.decimal(if (mmHg == 0) 0.0 else units.convertBloodPressure(mmHg.toDouble()), digits(units))
        return if (mmHg > 0) "+$text" else text
    }

    private fun digits(units: UnitPreferences) = if (units.bloodPressure == BloodPressureUnit.mmHg) 0 else 1

    fun spokenValue(part: BloodPressureTimeOfDay.PartSummary, units: UnitPreferences): String {
        val systolic = part.systolic
        val diastolic = part.diastolic
        fun leg(value: Int) = HLNumberFormat.decimal(units.convertBloodPressure(value.toDouble()), digits(units))
        return listOfNotNull(
            if (systolic != null && diastolic != null) {
                localized("insights.bpTimeOfDay.a11y.mean %@ %@ %@", leg(systolic), leg(diastolic), units.bloodPressure.unitSuffix)
            } else {
                localized("insights.bpTimeOfDay.notEnough")
            },
            readings(part.readingCount),
            part.pulse?.let { localized("insights.bpTimeOfDay.pulse %lld", it) },
        ).joinToString(", ")
    }
}

/**
 * "By time of day" on the blood pressure page: the means of morning, midday and
 * evening side by side, over the window of the chart. Every number is the
 * server's, and nothing here grades them.
 */
@Composable
fun BloodPressureTimeOfDaySection(kind: MetricKind, days: Int, units: UnitPreferences, model: BloodPressureTimeOfDayModel) {
    if (!BloodPressureTimeOfDaySection.isAvailable(kind, KnownServerVersion.observed.value)) return
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(days, attempt) { model.load(days) }
    val phase = model.phase
    if (phase == BloodPressureTimeOfDayModel.Phase.Absent) return
    Column(Modifier.testTag("insights.bpTimeOfDay"), verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
        // The header keeps its 24 and 8 pt in this stack of the page's gap.
        HlContainerGap(HLLayout.cardGap) {
            HLSectionHeader(localizedString("insights.bpTimeOfDay.title"), rank = HLSectionRank.area)
            when (phase) {
                BloodPressureTimeOfDayModel.Phase.Loading -> HLCard(modifier = Modifier.testTag("insights.bpTimeOfDay.loading")) {
                    Box(Modifier.fillMaxWidth().heightIn(min = 88.dp), Alignment.Center) { ProgressView() }
                }
                is BloodPressureTimeOfDayModel.Phase.Loaded ->
                    HLCard(modifier = Modifier.alpha(if (model.isRefreshing && model.shownDays != days) 0.6f else 1f)) {
                        if (phase.summary.isEmpty) {
                            Text(localizedString("insights.bpTimeOfDay.empty"), HLTextRole.factLabel, Modifier.fillMaxWidth().testTag("insights.bpTimeOfDay.empty"))
                        } else {
                            loaded(phase.summary, units)
                        }
                    }
                is BloodPressureTimeOfDayModel.Phase.Disabled -> FeatureDisabledCard(variant = FeatureDisabledCard.Variant.inline, reason = phase.reason)
                BloodPressureTimeOfDayModel.Phase.Failed -> HLCard(modifier = Modifier.testTag("insights.bpTimeOfDay.failed")) {
                    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                        Text(localizedString("insights.bpTimeOfDay.error"), HLTextRole.factLabel)
                        HLButton(HLControlWord.retry.text, Modifier.testTag("insights.bpTimeOfDay.retry"), variant = HLButton.Variant.secondary) { attempt += 1 }
                    }
                }
                BloodPressureTimeOfDayModel.Phase.Absent -> Unit
            }
        }
    }
}

// MARK: - Loaded

@Composable
private fun loaded(summary: BloodPressureTimeOfDay, units: UnitPreferences) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
        if (LocalDynamicTypeSize.current.isAccessibilitySize) {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) { for (part in summary.parts) column(part, units, Modifier.fillMaxWidth()) }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.md)) { for (part in summary.parts) column(part, units, Modifier.weight(1f)) }
        }
        summary.morningEveningDifference?.let {
            Text(BloodPressureTimeOfDaySection.differenceLine(it, units), HLTextRole.prose, Modifier.testTag("insights.bpTimeOfDay.difference"))
        }
    }
}

@Composable
private fun column(part: BloodPressureTimeOfDay.PartSummary, units: UnitPreferences, modifier: Modifier) {
    val name = BloodPressureTimeOfDaySection.name(part.part)
    val hours = BloodPressureTimeOfDaySection.hours(part)
    val spoken = BloodPressureTimeOfDaySection.spokenValue(part, units)
    val quiet = HLTextRole.rowSubtitle.font.monospacedDigit()
    Column(
        modifier.clearAndSetSemantics {
            testTag = "insights.bpTimeOfDay.part.${part.part.rawValue}"
            contentDescription = "$name, $hours"
            stateDescription = spoken
        },
        verticalArrangement = Arrangement.spacedBy(HLSpace.xxs),
    ) {
        Text(name, HLTextRole.tileLabel)
        Text(hours, font = quiet, foregroundStyle = HLTextRole.rowSubtitle.color)
        val pair = BloodPressureTimeOfDaySection.pair(part, units)
        if (pair != null) {
            // The pair never breaks; the unit moves under it where a third of the card is too narrow for both.
            ViewThatFits(
                forms = listOf<@Composable () -> Unit>(
                    {
                        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                            pairText(pair, Modifier.alignByBaseline())
                            unitText(units, Modifier.alignByBaseline())
                        }
                    },
                    {
                        Column {
                            pairText(pair)
                            unitText(units)
                        }
                    },
                ),
            )
        } else {
            Text(localizedString("insights.bpTimeOfDay.notEnough"), HLTextRole.factLabel)
        }
        Text(BloodPressureTimeOfDaySection.readings(part.readingCount), font = quiet, foregroundStyle = HLTextRole.rowSubtitle.color)
        part.pulse?.let { Text(localizedString("insights.bpTimeOfDay.pulse %lld", it), font = quiet, foregroundStyle = HLTextRole.rowSubtitle.color) }
    }
}

@Composable
private fun pairText(pair: String, modifier: Modifier = Modifier) = Text(pair, HLTextRole.compactValue, modifier, lineLimit = 1, minimumScaleFactor = 0.7f)

@Composable
private fun unitText(units: UnitPreferences, modifier: Modifier = Modifier) = Text(units.bloodPressure.unitSuffix, HLTextRole.compactUnit, modifier)

// omitted: resolvedModel, LoadKey, body: the page keeps the model, so a covered page does not read again; the rest is one function
// inlined: section, content: the page keeps the model, so a covered page does not read again; the rest is one function
