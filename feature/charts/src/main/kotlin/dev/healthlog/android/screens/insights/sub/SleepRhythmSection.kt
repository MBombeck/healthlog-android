package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.AverageSleepDTO
import dev.healthlog.android.models.ChronotypeDTO
import dev.healthlog.android.models.SleepDebtDTO
import dev.healthlog.android.models.SleepRhythmDTO
import dev.healthlog.android.screens.insights.SleepDurationFormat
import dev.healthlog.android.stores.SourcePriorityRow
import dev.healthlog.android.util.localized

/** The sleep debt, the mean night and the chronotype. While none is ready, one line says how far the first one is. */
@Composable
fun SleepRhythmSection(rhythm: SleepRhythmDTO) {
    val debt = rhythm.sleepDebt?.takeIf { it.state == SleepDebtDTO.State.ready }
    val average = rhythm.averagePerNight?.takeIf { it.state == AverageSleepDTO.State.ready }
    val chronotype = rhythm.chronotype?.takeIf { it.state == ChronotypeDTO.State.ready }
    val anyReady = debt != null || average != null || chronotype != null
    val learningLine = SleepRhythmSection.learningLine(rhythm)
    if (!anyReady && learningLine == null) return
    HLSectionHeader(localizedString("sleep.rhythm.section"), rank = HLSectionRank.area)
    Column(verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
        if (anyReady) {
            if (debt != null) SleepDebtCard(debt)
            if (average != null) AverageSleepCard(average)
            if (chronotype != null) ChronotypeCard(chronotype, citesSources = debt == null)
        } else if (learningLine != null) {
            HLCard(modifier = Modifier.testTag("sleep.rhythm.learning")) { HLEmptyNote(learningLine) }
        }
    }
}

object SleepRhythmSection {
    fun learningLine(rhythm: SleepRhythmDTO): String? {
        rhythm.sleepDebt?.takeIf { it.state == SleepDebtDTO.State.partial }?.let { return localized("sleep.debt.learning %lld %lld", it.nightsCounted, it.nightsUntilReady) }
        rhythm.averagePerNight?.takeIf { it.state == AverageSleepDTO.State.partial }
            ?.let { return localized("sleep.average.learning %lld %lld", it.nightsCounted, it.nightsUntilReady) }
        return rhythm.chronotype?.takeIf { it.state == ChronotypeDTO.State.learning }
            ?.let { localized("sleep.chronotype.learning %lld %lld", it.freeNightsCounted, it.freeNightsCounted + it.freeNightsUntilReady) }
    }
    // inlined: readyDebt, readyAverage, readyChronotype: SleepRhythmSection above
}

object SleepDebtCard {
    /** A debt a device reckons names the device, not a number of nights. */
    fun caption(debt: SleepDebtDTO): String {
        debt.deviceSource?.let { return SourcePriorityRow.localizedLabel(forSource = it) }
        return if (debt.isCaughtUp) localized("sleep.debt.clearCaption %lld", debt.windowNights) else localized("sleep.debt.caption %lld", debt.windowNights)
    }
}

@Composable
private fun RhythmCard(title: String, content: @Composable () -> Unit) = HLCard {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
        Text(title, HLTextRole.rowSubtitle)
        content()
    }
}

@Composable
fun SleepDebtCard(debt: SleepDebtDTO) = RhythmCard(localizedString("sleep.debt.title")) {
    Text(
        if (debt.isCaughtUp) localizedString("sleep.debt.clearValue") else localizedString("sleep.debt.value %@", SleepDurationFormat.hoursMinutes(debt.debtMinutes)),
        HLTextRole.compactValue,
    )
    Text(SleepDebtCard.caption(debt), HLTextRole.rowSubtitle)
    HLSourcesLink(MedicalSourceTopic.SleepRhythm)
}

@Composable
private fun AverageSleepCard(average: AverageSleepDTO) = RhythmCard(localizedString("sleep.average.title")) {
    Text(SleepDurationFormat.hoursMinutes(average.averageMinutes), HLTextRole.compactValue)
    Text(localizedString("sleep.average.caption %lld", average.nightsCounted), HLTextRole.rowSubtitle)
}

@Composable
private fun ChronotypeCard(chronotype: ChronotypeDTO, citesSources: Boolean) = RhythmCard(localizedString("sleep.chronotype.title")) {
    chronotype.band?.let { Text(localizedString(it.displayKey), HLTextRole.compactValue) }
    chronotype.msfMinutes?.let { Text(localizedString("sleep.chronotype.midpointHeadline %@", SleepDurationFormat.clockTime(it)), HLTextRole.rowSubtitle) }
    chronotype.socialJetlagMinutes?.let { detailRow(localizedString("sleep.chronotype.socialJetlagValue %@", SleepDurationFormat.hoursMinutes(it))) }
    chronotype.msfScMinutes?.let { detailRow(localizedString("sleep.chronotype.msfScValue %@", SleepDurationFormat.clockTime(it))) }
    if (citesSources) HLSourcesLink(MedicalSourceTopic.SleepRhythm)
}

@Composable
private fun detailRow(value: String) = Text(value, Modifier.padding(top = HLSpace.xxs), Font.hlFootnote.monospacedDigit(), HLText.primary)

// inlined: HLSpace.xs 1 of 3, role rowSubtitle 4 of 6: RhythmCard has the title of all three
