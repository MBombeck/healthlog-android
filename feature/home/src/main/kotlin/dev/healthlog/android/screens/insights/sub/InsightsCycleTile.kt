package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.CyclePhasePalette
import dev.healthlog.android.designsystem.HLAppearance
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HlContainerGap
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.screens.cycle.CyclePhaseExplainer
import dev.healthlog.android.screens.cycle.CycleScreenModel
import dev.healthlog.android.models.cycle.CycleMaturity
import dev.healthlog.android.models.cycle.CycleVerdictDTO
import dev.healthlog.android.stores.CycleStore
import dev.healthlog.android.stores.load
import dev.healthlog.android.util.localized

/** The phase of the cycle as one row, with the way to its page. */
@Composable
fun InsightsCycleTile(store: CycleStore, isAvailable: Boolean, open: () -> Unit) {
    if (!isAvailable || store.isDisabled) return
    LaunchedEffect(Unit) { store.load() }
    val verdict = store.verdict?.verdict ?: return
    val phase = CycleScreenModel.phase(verdict) ?: return
    HlContainerGap(HLLayout.cardGap) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.cardGap)) {
            HLSectionHeader(localizedString("cycle.insights.tile.heading"), rank = HLSectionRank.area)
            HLCard(layout = HLCardLayout.rows) {
                HLRowButton(open, Modifier.testTag("insights.overview.cycleTile")) {
                    HLRow(
                        localizedString(CyclePhaseExplainer.nameKey(phase)),
                        detail = InsightsCycleTile.subtitle(verdict, stillLearning = InsightsCycleTile.isStillLearning(store)),
                    ) { HLRowGlyph("circle.fill", tint = CyclePhasePalette.tint(phase, HLAppearance.colorScheme)) }
                }
            }
        }
    }
}

object InsightsCycleTile {
    fun subtitle(verdict: CycleVerdictDTO, stillLearning: Boolean): String {
        val dayLine = verdict.dayOfCycle?.let { localized("cycle.home.center.cycleDay", it) }
        val days = verdict.daysUntilNext
        return when {
            stillLearning || days == null -> dayLine ?: localized("cycle.insights.tile.learning")
            days == 0 -> localized("cycle.insights.tile.dueToday")
            else -> localized("cycle.insights.tile.inDays", days)
        }
    }

    fun isStillLearning(store: CycleStore): Boolean = isStillLearning(
        calendarCyclesObserved = store.calendar?.profile?.cyclesObserved,
        predictionCyclesObserved = store.prediction?.cyclesObserved,
        confirmedCycleCount = store.cycles.count { !it.isPredicted },
        stillLearning = store.prediction?.stillLearning,
    )

    /** The count of the calendar, else of the prediction, else of the cycles somebody entered. */
    fun isStillLearning(calendarCyclesObserved: Int?, predictionCyclesObserved: Int?, confirmedCycleCount: Int, stillLearning: Boolean?): Boolean =
        !CycleMaturity.showsFertility(cyclesObserved = calendarCyclesObserved ?: predictionCyclesObserved ?: confirmedCycleCount, stillLearning = stillLearning)
}

// inlined: Summary, summary, card, phaseName, subtitleText: in the function
// inlined: CycleScreen: openCycle of InsightsDoors
// inlined: hlRowLink: HLRowButton
