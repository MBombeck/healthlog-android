package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLErrorState
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlConfirmBar
import dev.healthlog.android.designsystem.Label
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberAskingBack
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.repositories.HealthScoreConfigRepository
import dev.healthlog.android.screens.dashboard.HealthScorePresentation
import dev.healthlog.android.screens.settings.CenteredProgress
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.HealthScoreConfigStore

/** Which areas count in the health score. The choice is saved with the check in the bar, because it changes a number people compare over months. */
@Composable
fun SettingsHealthScoreScreen(container: AppContainer, onBack: () -> Unit) {
    val store = rememberPageStore("healthScore") { HealthScoreConfigStore(HealthScoreConfigRepository(container.api)) }
    LaunchedEffect(Unit) { if (store.config == null) store.load() }
    val save = if (store.config == null) {
        HLSheetAction.none
    } else {
        HLSheetAction.save(isEnabled = store.hasChanges && !store.isSaving) {
            store.save()
            val isSaved = store.outcome == HealthScoreConfigStore.SaveOutcome.Saved
            if (isSaved) {
                container.overview.healthScoreStore.refresh()
                container.overview.dailyDigestStore.refresh()
            }
            isSaved
        }
    }
    HLNavigationPage(
        rememberAskingBack(save, onBack), title = localizedString("Health Score"), trailing = { HlConfirmBar(save, identifier = "settings.healthScore.save", hidesUntilChanged = true) },
    ) {
        HLPage {
            when {
                store.config != null -> {
                    PillarsCard(store)
                    SaveSection(store)
                }
                store.loadFailed -> HLErrorState({ store.load() }, message = localizedString("Couldn't load which pillars count."))
                else -> CenteredProgress(Modifier.padding(vertical = HLLayout.sectionGapBefore))
            }
        }
    }
}

@Composable
private fun PillarsCard(store: HealthScoreConfigStore) = HLCard(
    localizedString("Pillars that count"), subtitle = localizedString("settings.healthScore.recommendation"),
) {
    for (pillar in store.offeredPillars) {
        key(pillar.rawValue) {
            HLSettingsToggleRow(
                localizedString(HealthScorePresentation.labelKey(`for` = pillar)), null, store.isOn(pillar), { store.toggle(pillar, isOn = it) },
                isEnabled = !store.isSaving, accessibilityID = "settings.healthScore.pillar.${pillar.rawValue}",
            )
        }
    }
    HLSourcesLink(MedicalSourceTopic.HealthScore)
}

@Composable
private fun SaveSection(store: HealthScoreConfigStore) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
    if (store.hasChanges && store.outcome == HealthScoreConfigStore.SaveOutcome.Idle) {
        Text(HealthScorePresentation.chosenCompositionExplanation, HLTextRole.note, Modifier.testTag("settings.healthScore.comparability"))
    }
    when (val outcome = store.outcome) {
        is HealthScoreConfigStore.SaveOutcome.Idle -> Unit
        is HealthScoreConfigStore.SaveOutcome.Saved -> HLBadge(
            localizedString("Saved"), Modifier.testTag("settings.healthScore.saved"), icon = "checkmark.circle.fill", tone = HLBadge.Tone.success, form = HLBadge.Form.text,
        )
        is HealthScoreConfigStore.SaveOutcome.Refused ->
            Text(HealthScorePresentation.explanation(`for` = outcome.reason), HLTextRole.note, Modifier.testTag("settings.healthScore.refused"))
        is HealthScoreConfigStore.SaveOutcome.Failed ->
            Label(outcome.message, "exclamationmark.triangle.fill", Modifier.testTag("settings.healthScore.failed"), Font.hlFootnote, HLColor.statusBad)
    }
}

// inlined: connectedBody, loadFailedState, pillarsCard, saveAction, saveSection, outcomeLine, save, ProgressView: the parts above
// inlined: scoreStore, digestStore: AppContainer.overview
