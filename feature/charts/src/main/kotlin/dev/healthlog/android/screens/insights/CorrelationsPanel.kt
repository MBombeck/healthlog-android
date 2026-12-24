package dev.healthlog.android.screens.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChartAX
import dev.healthlog.android.designsystem.HLScatterChart
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.ViewThatFits
import dev.healthlog.android.designsystem.accessibilityChartDescriptor
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.models.CorrelationStrength
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.displayValue
import dev.healthlog.android.models.unitLabel

/** Two metrics the server compares day by day. Each pair stands on the page of one of them. */
enum class CorrelationPair {
    /** On the page of the blood pressure. */
    weightBp,
    // omitted: bpMedication, moodBp, moodPulse, moodWeight, bpMedicationInterpretation: on the pages of the medications, the mood, the pulse and the weight
    // omitted: coachLaunchScope, coachSeed, onAskCoach: the coach, with its package
}

/** The comparisons a page owns. */
data class CorrelationsPanel(val digest: ComprehensiveDigest, val unitPreferences: UnitPreferences, val pairs: Set<CorrelationPair>) {
    /** A cloud of fewer than five days says nothing. */
    val hasAnyCard: Boolean
        get() = CorrelationPair.weightBp in pairs && digest.weightBpCorrelation != null && digest.scatterData.orEmpty().size >= 5
}

/** The cards, and under them how to read them: relationships, no causes, with the method behind them. */
@Composable
fun CorrelationsPanel(panel: CorrelationsPanel) {
    if (!panel.hasAnyCard) return
    val units = panel.unitPreferences
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
        val correlation = panel.digest.weightBpCorrelation
        val scatter = panel.digest.scatterData
        if (CorrelationPair.weightBp in panel.pairs && correlation != null && scatter != null) {
            CorrelationCard(
                title = localizedString("Weight × blood pressure"),
                strength = strengthLabel(correlation.strength),
                n = correlation.n,
                xAxisTitle = localizedString("Weight (%@)", units.unitLabel(MetricKind.weight)),
                yAxisTitle = localizedString("Systolic (mmHg)"),
                points = scatter.map { units.displayValue(it.weight, MetricKind.weight) to it.sysBP },
            )
        }
        ViewThatFits(
            forms = listOf<@Composable () -> Unit>(
                {
                    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.md), verticalAlignment = Alignment.CenterVertically) {
                        disclaimer()
                        HLSourcesLink(MedicalSourceTopic.Correlations)
                    }
                },
                {
                    Column {
                        disclaimer()
                        HLSourcesLink(MedicalSourceTopic.Correlations)
                    }
                },
            ),
        )
    }
}

@Composable
private fun disclaimer() = Text(localizedString("correlations.disclaimer"), HLTextRole.footnote, Modifier.testTag("insights.correlations.disclaimer"))

@Composable
private fun strengthLabel(strength: CorrelationStrength?): String = when (strength) {
    CorrelationStrength.stark -> localizedString("Strong")
    CorrelationStrength.moderat -> localizedString("Moderate")
    CorrelationStrength.schwach -> localizedString("Weak")
    CorrelationStrength.keine, null -> localizedString("correlations.strength.none")
}

/** The pair in the head, its strength with the days it rests on, and the cloud. */
@Composable
private fun CorrelationCard(title: String, strength: String, n: Int, xAxisTitle: String, yAxisTitle: String, points: List<Pair<Double, Double>>) {
    val status = localizedString("correlations.chip %@ %lld", strength, n)
    val xs = points.map { it.first }
    val ys = points.map { it.second }
    val descriptor = HLChartAX.multiSeries(
        title = title,
        summary = "",
        xAxisTitle = xAxisTitle,
        yAxisTitle = yAxisTitle,
        xRange = xs.min()..xs.max(),
        yRange = ys.min()..ys.max(),
        series = listOf(HLChartAX.Series(title, points, continuous = false)),
    )
    HLCard(title, trailing = { HLBadge(status) }) {
        HLScatterChart(points, xAxisTitle, yAxisTitle, Modifier.accessibilityChartDescriptor(descriptor))
    }
}
// omitted: titleKey, tone, interpretation, chartDescriptor: rules for five pairs; this page shows one, which has no sentence of its own
// inlined: weightAxisTitle: the call above names the axis
// omitted: t_blood_pressure_medication_compliance_bb1c, t_intake_rate_805b, t_mood_blood_pressure_185d, t_mood_1_5_e953: the pairs of the other pages
// omitted: t_mood_heart_rate_2666, t_pulse_bpm_43d6, t_mood_weight_3457: the pairs of the other pages
// omitted: t_ask_the_coach_about_this_d0c7, insights.correlations.askCoach: the coach, with its package
// omitted: HLLinkButton: the question to the coach, with its package
// inlined: hlChartValueAxis, hlChartUnit: HLScatterChart draws both axes and their unit itself
// omitted: HLSpace.sm 0 of 1, role factLabel 0 of 1: above the sentence, which this pair does not have
