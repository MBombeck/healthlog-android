package dev.healthlog.android.screens.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChartAX
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLScatterChart
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.ViewThatFits
import dev.healthlog.android.designsystem.accessibilityChartDescriptor
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.BPMedicationCorrelation
import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.models.CorrelationStrength
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.custommetrics.displayValue
import dev.healthlog.android.models.displayValue
import dev.healthlog.android.models.labs.displayValue
import dev.healthlog.android.models.unitLabel
import dev.healthlog.android.repositories.series
import dev.healthlog.android.repositories.summary
import dev.healthlog.android.screens.coach.CoachLaunch
import dev.healthlog.android.screens.mood.filter
import dev.healthlog.android.services.ai.CoachLaunchScope
import dev.healthlog.android.services.ai.CoachScopeSource
import dev.healthlog.android.util.localized

/** Two metrics the server compares day by day, the most telling pair first. Each stands on the page of one of them. */
enum class CorrelationPair(internal val title: String) {
    bpMedication("Blood pressure × medication compliance"),
    weightBp("Weight × blood pressure"),
    moodBp("Mood × blood pressure"),
    moodPulse("Mood × heart rate"),
    moodWeight("Mood × weight"),
    ;

    /** What the first answer of the coach is about: both sides. */
    val coachLaunchScope: CoachLaunchScope
        get() = when (this) {
            bpMedication -> CoachLaunchScope(CoachScopeSource.bp, listOf(CoachScopeSource.compliance))
            weightBp -> CoachLaunchScope(CoachScopeSource.weight, listOf(CoachScopeSource.bp))
            moodBp -> CoachLaunchScope(CoachScopeSource.mood, listOf(CoachScopeSource.bp))
            moodPulse -> CoachLaunchScope(CoachScopeSource.mood, listOf(CoachScopeSource.pulse))
            moodWeight -> CoachLaunchScope(CoachScopeSource.mood, listOf(CoachScopeSource.weight))
        }

    val coachSeed: String
        get() = localized(
            when (this) {
                bpMedication -> "How does my medication adherence relate to my blood pressure?"
                weightBp -> "Is there a link between my weight and my blood pressure?"
                moodBp -> "Is there a link between my mood and my blood pressure?"
                moodPulse -> "Is there a link between my mood and my heart rate?"
                moodWeight -> "Is there a link between my mood and my weight?"
            },
        )

    val coachLaunch: CoachLaunch
        get() = CoachLaunch(coachSeed, coachLaunchScope)
}

/** The comparisons a page owns. */
data class CorrelationsPanel(val digest: ComprehensiveDigest, val unitPreferences: UnitPreferences, val pairs: Set<CorrelationPair>) {
    /** One card. */
    internal data class Card(val pair: CorrelationPair, val strength: CorrelationStrength?, val n: Int, val points: List<Pair<Double, Double>>, val interpretation: String? = null)

    private val weight = { value: Double -> unitPreferences.displayValue(value, MetricKind.weight) }

    /** A cloud of fewer than five days says nothing. */
    internal val cards: List<Card>
        get() = CorrelationPair.entries.filter { it in pairs }.mapNotNull { pair ->
            when (pair) {
                CorrelationPair.bpMedication -> digest.bpMedicationCorrelation?.let { found ->
                    Card(pair, found.strength, found.n, digest.bpMedicationScatterData.orEmpty().map { it.continuityPct to it.sysBP }, bpMedicationInterpretation(found))
                }
                CorrelationPair.weightBp -> digest.weightBpCorrelation?.let { found -> Card(pair, found.strength, found.n, digest.scatterData.orEmpty().map { weight(it.weight) to it.sysBP }) }
                CorrelationPair.moodBp -> digest.moodBpCorrelation?.let { found -> Card(pair, found.strength, found.n, digest.moodBpScatterData.orEmpty().map { it.mood to it.sysBP }) }
                CorrelationPair.moodPulse -> digest.moodPulseCorrelation?.let { found -> Card(pair, found.strength, found.n, digest.moodPulseScatterData.orEmpty().map { it.mood to it.pulse }) }
                CorrelationPair.moodWeight -> digest.moodWeightCorrelation?.let { found -> Card(pair, found.strength, found.n, digest.moodWeightScatterData.orEmpty().map { it.mood to weight(it.weight) }) }
            }
        }.filter { it.points.size >= 5 }

    val hasAnyCard: Boolean
        get() = cards.isNotEmpty()

    /** What was seen, no advice and no cause. */
    private fun bpMedicationInterpretation(correlation: BPMedicationCorrelation): String = localized(
        when (correlation.strength) {
            CorrelationStrength.keine, null -> "Too little spread for a clear statement yet."
            CorrelationStrength.stark -> if (correlation.r < 0) "Days with a high intake rate were followed by markedly lower blood pressure." else "correlations.bpMedication.noDifference"
            CorrelationStrength.moderat -> if (correlation.r < 0) "Days with a high intake rate tended to be followed by lower blood pressure." else "correlations.bpMedication.noDifference"
            CorrelationStrength.schwach -> if (correlation.r < 0) "correlations.bpMedication.lowerOnIntakeDays" else "correlations.bpMedication.noDifference"
        },
    )
}

/** The cards, and under them how to read them: relationships, no causes, with the method behind them. */
@Composable
fun CorrelationsPanel(panel: CorrelationsPanel, onAskCoach: ((CoachLaunch) -> Unit)? = null) {
    val cards = panel.cards
    if (cards.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
        for (card in cards) CorrelationCard(card, panel.unitPreferences, onAskCoach)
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
private fun CorrelationCard(card: CorrelationsPanel.Card, units: UnitPreferences, onAskCoach: ((CoachLaunch) -> Unit)?) {
    val title = localizedString(card.pair.title)
    val weight = localizedString("Weight (%@)", units.unitLabel(MetricKind.weight))
    val mood = localizedString("Mood (1–5)")
    val systolic = localizedString("Systolic (mmHg)")
    val (xAxisTitle, yAxisTitle) = when (card.pair) {
        CorrelationPair.bpMedication -> localizedString("Intake rate (%)") to systolic
        CorrelationPair.weightBp -> weight to systolic
        CorrelationPair.moodBp -> mood to systolic
        CorrelationPair.moodPulse -> mood to localizedString("Pulse (bpm)")
        CorrelationPair.moodWeight -> mood to weight
    }
    val status = localizedString("correlations.chip %@ %lld", strengthLabel(card.strength), card.n)
    val xs = card.points.map { it.first }
    val ys = card.points.map { it.second }
    val descriptor = HLChartAX.multiSeries(
        title = title,
        summary = card.interpretation.orEmpty(),
        xAxisTitle = xAxisTitle,
        yAxisTitle = yAxisTitle,
        xRange = xs.min()..xs.max(),
        yRange = ys.min()..ys.max(),
        series = listOf(HLChartAX.Series(title, card.points, continuous = false)),
    )
    HLCard(title, trailing = { HLBadge(status) }) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            if (card.interpretation != null) Text(card.interpretation, HLTextRole.factLabel)
            HLScatterChart(card.points, xAxisTitle, yAxisTitle, Modifier.accessibilityChartDescriptor(descriptor))
            if (onAskCoach != null) {
                HLLinkButton(
                    localizedString("Ask the coach about this"), Modifier.testTag("insights.correlations.askCoach"), systemImage = "sparkles", alignment = HLLinkButton.Alignment.leading,
                ) { onAskCoach(card.pair.coachLaunch) }
            }
        }
    }
}
// inlined: weightAxisTitle, titleKey, tone, chartDescriptor: CorrelationCard above
// inlined: hlChartValueAxis, hlChartUnit: HLScatterChart draws both axes and their unit itself
// inlined: hlChartValueAxis, hlChartUnit: the axis of HLChartFrame
