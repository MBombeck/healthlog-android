package dev.healthlog.android.screens.cycle

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Capsule
import dev.healthlog.android.designsystem.CyclePhasePalette
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAppearance
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.SystemColor
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.cycle.CycleCustomSymptomDTO
import dev.healthlog.android.models.cycle.CycleInsightDisplay
import dev.healthlog.android.models.cycle.CycleInsightsDTO
import dev.healthlog.android.models.cycle.CyclePhaseMetricRow
import dev.healthlog.android.models.cycle.CyclePhaseValue
import dev.healthlog.android.models.cycle.CycleSymptomPhasePattern
import dev.healthlog.android.models.displayDelta
import dev.healthlog.android.models.displayValue
import dev.healthlog.android.models.transform
import dev.healthlog.android.stores.CycleStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import java.util.Locale

/** What the server found in the cycles: values and symptoms by phase. While it found nothing there is no card. */
@Composable
internal fun CycleInsightsSection(store: CycleStore, units: UnitPreferences) {
    LaunchedEffect(Unit) {
        store.loadCustomSymptoms()
        store.loadInsights()
    }
    val insights = store.insights
    if (store.isLoadingInsights && insights == null) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterHorizontally) {
            ProgressView()
            Text(localizedString("cycle.insights.loading"), font = Font.hlBody, foregroundStyle = SystemColor.secondaryLabel)
        }
    } else if (store.insightsError != null) {
        HLSectionHeader(localizedString("cycle.insights.title"), rank = HLSectionRank.area)
        HLCard {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
                Text(localizedString("cycle.insights.error"), HLTextRole.emptyMessage)
                HLButton(HLControlWord.retry.text, variant = HLButton.Variant.secondary) { Task { store.loadInsights(force = true) } }
            }
        }
    } else if (insights != null && !insights.isLearning) {
        CycleInsightsSection.standaloneHeadline(insights)?.let { CycleInsightHeadlineCard(it, units) }
        if (insights.rows.isNotEmpty()) CyclePhaseVitalRows(insights.rows, units)
        if (insights.symptomPatterns.isNotEmpty()) CycleSymptomPatternCard(insights.symptomPatterns, store.customSymptoms)
    }
}

internal object CycleInsightsSection {
    /** The most notable one, unless it stands in the rows anyway. */
    fun standaloneHeadline(insights: CycleInsightsDTO): CyclePhaseMetricRow? = insights.headline?.takeIf { headline -> insights.rows.none { it.id == headline.id } }
}

@Composable
private fun CycleInsightHeadlineCard(row: CyclePhaseMetricRow, units: UnitPreferences) {
    HLSectionHeader(localizedString("cycle.insights.headline.title"), rank = HLSectionRank.area)
    HLCard {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.sm)) {
            HLRowTitle(CycleInsightFormatting.metricLabel(row.metricKey))
            Text(CycleInsightFormatting.comparison(row, units), font = Font.hlSubhead, foregroundStyle = HLText.secondary)
            Text(CycleInsightFormatting.evidence(row), HLTextRole.footnote)
        }
    }
}

@Composable
private fun CyclePhaseVitalRows(rows: List<CyclePhaseMetricRow>, units: UnitPreferences) {
    HLSectionHeader(localizedString("cycle.insights.vitals.title"), rank = HLSectionRank.area)
    HLCard(layout = HLCardLayout.rows) {
        for (row in rows) {
            key(row.id) { HLRow(CycleInsightFormatting.metricLabel(row.metricKey), detail = CycleInsightFormatting.rowDetail(row, units), value = CycleInsightFormatting.delta(row, units)) }
        }
    }
}

/** Each symptom with a bar that says in which phases it came. */
@Composable
private fun CycleSymptomPatternCard(patterns: List<CycleSymptomPhasePattern>, customSymptoms: List<CycleCustomSymptomDTO>) {
    val scheme = HLAppearance.colorScheme
    val distribution = localizedString("cycle.insights.symptoms.distribution")
    HLSectionHeader(localizedString("cycle.insights.symptoms.title"), rank = HLSectionRank.area)
    HLCard {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.rowSpacing)) {
            for (pattern in patterns) {
                key(pattern.id) {
                    val spoken = CycleInsightFormatting.distribution(pattern)
                    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
                            Text(CycleInsightFormatting.symptomLabel(pattern.symptomKey, customSymptoms), Modifier.weight(1f).alignByBaseline(), Font.hlSubhead)
                            Text(CycleInsightFormatting.topPhaseLabel(pattern), HLTextRole.rowStatus, Modifier.alignByBaseline())
                        }
                        Row(
                            Modifier.fillMaxWidth().height(10.dp).clip(Capsule).semantics {
                                contentDescription = distribution
                                stateDescription = spoken
                            },
                            Arrangement.spacedBy(HLSpace.hair),
                        ) {
                            for (phase in CyclePhaseValue.entries) {
                                val count = pattern.counts[phase]
                                if (count > 0) Spacer(Modifier.weight(count.toFloat()).fillMaxHeight().background(CyclePhasePalette.tint(CycleScreenModel.palettephase(phase), scheme)))
                            }
                        }
                    }
                }
            }
        }
    }
}

internal object CycleInsightFormatting {
    /** A name this app does not know is spelled out from its key. */
    fun metricLabel(key: String): String {
        val name = "cycle.insights.metric.$key"
        val value = localized(name)
        if (value != name) return value
        return key.replace(Regex("([a-z])([A-Z])"), "$1 $2").split(' ').joinToString(" ") { word -> word.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) } }
    }

    fun comparison(row: CyclePhaseMetricRow, units: UnitPreferences): String = localized(
        "cycle.insights.comparison",
        formatted(row.lutealAvg, row.displayValue, units, isDelta = false),
        formatted(row.follicularAvg, row.displayValue, units, isDelta = false),
    )

    fun rowDetail(row: CyclePhaseMetricRow, units: UnitPreferences): String? = HLRowDetail.text(comparison(row, units), evidence(row))

    fun delta(row: CyclePhaseMetricRow, units: UnitPreferences): String = formatted(row.delta, row.displayValue, units, isDelta = true, signed = true)

    /** What follows the units of the account. */
    fun kind(`for`: CycleInsightDisplay): MetricKind? = when (`for`) {
        CycleInsightDisplay.kilograms -> MetricKind.weight
        CycleInsightDisplay.celsius -> MetricKind.bodyTemperature
        CycleInsightDisplay.glucose -> MetricKind.glucose
        else -> null
    }

    /** The days the comparison rests on. */
    fun evidence(row: CyclePhaseMetricRow): String = localized("cycle.insights.evidence", row.lutealDays, row.follicularDays)

    fun formatted(value: Double, display: CycleInsightDisplay, units: UnitPreferences, isDelta: Boolean, signed: Boolean = false): String {
        fun text(number: Double) = if (signed) HLValueFormat.signedNumber(number, fractionDigits = 1..1) else HLValueFormat.number(number, fractionDigits = 1..1)
        // A difference changes by the factor alone: a degree more is no degree over freezing.
        val kind = kind(display)
        val suffix = kind?.let { units.transform(it) }?.takeIf { it.rescales }?.suffix
        if (kind != null && suffix != null) return "${text(if (isDelta) units.displayDelta(value, kind) else units.displayValue(value, kind))} $suffix"
        val number = text(value)
        return when (display) {
            CycleInsightDisplay.hours -> localized("cycle.insights.unit.hours", number)
            CycleInsightDisplay.steps -> localized("cycle.insights.unit.steps", number)
            CycleInsightDisplay.bpm -> localized("cycle.insights.unit.bpm", number)
            CycleInsightDisplay.milliseconds -> localized("cycle.insights.unit.ms", number)
            CycleInsightDisplay.kilograms -> localized("cycle.insights.unit.kg", number)
            CycleInsightDisplay.celsius -> localized("cycle.insights.unit.celsius", number)
            CycleInsightDisplay.glucose -> localized("cycle.insights.unit.glucose", number)
            CycleInsightDisplay.mood, CycleInsightDisplay.unknown -> number
        }
    }

    fun symptomLabel(key: String, customSymptoms: List<CycleCustomSymptomDTO>): String {
        CycleSymptomCatalog.labelsByKey[key]?.let { return localized(it) }
        if (!key.startsWith("custom:")) return localized("cycle.insights.symptoms.unknownFallback")
        return customSymptoms.firstOrNull { it.key == key }?.displayLabel ?: localized("cycle.insights.symptoms.customFallback")
    }

    fun topPhaseLabel(pattern: CycleSymptomPhasePattern): String =
        pattern.topPhaseValue?.let { localized("cycle.insights.symptoms.topPhase", phaseLabel(it), pattern.topShare * 100) } ?: localized("cycle.insights.phase.unknown")

    fun distribution(pattern: CycleSymptomPhasePattern): String = CyclePhaseValue.entries.joinToString(", ") { "${phaseLabel(it)}: ${pattern.counts[it]}" }

    private fun phaseLabel(phase: CyclePhaseValue): String = localized(CyclePhaseExplainer.nameKey(CycleScreenModel.palettephase(phase)))
}

// inlined: symptomLabel, topPhaseLabel, distributionValue, phaseLabel, palette: CycleInsightFormatting
// inlined: hlContainerGap: the cards stand in the page itself, whose gap it is
// inlined: HLLayout.cardGap 0 of 2: the cards stand on the page itself, which has this gap
