package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLIdentifierText
import dev.healthlog.android.designsystem.HLInfoContent
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRowConfiguration
import dev.healthlog.android.designsystem.HLRowIndicator
import dev.healthlog.android.designsystem.HLRowLayout
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsStatRow
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSkeleton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlFocusOnSettle
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.hlFieldPlate
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.screens.settings.SettingsRefresh
import dev.healthlog.android.services.ServerReachabilityProbe
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.fetchServerVersion
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.stores.switchServer
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.ServerAccessHeaders
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.hostName
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException

private sealed interface VersionState {
    data object Loading : VersionState
    data class Loaded(val info: ServerVersionInfo) : VersionState
    data class Failed(val message: String) : VersionState
}

/** Which server the app talks to, what runs there, and the way to another one. */
@Composable
fun SettingsServerScreen(container: AppContainer, onBack: () -> Unit) {
    var versionState by remember { mutableStateOf<VersionState>(VersionState.Loading) }
    val draft = container.onboardingDraft
    val currentBaseURL = container.configuredServer.baseURL

    suspend fun loadVersion() {
        versionState = VersionState.Loading
        versionState = try {
            VersionState.Loaded(container.api.fetchServerVersion())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            VersionState.Failed(HLError.userFacingText(error))
        }
    }

    LaunchedEffect(currentBaseURL) { loadVersion() }
    var holdsWrites by remember { mutableStateOf(false) }
    val info = HLInfoContent(localizedString("settings.hkdiag.held_title"), identifier = "settings.hkdiag.info.sheet", about = localizedString("settings.hkdiag.held_subtitle"))
    val actions = if (holdsWrites) HLTabHeaderActions(HLTabHeaderAction.info(info, identifier = "settings.hkdiag.info")) else HLTabHeaderActions.none
    HLNavigationPage(onBack, title = localizedString("Server"), actions = actions) {
        SettingsRefresh({ loadVersion() }) {
            HLPage {
                CurrentServerCard(container) { if (draft.changeServerAddress == null) draft.changeServerAddress = currentBaseURL?.absoluteString.orEmpty() }
                HeldWritesCard(container) { holdsWrites = it }
                HLCard(localizedString("Server version")) { VersionCardContent(versionState) { Task { loadVersion() } } }
            }
        }
    }
    // Open while the draft holds an address, so what was typed outlasts a phone that turns the app away.
    Sheet(draft.changeServerAddress != null, { draft.changeServerAddress = null }) { ChangeServerSheet(container) { draft.changeServerAddress = null } }
}

@Composable
private fun CurrentServerCard(container: AppContainer, changeServer: () -> Unit) = HLCard(localizedString("Current server")) {
    val path = LocalNavigationPath.current
    val url = container.configuredServer.baseURL
    // Read anew each time the page comes back from the headers.
    val accessHeaderCount = remember { ServerAccessHeaders.load(container.keychain).size }
    IdentifierRow(localizedString("Address"), url?.hostName ?: "—", Modifier.testTag("settings.server.hostRow"))
    HLSettingsStatRow(localizedString("Region"), url?.let { regionLabel(it) } ?: "—", Modifier.testTag("settings.server.regionRow"))
    HLSettingsActionRow(
        localizedString("Access headers"), HLSettingsActionRow.Presents.push, Modifier.testTag("settings.server.accessHeadersRow"),
        subtitle = if (accessHeaderCount == 0) localizedString("For Cloudflare Access, Pangolin and similar proxies") else localizedString("Headers set: %lld", accessHeaderCount),
    ) { path?.add(SettingsRoute.serverAccessHeaders) }
    if (container.authStore.phase is AuthStore.Phase.Authenticated) {
        HLSettingsActionRow(
            localizedString("Change server"), HLSettingsActionRow.Presents.sheet, Modifier.testTag("settings.server.changeServerButton"), action = changeServer,
        )
    }
}

/** Every address is somebody's own server; only the public demo has a name. */
@Composable
private fun regionLabel(url: URL): String = localizedString(
    when (AppEnvironment.inferRegion(url)) {
        AppEnvironment.ServerRegion.demo -> "Demo"
        AppEnvironment.ServerRegion.selfHosted -> "Self-hosted"
    },
)

/** Read off and typed into another device, so it breaks only at its dots. */
@Composable
private fun IdentifierRow(label: String, value: String, modifier: Modifier) {
    val stacked = LocalDynamicTypeSize.current.isAccessibilitySize
    HLRowLayout(
        label, modifier, indicator = HLRowIndicator.Hidden, configuration = HLRowConfiguration.stat,
        trailing = { HLIdentifierText(value, alignment = if (stacked) TextAlign.Start else TextAlign.End) },
    )
}

@Composable
private fun VersionCardContent(state: VersionState, retry: () -> Unit) = when (state) {
    is VersionState.Loading -> Column(Modifier.testTag("settings.server.versionLoading"), Arrangement.spacedBy(HLSpace.sm)) {
        HLSkeleton(width = 140.dp, height = 16.dp)
        HLSkeleton(width = 200.dp, height = 14.dp)
        HLSkeleton(width = 160.dp, height = 14.dp)
    }
    is VersionState.Loaded -> Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        HLSettingsStatRow(localizedString("Version"), "v${state.info.version}", Modifier.testTag("settings.server.versionRow"))
        state.info.buildSha?.let { HLSettingsStatRow("Commit", it, Modifier.testTag("settings.server.commitRow")) }
        state.info.builtAt?.let { HLSettingsStatRow(localizedString("Build date"), it, Modifier.testTag("settings.server.builtAtRow")) }
    }
    is VersionState.Failed -> Column(Modifier.testTag("settings.server.versionError"), Arrangement.spacedBy(HLSpace.sm)) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            Image("exclamationmark.triangle.fill", foregroundStyle = HLColor.statusBad)
            Text(localizedString("Version unavailable"), font = Font.hlBody, foregroundStyle = HLText.primary)
        }
        Text(state.message, HLTextRole.rowSubtitle)
        HLLinkButton(HLControlWord.retry.text, Modifier.testTag("settings.server.versionRetry"), action = retry)
    }
}

// MARK: - Change server

private sealed interface ProbeState {
    data object Idle : ProbeState
    data object Probing : ProbeState
    data object Reachable : ProbeState
    data class Unreachable(val message: String) : ProbeState
}

/**
 * Another address. It is checked and asked before anything happens; then the
 * old session goes completely, and the person signs in at the new one. The old
 * server hears nothing of it: the word would go to the new one with the token of the old.
 */
@Composable
private fun ChangeServerSheet(container: AppContainer, onCommitted: () -> Unit) {
    val draft = container.onboardingDraft
    val urlFocused = remember { FocusRequester() }
    var probeState by remember { mutableStateOf<ProbeState>(ProbeState.Idle) }
    var validationError by remember { mutableStateOf<AppEnvironment.URLValidationError?>(null) }

    // What still waits in the outbox; the change drops it.
    var pendingWrites by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { pendingWrites = container.outbox.pendingCount() }

    suspend fun commit() {
        val url = try {
            AppEnvironment.validate(serverURLString = draft.changeServerAddress.orEmpty())
        } catch (error: AppEnvironment.URLValidationError) {
            validationError = error
            return
        }
        probeState = ProbeState.Probing
        val outcome = ServerReachabilityProbe().probe(url, userAgent = "HealthLog-Android-Settings/1", accessHeaders = ServerAccessHeaders.load(container.keychain))
        val probed = probeState(outcome)
        if (probed != ProbeState.Reachable) {
            probeState = probed
            return
        }
        probeState = try {
            container.switchServer(to = url)
            onCommitted()
            ProbeState.Reachable
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            ProbeState.Unreachable(localized("Couldn't save URL: %@", HLError.userFacingText(error)))
        }
    }

    HLSheetScaffold(localizedString("Change server"), closeWord = HLControlWord.cancel.text, closeIdentifier = "settings.server.changeSheet.cancel") {
        HlFocusOnSettle(urlFocused)
        HLPage {
            HLCard(localizedString("Address"), subtitle = localizedString("https:// is added automatically.")) {
                TextField(
                    localizedString("e.g. myserver.example.com"), draft.changeServerAddress.orEmpty(),
                    {
                        draft.changeServerAddress = it
                        validationError = null
                        probeState = ProbeState.Idle
                    },
                    Modifier.hlFieldPlate().focusRequester(urlFocused).testTag("settings.server.changeSheet.urlField"), HLTextRole.objectName.font, HLText.primary,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
                )
            }
            StatusRow(pendingWrites, validationError, probeState)
            // The spacer of iOS is an element of its own: the gap of the page stands before and after it.
            Spacer(Modifier.height(HLSpace.lg))
            HLButton(
                localizedString("Switch and sign in again"), Modifier.testTag("settings.server.changeSheet.confirm"), systemImage = "arrow.right",
                variant = HLButton.Variant.primary, isLoading = probeState == ProbeState.Probing,
            ) { Task { commit() } }
        }
    }
}

@Composable
private fun StatusRow(pendingWrites: Int, validationError: AppEnvironment.URLValidationError?, probeState: ProbeState) {
    // A note and no warning: another address of the same server is the usual case, and the person decides.
    if (pendingWrites > 0) {
        InlineMessage("tray.full", HLText.secondary, localizedString("settings.server.changeSheet.pendingWrites", pendingWrites), "settings.server.changeSheet.pendingWrites")
    }
    if (validationError != null) {
        InlineMessage("exclamationmark.triangle.fill", HLColor.statusBad, errorMessage(validationError), "settings.server.changeSheet.validationError")
    }
    when (probeState) {
        is ProbeState.Unreachable -> InlineMessage("exclamationmark.triangle.fill", HLColor.statusBad, probeState.message, "settings.server.changeSheet.probeError")
        is ProbeState.Reachable -> InlineMessage("checkmark.circle.fill", HLColor.statusOK, localizedString("Server reachable."), "settings.server.changeSheet.probeOK")
        is ProbeState.Idle, is ProbeState.Probing -> Unit
    }
}

@Composable
private fun InlineMessage(systemImage: String, tint: Color, text: String, identifier: String) =
    Row(Modifier.testTag(identifier), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
        Image(systemImage, foregroundStyle = tint)
        Text(text, HLTextRole.prose, Modifier.weight(1f))
    }

@Composable
private fun errorMessage(error: AppEnvironment.URLValidationError): String = localizedString(
    when (error) {
        is AppEnvironment.URLValidationError.Empty -> "Please enter a server address."
        is AppEnvironment.URLValidationError.Malformed -> "The address could not be read."
        is AppEnvironment.URLValidationError.MissingHost -> "This address has no host part."
        is AppEnvironment.URLValidationError.InsecureScheme -> "Only https:// is supported (no http://)."
    },
)

private fun probeState(outcome: ServerReachabilityProbe.Outcome): ProbeState = when (outcome) {
    is ServerReachabilityProbe.Outcome.Reachable -> ProbeState.Reachable
    is ServerReachabilityProbe.Outcome.MalformedURL -> ProbeState.Unreachable(localized("URL could not be expanded."))
    is ServerReachabilityProbe.Outcome.NotHealthLogServer -> ProbeState.Unreachable(localized("This server does not appear to be a HealthLog server."))
    is ServerReachabilityProbe.Outcome.ServerStarting -> ProbeState.Unreachable(localized("Your server is starting up. Try again in a moment."))
    is ServerReachabilityProbe.Outcome.UnexpectedStatus -> ProbeState.Unreachable(localized("Server responded with status %lld.", outcome.status))
    is ServerReachabilityProbe.Outcome.RedirectedToOtherHost -> ProbeState.Unreachable(
        localized("The server forwarded to %@. If it sits behind Cloudflare Access or Pangolin, set up the access headers first.", outcome.host),
    )
    is ServerReachabilityProbe.Outcome.TransportFailure -> ProbeState.Unreachable(localized("Connection failed: %@", outcome.message))
}

// inlined: currentServerCard, versionCard, accessHeadersRow, changeServerRow, statRow, urlInputCard, actionButtons, probe: the parts above
// inlined: refresh, haptic, hlRefresh: SettingsRefresh
// inlined: versionFailureText: HLError.userFacingText
// omitted: localSheetPresented, localURLString, t_no_server_configured_6009: a preview without a container
// omitted: t_unknown_error_during_probe_315c, t_received_a_response_without_an_http_stat_06c7: OkHttp answers with a status or with a failure
// omitted: hlSheetPresentation: a form is full height by itself
// inlined: HLLayout.cardGap 0 of 1, HLLayout.cardInset 0 of 1, HLLayout.pageBottom 0 of 1: HLPage
// inlined: HLSpace.md 0 of 2, HLRadius.sm 0 of 1: HLPage has the gap above, hlFieldPlate is the plate under the address
// omitted: HLSpace.sm 5 of 6: around the one button at the end
