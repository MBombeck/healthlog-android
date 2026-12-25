package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import dev.healthlog.android.designsystem.HLBlockFailure
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.repositories.SleepInsightsRepository
import dev.healthlog.android.stores.SleepInsightsStore
import dev.healthlog.android.stores.load

/** The rhythm of the sleep and its stages, on the page of the sleep. */
@Composable
fun SleepInsightsBlock(store: SleepInsightsStore, repo: SleepInsightsRepository?, rangeDays: Int = SleepStageCompositionCard.maxNights, onSleepDebtDevice: (String?) -> Unit = {}) {
    LaunchedEffect(repo) { store.load(repo) }
    val device = store.rhythm?.sleepDebt?.deviceSource
    LaunchedEffect(device) { onSleepDebtDevice(device) }
    val rhythm = store.rhythm
    val breakdown = store.breakdown
    if (rhythm == null && breakdown == null && !store.loadFailed) return
    Column(verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
        if (rhythm != null) SleepRhythmSection(rhythm)
        if (breakdown != null) SleepStageCompositionCard(breakdown, rangeDays)
        if (store.loadFailed) HLCard { HLBlockFailure(message = localizedString("sleep.rhythm.error")) { store.load(repo, force = true) } }
    }
}
