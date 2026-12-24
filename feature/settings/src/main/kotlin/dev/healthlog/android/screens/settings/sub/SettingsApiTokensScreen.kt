package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLInfoContent
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.repositories.ApiTokenRepository
import dev.healthlog.android.screens.settings.CenteredProgress
import dev.healthlog.android.screens.settings.RedLine
import dev.healthlog.android.stores.ApiTokenStore
import dev.healthlog.android.stores.AppContainer

/** The keys that reach the account from outside. Here they are seen and revoked; a new one is made in the browser. */
@Composable
fun SettingsApiTokensScreen(container: AppContainer, onBack: () -> Unit) {
    val store = rememberPageStore("apiTokens") { ApiTokenStore(ApiTokenRepository(container.api)) }
    LaunchedEffect(store) { store.load() }
    val title = localizedString("API tokens")
    val info = HLInfoContent(title, identifier = "settings.apiTokens.info.sheet", about = localizedString("settings.apiTokens.info.about"))
    HLNavigationPage(onBack, title = title, actions = HLTabHeaderActions(listOf(HLTabHeaderAction.info(info, "settings.apiTokens.info")))) {
        HLPage {
            store.error?.let { error ->
                HLCard(localizedString("Something went wrong")) { RedLine(error, Modifier.testTag("settings.apiTokens.error"), Font.hlFootnote) }
            }
            ActiveCard(store)
            if (store.inactiveTokens.isNotEmpty()) InactiveCard(store)
        }
    }
}

@Composable
private fun ActiveCard(store: ApiTokenStore) = HLCard(localizedString("Active tokens")) {
    when {
        store.isLoading && store.tokens.isEmpty() -> CenteredProgress(controlSize = ControlSize.small)
        store.activeTokens.isEmpty() -> HLEmptyNote(localizedString("No active API tokens."), Modifier.testTag("settings.apiTokens.empty"))
        else -> Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            for (entry in store.activeTokens) {
                key(entry.id) { ApiTokenRow(entry, isRevoking = entry.id in store.revoking, revokeIdentifier = "settings.apiTokens.revoke") { store.revoke(id = entry.id) } }
            }
        }
    }
}

@Composable
private fun InactiveCard(store: ApiTokenStore) = HLCard(localizedString("Revoked and expired")) {
    var showInactive by rememberSaveable { mutableStateOf(false) }
    HLRowButton({ showInactive = !showInactive }, Modifier.testTag("settings.apiTokens.toggleInactive")) {
        HLRow(localizedString(if (showInactive) "Hide" else "Show"), accessory = HLRowAccessory.Expand(showInactive))
    }
    if (showInactive) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            for (entry in store.inactiveTokens) key(entry.id) { ApiTokenRow(entry, isRevoking = false, revokeIdentifier = "settings.apiTokens.revoke.inactive") {} }
        }
    }
}

// inlined: connectedBody, activeCard, inactiveCard, info, ProgressView: the parts above
