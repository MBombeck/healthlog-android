package dev.healthlog.android.screens.mentalhealth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLAdaptiveStack
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLabel
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLUnit
import dev.healthlog.android.designsystem.HLValueSize
import dev.healthlog.android.designsystem.HLValueText
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.mentalhealth.AssessmentWording
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.stores.MentalHealthStore
import dev.healthlog.android.stores.resultPoints
import dev.healthlog.android.stores.resultTrend
import dev.healthlog.android.util.localized

internal object MentalWellbeingResult {
    enum class Block { crisis, result, chart, history, attribution }

    /** In the order of the page. Where help is comes first. */
    fun blocks(`for`: MentalHealthStore.Result, chartPoints: Int, hasHistory: Boolean): List<Block> = listOfNotNull(
        Block.crisis.takeIf { `for`.crisis != null },
        Block.result,
        // One dot is no line.
        Block.chart.takeIf { chartPoints >= 2 },
        Block.history.takeIf { hasHistory },
        Block.attribution,
    )

    /** "Mild" */
    fun bandLabel(instrument: MentalHealthInstrument, band: String): String = localized("mentalHealth.band.${instrument.rawValue}.$band")

    fun followUpHintKey(instrument: MentalHealthInstrument): String = "mentalHealth.followUpHint.${instrument.keySegment}"
}

/** What a check-in came to: where help is when it is needed, the score, what became of it. */
@Composable
fun MentalWellbeingResult(store: MentalHealthStore, onOpenHistory: (MentalHealthInstrument) -> Unit) {
    val result = store.result ?: return
    val points = MentalHealthStore.resultPoints(result, store.history)
    val hasHistory = store.history.any { it.instrument == result.instrument }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
        for (block in MentalWellbeingResult.blocks(result, points.size, hasHistory)) {
            when (block) {
                MentalWellbeingResult.Block.crisis -> result.crisis?.let { MentalHealthCrisisCard(it, Modifier.testTag("mentalHealth.crisisCard")) }
                MentalWellbeingResult.Block.result -> ResultCard(store, result)
                MentalWellbeingResult.Block.chart -> MentalHealthHistoryChart(result.instrument, points, Modifier.testTag("mentalHealth.result.chart"))
                MentalWellbeingResult.Block.history ->
                    HLButton(localizedString("mentalHealth.card.history"), Modifier.testTag("mentalHealth.result.history"), variant = HLButton.Variant.secondary) { onOpenHistory(result.instrument) }
                MentalWellbeingResult.Block.attribution -> MentalWellbeingAttribution(result.instrument)
            }
        }
    }
}

@Composable
private fun ResultCard(store: MentalHealthStore, result: MentalHealthStore.Result) = HLCard(localizedString("mentalHealth.result.title")) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
        if (!result.serverDerived) Text(localizedString("mentalHealth.result.provisionalNote"), HLTextRole.note, Modifier.testTag("mentalHealth.result.status"))
        ScoreBlock(result)
        val lines = store.resultTrend?.let(MentalHealthTrendWording::lines).orEmpty()
        if (lines.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().testTag("mentalHealth.result.trend").semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.xs)) {
                for (line in lines) Text(MentalHealthTrendWording.text(line), HLTextRole.prose)
            }
        }
        if (result.showConsiderProfessional) Text(localizedString(MentalWellbeingResult.followUpHintKey(result.instrument)), HLTextRole.prose, Modifier.fillMaxWidth())
        if (result.wording == AssessmentWording.unvalidatedTranslation) {
            Text(localizedString("mentalHealth.wording.resultUnvalidated"), HLTextRole.note, Modifier.testTag("mentalHealth.result.wordingNote"))
        }
        Text(localizedString("mentalHealth.disclaimer"), HLTextRole.note, Modifier.testTag("mentalHealth.result.disclaimer"))
    }
}

/** The number against the end of its scale, and its band. */
@Composable
private fun ScoreBlock(result: MentalHealthStore.Result) = HLAdaptiveStack { row ->
    Column(if (row == null) Modifier else with(row) { Modifier.weight(1f).align(Alignment.Top) }, Arrangement.spacedBy(HLSpace.xxs)) {
        HLCardLabel(localizedString("mentalHealth.result.totalLabel"))
        Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.xs)) {
            HLValueText(result.totalScore.toDouble(), HLUnit.Plain, Modifier.alignByBaseline().testTag("mentalHealth.result.totalScore"), size = HLValueSize.hero)
            Text(localizedString("mentalHealth.result.scoreOf %lld", result.instrument.maxScore), HLTextRole.valueUnit, Modifier.alignByBaseline().testTag("mentalHealth.result.scoreOf"))
        }
    }
    HLBadge(MentalWellbeingResult.bandLabel(result.instrument, result.severityBand), if (row == null) Modifier else with(row) { Modifier.align(Alignment.Top) })
}

// inlined: scoreBlock, resultCard, considerKey: in the card
// omitted: AssessmentHealthOfferCard: the question whether scores go to Apple Health; Health Connect has no record for one
// inlined: HLSourcesLink, mentalhealth_attribution_preface: MentalWellbeingIntro.kt, where iOS 1.7.3 has them
// omitted: mentalhealth_result_takeanother, mentalHealth.result.takeAnother: gone in iOS 1.7.3
// omitted: role footnote 0 of 1: gone in iOS 1.7.3
