package dev.healthlog.android.screens.settings.sub

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HlConfirmBar
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.screens.onboarding.ServerAccessHeadersEditor
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.saveAccessHeaders
import dev.healthlog.android.util.ServerAccessHeaders
import kotlinx.coroutines.CancellationException

/** The headers a proxy in front of the server wants to see. What is typed lives in the draft of the container and is dropped when the page is left. */
@Composable
fun ServerAccessHeadersScreen(container: AppContainer, onBack: () -> Unit) {
    val draft = container.onboardingDraft
    var errorText by remember { mutableStateOf<String?>(null) }
    val stackDepth = remember { container.appRouter.morePath.size }
    DisposableEffect(Unit) {
        if (draft.settingsAccessHeaderRows == null) draft.settingsAccessHeaderRows = ServerAccessHeadersEditor.rows(from = ServerAccessHeaders.load(container.keychain))
        onDispose { if (container.appRouter.morePath.size < stackDepth) draft.settingsAccessHeaderRows = null }
    }
    val save = HLSheetAction.save {
        try {
            container.saveAccessHeaders(ServerAccessHeadersEditor.headers(from = draft.settingsAccessHeaderRows.orEmpty()))
            draft.settingsAccessHeaderRows = null
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            errorText = ServerAccessHeadersEditor.saveFailureMessage(error)
            false
        }
    }
    HLNavigationPage(onBack, title = localizedString("Access headers"), trailing = { HlConfirmBar(save, identifier = "serverAccessHeaders.save") }) {
        HLPage {
            ServerAccessHeadersEditor(
                draft.settingsAccessHeaderRows.orEmpty(),
                {
                    draft.settingsAccessHeaderRows = it
                    errorText = null
                },
            )
            errorText?.let { HLFormErrorText(it, Modifier.testTag(ServerAccessHeadersEditor.errorIdentifier)) }
        }
    }
}

// inlined: rows, loadOnce, save: above
// omitted: localRows: a preview without a container
