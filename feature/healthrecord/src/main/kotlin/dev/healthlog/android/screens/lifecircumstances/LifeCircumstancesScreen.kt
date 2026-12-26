package dev.healthlog.android.screens.lifecircumstances

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import dev.healthlog.android.designsystem.FeatureDisabledCard
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLBlockLoading
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLDismissButton
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLIconButton
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlCardSurface
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.lifecircumstances.LifeCircumstances
import dev.healthlog.android.repositories.LifeCircumstancesRepository
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.LifeCircumstancesStore
import dev.healthlog.android.util.Task

object LifeCircumstancesScreen {
    /** The name of the switch of shift work for the AI. */
    const val shiftAISection = "SHIFT_SCHEDULE"
}

/** Smoking, alcohol, activity, work, habits, goals: one row for each, which unfolds into its questions. */
@Composable
fun LifeCircumstancesScreen(container: AppContainer, onBack: () -> Unit) {
    val store = rememberPageStore("lifeCircumstances") { LifeCircumstancesStore(LifeCircumstancesRepository(container.api)) }
    LaunchedEffect(Unit) { if (store.payload == null) store.load() }
    HLNavigationPage(onBack, Modifier.testTag("life.screen"), title = localizedString("life.title")) {
        val payload = store.payload
        when (val phase = store.phase) {
            LifeCircumstancesStore.Phase.Loading -> HLPage { HLCard { HLBlockLoading(rows = 4) } }
            is LifeCircumstancesStore.Phase.Failed -> FailedState(phase.message, store)
            is LifeCircumstancesStore.Phase.Disabled -> HLPage {
                FeatureDisabledCard(Modifier.testTag("life.disabled"), FeatureDisabledCard.Variant.hero, reason = phase.reason)
            }
            LifeCircumstancesStore.Phase.Loaded -> if (payload == null) FailedState(localizedString("life.loadError"), store) else Loaded(payload, store)
        }
    }
}

@Composable
private fun FailedState(message: String, store: LifeCircumstancesStore) = HLPage {
    val title = localizedString("life.loadError")
    HlStateFreeArea {
        HLEmptyState("wifi.exclamationmark", title, Modifier.testTag("life.loadFailed"), message = message.takeIf { it != title }) {
            HLButton(HLControlWord.retry.text, Modifier.testTag("life.retry"), systemImage = "arrow.clockwise", variant = HLButton.Variant.secondary) { Task { store.load() } }
        }
    }
}

@Composable
private fun Loaded(payload: LifeCircumstances, store: LifeCircumstancesStore) = HlPullToRefresh({ store.load() }) {
    HLPage {
        if (store.isStale) {
            Notice(localizedString("life.stale"), "life.stale") { HLIconButton("arrow.clockwise", HLControlWord.retry.text) { Task { store.load() } } }
        }
        store.notice?.let { message ->
            Notice(message, "life.notice") { HLDismissButton(label = localizedString("anamnesis.error.dismiss")) { store.clearNotice() } }
        }
        if (payload.sections.isEmpty()) {
            HLEmptyState("person.text.rectangle", localizedString("life.empty"), Modifier.testTag("life.empty"))
        } else {
            HLCard(layout = HLCardLayout.rows) {
                for (section in payload.sections) key(section.id) { LifeSectionCard(section, payload, store, canSave = !store.isStale) }
            }
        }
        if (payload.derived.screeningHints.isNotEmpty()) LifeScreeningHintsCard(payload.derived.screeningHints)
    }
}

/** One line about the page with its one action. */
@Composable
private fun Notice(text: String, identifier: String, action: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().hlCardSurface().padding(horizontal = HLSpace.md).testTag(identifier),
    Arrangement.spacedBy(HLSpace.sm),
    Alignment.Top,
) {
    Image("exclamationmark.circle", Modifier.clearAndSetSemantics {}, foregroundStyle = HLText.secondary)
    Text(text, Modifier.weight(1f), Font.hlFootnote, HLText.primary)
    action()
}

// inlined: hlRefresh: HlPullToRefresh
