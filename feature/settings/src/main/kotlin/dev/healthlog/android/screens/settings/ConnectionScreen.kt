package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStatusPill
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.relativeTime
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.ConnectionHealth
import dev.healthlog.android.models.ConnectionKeyExpiry
import dev.healthlog.android.models.ConnectionProvider
import dev.healthlog.android.models.ConnectionStage
import dev.healthlog.android.models.ConnectionTestResult
import dev.healthlog.android.models.User
import dev.healthlog.android.models.UserProfile
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.ConnectionStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

object ConnectionScreen {
    /** What a person signs in with: the user name, else the address. Not the display name, two accounts can share it. */
    fun accountName(profile: UserProfile?, user: User?): String? =
        listOf(profile?.username, user?.username, profile?.email, user?.email).firstNotNullOfOrNull { it?.trimmingWhitespacesAndNewlines()?.ifEmpty { null } }

    /** When the key ends. Without a known end there is nothing to say. */
    fun keyLine(expiry: ConnectionKeyExpiry?): String? {
        val day = expiry?.expiresAt?.let { HLDateFormat.date(it) } ?: return null
        return when (expiry.state) {
            "ok" -> localized("connection.key.validUntil %@", day)
            "expiring" -> localized("connection.key.expiring %@", day)
            "expired" -> localized("connection.key.expired %@", day)
            else -> null
        }
    }
}

/** What the page holds beside its store. */
@Stable
private class ConnectionPage {
    /** Null: closed, unless new details are needed or some are half typed. */
    var showsAdvanced: Boolean? by mutableStateOf(null)

    /** The last failure came from the form under "Advanced" and stands there. */
    var failedBelow by mutableStateOf(false)
}

/**
 * The page of one connection, the same for every [ConnectionProvider]: how it
 * stands with the one thing to do about it, "Disconnect" at the end, and under
 * "Advanced" what only a few need. What stands here follows from the answer of
 * the server ([ConnectionStage]) and from the row of the source in the table.
 */
@Composable
fun ConnectionScreen(provider: ConnectionProvider, container: AppContainer, onBack: () -> Unit) {
    val store = container.connectionStores[provider]
    val page = rememberPageStore("connection.page") { ConnectionPage() }
    val load: suspend () -> Unit = {
        store.loadStatus()
        store.loadPlaces()
    }
    LoadOnReturn(load = load)
    // Every new attempt starts without an error.
    OnChange(store.error == null) { _, isClear -> if (isClear) page.failedBelow = false }
    // Open even when it was closed by hand before.
    OnChange(store.needsNewDetails) { _, isNeeded -> if (isNeeded) page.showsAdvanced = null }
    HLNavigationPage(onBack, title = provider.displayName) {
        SettingsRefresh(load) {
            HLPage {
                StatusCard(store, page, container)
                val places = store.places
                if (store.stage == ConnectionStage.connected && !places.isNullOrEmpty()) ConnectionHomeCard(store, places)
                // While the page asks for the details anyway there is nothing more to unfold.
                if (store.stage == ConnectionStage.connected || store.stage == ConnectionStage.signIn) Advanced(store, page, container)
            }
        }
    }
}

@Composable
private fun StatusCard(store: ConnectionStore, page: ConnectionPage, container: AppContainer) =
    // The page is named after the source; the card says how it stands.
    HLCard(localizedString("Status"), footer = footer(store, container), trailing = { ConnectionPill(store) }) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            StageContent(store, container)
            if (store.signInLeftNothing) {
                Text(localizedString("connection.signIn.nothing %@", store.provider.displayName), HLTextRole.rowSubtitle, Modifier.testTag("connection.signIn.nothing"))
            }
            if (!page.failedBelow) Failure(store)
        }
    }

@Composable
private fun Failure(store: ConnectionStore) {
    val error = store.error ?: return
    HLFormErrorText(ConnectionErrorText.sentence(`for` = error, provider = store.provider), Modifier.testTag("connection.error"))
}

/** One sentence, only while there is something to enter or to sign in to. */
@Composable
private fun footer(store: ConnectionStore, container: AppContainer): String? = when (store.stage) {
    ConnectionStage.needsOwnApp, ConnectionStage.details -> localizedString("connection.form.footer")
    ConnectionStage.signIn -> signInFooter(store, container)
    ConnectionStage.connected -> if (store.needsSignIn) signInFooter(store, container) else null
    ConnectionStage.loading, ConnectionStage.retired -> null
}

/** The browser may be signed in to another account, and the server connects that one. So the sentence names the account of this app. */
@Composable
private fun signInFooter(store: ConnectionStore, container: AppContainer): String {
    val account = ConnectionScreen.accountName(container.settingsStore.profile, (container.authStore.phase as? AuthStore.Phase.Authenticated)?.user)
    return if (account != null) {
        localizedString("connection.signIn.footer.account %@ %@", store.provider.displayName, account)
    } else {
        localizedString("connection.signIn.footer %@", store.provider.displayName)
    }
}

/** A tick once the server took what was entered. */
@Composable
private fun rememberTick(): (Boolean) -> Unit {
    val haptics = LocalHapticFeedback.current
    return { succeeded -> if (succeeded) haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
}

@Composable
private fun StageContent(store: ConnectionStore, container: AppContainer) {
    val finished = rememberTick()
    when (store.stage) {
        ConnectionStage.loading -> Unit
        ConnectionStage.retired -> {
            store.retirement?.let { FitbitRetirementNotice(it) }
            if (store.status?.connected == true) IntegrationDisconnectButton(store.provider.displayName) { store.disconnect() }
        }
        ConnectionStage.connected -> Connected(store, container)
        ConnectionStage.needsOwnApp -> ConnectionAppForm(store, container.configuredServer.baseURL, finished)
        ConnectionStage.signIn -> HLButton(
            localizedString("integration.connectProvider", store.provider.displayName), Modifier.testTag("connection.signIn"), systemImage = "link",
            width = HLButton.Width.fitted, isLoading = store.isWorking,
        ) { signIn(store, container, finished) }
        ConnectionStage.details -> ConnectionDetailsForm(store, saves = localizedString("Connect"), onEnd = finished)
    }
}

private fun signIn(store: ConnectionStore, container: AppContainer, finished: (Boolean) -> Unit) {
    Task {
        store.signIn(baseURL = container.configuredServer.baseURL)
        finished(store.isConnected == true)
    }
}

@Composable
private fun Connected(store: ConnectionStore, container: AppContainer) {
    val name = store.provider.displayName
    val finished = rememberTick()
    store.status?.lastSync?.let { Text(localizedString("Last sync %@", HLDateFormat.relativeTime(it)), HLTextRole.rowSubtitle) }
    ConnectionScreen.keyLine(store.status?.keyExpiry)?.let { Text(it, HLTextRole.rowSubtitle, Modifier.testTag("connection.keyExpiry")) }
    store.status?.health?.let { health ->
        // A connection with a key is renewed in the form under "Advanced", which is open then; a button would only lead there.
        ConnectionHealthSection(health, action = if (store.needsNewDetails) null else store.nextStep, isWorking = store.isWorking) { action ->
            when (action) {
                ConnectionHealth.Action.reconnect -> signIn(store, container, finished)
                ConnectionHealth.Action.resume -> Task { store.resume() }
            }
        }
    }
    HLButton(
        localizedString("integration.sync.button"), Modifier.testTag("integration.sync.button"), systemImage = "arrow.triangle.2.circlepath",
        variant = HLButton.Variant.secondary, width = HLButton.Width.fitted, isLoading = store.isWorking,
    ) { Task { store.syncNow() } }
    ManualSyncStatusRow(store.syncState, name)
    HLButton(
        localizedString("integration.test.button"), Modifier.testTag("integration.test.button"), systemImage = "checkmark.shield",
        variant = HLButton.Variant.secondary, width = HLButton.Width.fitted, isLoading = store.isWorking,
    ) { Task { store.testConnection() } }
    store.lastTestResult?.let { ConnectionTestRow(it) }
    IntegrationDisconnectButton(name) { store.disconnect() }
}

// MARK: - Advanced

/** New details for a connection that has some, and the app of the person where the server has one for everybody. */
@Composable
private fun Advanced(store: ConnectionStore, page: ConnectionPage, container: AppContainer) {
    val isOpen = page.showsAdvanced ?: (store.needsNewDetails || !store.draft.isEmpty)
    val finished = rememberTick()
    val finishedBelow: (Boolean) -> Unit = { succeeded ->
        page.failedBelow = !succeeded && store.error != null
        if (succeeded) page.showsAdvanced = null
        finished(succeeded)
    }
    HLLinkButton(localizedString("Advanced"), Modifier.testTag("connection.advanced"), isExpanded = isOpen) { page.showsAdvanced = !isOpen }
    if (!isOpen) return
    if (store.provider.usesSignIn) {
        HLCard(localizedString("integration.byo.title")) {
            if (store.hasOwnApp) StoredApp(store) else ConnectionAppForm(store, container.configuredServer.baseURL, finishedBelow)
            if (page.failedBelow) Failure(store)
        }
    } else {
        HLCard(localizedString("connection.replace.title"), footer = localizedString("connection.form.footer")) {
            ConnectionDetailsForm(store, saves = localizedString("integration.byo.save"), onEnd = finishedBelow)
            if (page.failedBelow) Failure(store)
        }
    }
}

@Composable
private fun StoredApp(store: ConnectionStore) {
    Text(localizedString("integration.byo.set"), HLTextRole.prose)
    HLDeleteButton(
        HLDeleteButton.Form.page, HLDeleteAction.confirmed(localizedString("settings.integration.removeCredentials.confirm.title")) { store.deleteCredentials() },
        Modifier.testTag("integration.byo.remove"), title = localizedString("integration.byo.remove"), width = HLButton.Width.fitted, enabled = !store.isWorking,
    )
}

object ConnectionPill {
    /** Null: nothing to say. A failed first read has its sentence in the card, "Checking" would never end. */
    fun state(stage: ConnectionStage, health: ConnectionHealth?, failed: Boolean): HLStatusPill.State? = when (stage) {
        ConnectionStage.loading -> if (failed) null else HLStatusPill.State.Unknown(localized("Checking"))
        ConnectionStage.retired -> HLStatusPill.State.Disconnected(localized("integration.fitbit.retired.pill"))
        ConnectionStage.connected -> health?.let { ConnectionHealthPresentation(it).pill } ?: HLStatusPill.State.Connected(localized("Connected"))
        ConnectionStage.needsOwnApp, ConnectionStage.signIn, ConnectionStage.details -> HLStatusPill.State.Disconnected(localized("Not connected"))
    }
}

/** How a connection stands in one or two words, for the head of a card and for a row of the list. */
@Composable
internal fun ConnectionPill(store: ConnectionStore, form: HLBadge.Form = HLBadge.Form.capsule) {
    ConnectionPill.state(store.stage, store.status?.health, failed = store.error != null)?.let { HLStatusPill(it, form = form) }
}

/** What the live test said. */
@Composable
internal fun ConnectionTestRow(result: ConnectionTestResult) = Row(
    Modifier.semantics(mergeDescendants = true) {}.testTag("connection.testResult"), Arrangement.spacedBy(HLSpace.md), Alignment.CenterVertically,
) {
    Image(if (result.ok) "checkmark.circle.fill" else "xmark.circle.fill", foregroundStyle = if (result.ok) HLColor.statusOK else HLColor.statusBad)
    Text(localizedString(if (result.ok) "integration.test.ok" else "integration.test.failed"), HLTextRole.prose, Modifier.weight(1f))
}

// inlined: statusCard, failure, stageContent, signInButton, retired, connected, advanced, storedApp, hasAdvanced, isAdvancedOpen, healthAction, perform, signedInUser, finishedBelow: the parts above
// inlined: refreshTick, hlRefresh, sensoryFeedback: SettingsRefresh and rememberTick
// inlined: refresh: SettingsRefresh
