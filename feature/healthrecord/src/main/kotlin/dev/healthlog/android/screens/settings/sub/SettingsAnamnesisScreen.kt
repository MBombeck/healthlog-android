package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDismissButton
import dev.healthlog.android.designsystem.HLErrorState
import dev.healthlog.android.designsystem.HLInfoContent
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.AnamnesisCopy
import dev.healthlog.android.models.AnamnesisFactKind
import dev.healthlog.android.repositories.AnamnesisRepository
import dev.healthlog.android.stores.AnamnesisFactsStore
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.localized

object SettingsAnamnesisScreen {
    /** The one place that says where the answers are kept and what "not answered" means. */
    val info: HLInfoContent
        get() = HLInfoContent(
            title = localized(AnamnesisCopy.title),
            identifier = "anamnesis.info.sheet",
            about = localized(AnamnesisCopy.footer),
            sections = listOf(HLInfoContent.Section(localized(AnamnesisCopy.neverRecorded), listOf(localized(AnamnesisCopy.neverRecordedHint)))),
        )
}

/** Smoking, alcohol, shift work: three answers, each with the time it held. */
@Composable
fun SettingsAnamnesisScreen(container: AppContainer, onBack: () -> Unit) {
    val store = rememberPageStore("anamnesis") { AnamnesisFactsStore(AnamnesisRepository(container.api)) }
    LaunchedEffect(Unit) { if (!store.didLoad) store.load() }
    HLNavigationPage(
        onBack,
        Modifier.testTag("anamnesis.screen"),
        title = localizedString("anamnesis.title"),
        actions = HLTabHeaderActions(HLTabHeaderAction.info(SettingsAnamnesisScreen.info, identifier = "anamnesis.info")),
    ) {
        when {
            !store.didLoad -> LoadingPage()
            store.loadFailed && store.isEmpty -> HLPage {
                HlStateFreeArea { HLErrorState({ store.load() }, Modifier.testTag("anamnesis.loadFailed"), localizedString("anamnesis.loadFailed")) }
            }
            else -> HLPage {
                store.writeError?.let { WriteErrorBanner(it) { store.clearWriteError() } }
                for (kind in AnamnesisFactKind.entries) key(kind) { AnamnesisFactCard(kind, store) }
            }
        }
    }
}

/** `ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)` */
@Composable
internal fun LoadingPage() = Box(Modifier.fillMaxSize(), Alignment.Center) { ProgressView() }

/** What went wrong with the last write, by name. */
@Composable
private fun WriteErrorBanner(message: String, dismiss: () -> Unit) = HLCard(modifier = Modifier.testTag("anamnesis.writeError")) {
    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.Top) {
        Image("exclamationmark.triangle.fill", foregroundStyle = HLColor.statusBad)
        Text(message, Modifier.weight(1f), Font.hlFootnote, HLText.primary)
        HLDismissButton(label = localizedString("anamnesis.error.dismiss"), action = dismiss)
    }
}
// inlined: loadFailedState: the page
// inlined: anamnesis_footer, anamnesis_state_neverrecorded, anamnesis_state_neverrecorded_hint: the keys stand in AnamnesisCopy
