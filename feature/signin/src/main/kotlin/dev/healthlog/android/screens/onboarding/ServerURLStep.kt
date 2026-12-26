package dev.healthlog.android.screens.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLOnboardingPage
import dev.healthlog.android.designsystem.HLOnboardingTitle
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HlSheetPresentation
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.InteractiveDismissDisabled
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.hlScreenBackground
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.services.ServerLink
import dev.healthlog.android.services.ServerReachabilityProbe
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.OnboardingDraftStore
import dev.healthlog.android.stores.adoptServerAddressFromSignIn
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.ServerAccessHeader
import dev.healthlog.android.util.ServerAccessHeaders
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.hostName
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** The `@State` of `ServerURLStep`. What is typed lives in the draft of the container. */
class ServerURLStepState(private val container: AppContainer, private val onContinue: () -> Unit) {
    sealed interface ProbeState {
        data object Idle : ProbeState
        data object Probing : ProbeState
        data object Reachable : ProbeState

        /** The server is starting: worth another try in a moment. */
        data object Starting : ProbeState
        data class Unreachable(val message: String) : ProbeState
    }

    internal val draft: OnboardingDraftStore get() = container.onboardingDraft
    internal var probeState: ProbeState by mutableStateOf(ProbeState.Idle)
        private set
    internal var validationError: AppEnvironment.URLValidationError? by mutableStateOf(null)
        private set

    /** Set when a server answered: the person confirms the host before anything is stored. */
    internal var trustBoundaryURL: IdentifiableURL? by mutableStateOf(null)

    /** The last valid address that did not answer, for "continue anyway". */
    internal var lastValidatedURL: URL? by mutableStateOf(null)
        private set
    internal var accessHeadersError: String? by mutableStateOf(null)
        private set

    internal val showsOfflineProceed: Boolean
        get() = allowsOfflineProceed(probeFailed = probeState is ProbeState.Unreachable, hasValidatedURL = lastValidatedURL != null)

    /** Filled once from what is stored. After that the person's text counts, also on the way back from the sign-in. */
    internal fun seed() {
        if (draft.server.isSeeded) return
        val rows = ServerAccessHeadersEditor.rows(from = ServerAccessHeaders.load(container.keychain))
        // Only an address this person entered before. The app brings none along.
        val address = AppEnvironment.currentBaseURL(container.keychain)?.absoluteString.orEmpty()
        draft.server = draft.server.copy(
            address = draft.server.address.ifEmpty { address },
            showsAdvanced = draft.server.showsAdvanced || rows.isNotEmpty(),
            headerRows = draft.server.headerRows.ifEmpty { rows },
            isSeeded = true,
        )
    }

    internal fun type(address: String) {
        if (address == draft.server.address) return
        draft.server = draft.server.copy(address = address)
        validationError = null
        probeState = ProbeState.Idle
        lastValidatedURL = null
    }

    /**
     * A pasted or scanned link: its server goes into the field and through the
     * same check and confirmation as a typed one. An invite in it waits in the
     * draft until the person confirms that server.
     */
    internal suspend fun adopt(linkText: String) {
        if (probeState == ProbeState.Probing) return
        validationError = null
        lastValidatedURL = null
        probeState = ProbeState.Idle
        val link = try {
            ServerLink.parsing(linkText)
        } catch (error: AppEnvironment.URLValidationError) {
            validationError = error
            return
        }
        draft.server = draft.server.copy(address = link.address, link = link)
        commit()
    }

    internal fun headersChanged() {
        accessHeadersError = null
        // An answer without these headers says nothing about the server with them.
        probeState = ProbeState.Idle
    }

    /** The person backed out. The address stays, perhaps it only has a typo. */
    internal fun cancelTrust() {
        trustBoundaryURL = null
        probeState = ProbeState.Idle
    }

    /** Checks the address, asks the server, and lets the person confirm the host. Nothing is stored here. */
    internal suspend fun commit() {
        val url = try {
            AppEnvironment.validate(serverURLString = draft.server.address)
        } catch (err: AppEnvironment.URLValidationError) {
            validationError = err
            return
        }
        val headers = try {
            ServerAccessHeaders.normalized(ServerAccessHeadersEditor.headers(from = draft.server.headerRows))
        } catch (error: ServerAccessHeaders.ValidationError) {
            refuseHeaders(error)
            return
        }
        probeState = ProbeState.Probing
        when (val reachable = probe(url, headers)) {
            is ProbeState.Reachable -> {
                probeState = ProbeState.Reachable
                trustBoundaryURL = IdentifiableURL(url)
            }
            is ProbeState.Starting -> probeState = ProbeState.Starting
            is ProbeState.Unreachable -> {
                probeState = reachable
                lastValidatedURL = url
            }
            is ProbeState.Probing, is ProbeState.Idle -> probeState = ProbeState.Unreachable(localized("onboarding.serverurl.probe.unknown"))
        }
    }

    /** Stores the headers and the address and goes on. Another server than before takes everything of the old one along. */
    internal suspend fun persistAndContinue(url: URL) {
        try {
            ServerAccessHeaders.save(ServerAccessHeadersEditor.headers(from = draft.server.headerRows), keychain = container.keychain)
        } catch (error: Exception) {
            refuseHeaders(error)
            cancelTrust()
            return
        }
        try {
            container.adoptServerAddressFromSignIn(url)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            probeState = ProbeState.Unreachable(localized("onboarding.serverurl.saveFailed", error.localizedMessage.orEmpty()))
            trustBoundaryURL = null
            return
        }
        draft.applyLinkedInvite(confirmed = url)
        trustBoundaryURL = null
        onContinue()
    }

    private fun refuseHeaders(error: Exception) {
        accessHeadersError = ServerAccessHeadersEditor.saveFailureMessage(error)
        draft.server = draft.server.copy(showsAdvanced = true)
    }

    private suspend fun probe(url: URL, headers: List<ServerAccessHeader>): ProbeState =
        probeState(ServerReachabilityProbe().probe(url, userAgent = "HealthLog-Android-Onboarding/1", accessHeaders = headers))

    companion object {
        /** A server that is away for a moment locks nobody out. The address still has to be valid. */
        fun allowsOfflineProceed(probeFailed: Boolean, hasValidatedURL: Boolean): Boolean = probeFailed && hasValidatedURL

        fun probeState(`for`: ServerReachabilityProbe.Outcome): ProbeState = when (`for`) {
            is ServerReachabilityProbe.Outcome.MalformedURL -> ProbeState.Unreachable(localized("onboarding.serverurl.probe.expandFailed"))
            is ServerReachabilityProbe.Outcome.Reachable -> ProbeState.Reachable
            is ServerReachabilityProbe.Outcome.NotHealthLogServer -> ProbeState.Unreachable(localized("onboarding.serverurl.probe.notHealthLog"))
            is ServerReachabilityProbe.Outcome.ServerStarting -> ProbeState.Starting
            is ServerReachabilityProbe.Outcome.UnexpectedStatus -> ProbeState.Unreachable(localized("onboarding.serverurl.probe.status", `for`.status))
            is ServerReachabilityProbe.Outcome.RedirectedToOtherHost -> ProbeState.Unreachable(
                localized(
                    "The server forwarded to %@. If it sits behind Cloudflare Access or Pangolin, set up the access headers first.",
                    `for`.host,
                ),
            )
            is ServerReachabilityProbe.Outcome.TransportFailure ->
                ProbeState.Unreachable(localized("onboarding.serverurl.probe.transport", `for`.message))
        }

        fun errorMessage(`for`: AppEnvironment.URLValidationError): String = when (`for`) {
            is AppEnvironment.URLValidationError.Empty -> localized("onboarding.serverurl.error.empty")
            is AppEnvironment.URLValidationError.Malformed -> localized("onboarding.serverurl.error.malformed")
            is AppEnvironment.URLValidationError.MissingHost -> localized("onboarding.serverurl.error.missingHost")
            is AppEnvironment.URLValidationError.InsecureScheme -> localized("Only https:// is supported (no http://).")
        }
    }
}

/**
 * The address of the person's own server. It is checked, asked, and stored only
 * after the host was confirmed.
 *
 * @param notice why the question comes now, where that is not clear by itself
 */
@Composable
fun ServerURLStep(container: AppContainer, onContinue: () -> Unit, modifier: Modifier = Modifier, notice: String? = null) {
    val state = remember(container) { ServerURLStepState(container, onContinue) }
    val urlFocused = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) {
        state.seed()
        delay(200)
        urlFocused.requestFocus()
    }
    HLOnboardingPage(modifier) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.lg)) {
            Column(Modifier.padding(start = HLSpace.xl, top = HLSpace.xxl, end = HLSpace.xl), Arrangement.spacedBy(HLSpace.sm)) {
                HLOnboardingTitle(localizedString("onboarding.serverurl.title"))
                Text(localizedString("onboarding.serverurl.subtitle"), font = Font.hlBody, foregroundStyle = HLText.secondary)
            }
            if (notice != null) {
                Text(notice, Modifier.fillMaxWidth().padding(horizontal = HLSpace.xl).testTag("onboarding.serverurl.notice"), Font.hlSubhead, HLText.secondary)
            }
            Column(Modifier.padding(horizontal = HLSpace.lg), horizontalAlignment = Alignment.CenterHorizontally) {
                state.customURLEditor(urlFocused)
                Spacer(Modifier.height(HLSpace.md))
                ServerLinkIntake { text ->
                    focusManager.clearFocus()
                    Task { state.adopt(linkText = text) }
                }
                Spacer(Modifier.height(HLSpace.md))
                state.advancedToggle(focusManager)
                state.advanced()
            }
            state.validationError?.let { InlineError(ServerURLStepState.errorMessage(it)) }
            (state.probeState as? ServerURLStepState.ProbeState.Unreachable)?.let { InlineError(it.message) }
            if (state.probeState == ServerURLStepState.ProbeState.Starting) state.startingNotice()
            val staged = state.lastValidatedURL
            if (state.showsOfflineProceed && staged != null) state.offlineProceed(staged)
            if (state.probeState == ServerURLStepState.ProbeState.Reachable && state.trustBoundaryURL == null) {
                Row(Modifier.padding(horizontal = HLSpace.xl), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
                    Image("checkmark.circle.fill", foregroundStyle = HLColor.statusOK)
                    Text(localizedString("Server reachable."), font = Font.hlSubhead, foregroundStyle = HLText.primary)
                }
            }
            Spacer(Modifier.height(HLSpace.lg))
            HLButton(
                localizedString("Continue"),
                Modifier.padding(start = HLSpace.xl, end = HLSpace.xl, bottom = HLSpace.xxxl).testTag("onboarding.serverURLContinue"),
                systemImage = "arrow.right", size = HLButton.Size.large, isLoading = state.probeState == ServerURLStepState.ProbeState.Probing,
            ) { Task { state.commit() } }
        }
    }
    Sheet(state.trustBoundaryURL, onDismiss = { state.trustBoundaryURL = null }) { target ->
        TrustBoundarySheet(target.url, onConfirm = { Task { state.persistAndContinue(target.url) } }, onCancel = state::cancelTrust)
    }
}

@Composable
private fun ServerURLStepState.customURLEditor(urlFocused: FocusRequester) = HLCard {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Text(localizedString("Address"), font = Font.hlCaption, foregroundStyle = HLText.secondary)
        TextField(
            localizedString("onboarding.serverurl.placeholder"), draft.server.address, { type(it) },
            Modifier
                .clip(RoundedRectangle(HLRadius.sm))
                .background(HLColor.surfaceElevated)
                .padding(HLSpace.md)
                .focusRequester(urlFocused)
                .testTag("onboarding.serverCustom"),
            Font.hlHeadline, HLText.primary,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
        )
        Text(
            localizedString("https:// is added automatically. Self-signed certificates are currently not supported."),
            font = Font.hlCaption, foregroundStyle = HLText.secondary,
        )
    }
}

/** One quiet word. Most people never need what is under it. */
@Composable
private fun ServerURLStepState.advancedToggle(focusManager: FocusManager) = HLLinkButton(
    localizedString("Advanced"), Modifier.testTag("onboarding.serverURLAccessHeaders"), isExpanded = draft.server.showsAdvanced,
) {
    // The keyboard would cover what opens.
    if (!draft.server.showsAdvanced) focusManager.clearFocus()
    draft.server = draft.server.copy(showsAdvanced = !draft.server.showsAdvanced)
}

@Composable
private fun ServerURLStepState.advanced() {
    fun <T> easing(): FiniteAnimationSpec<T> = tween(250, easing = EaseInOut)
    AnimatedVisibility(
        draft.server.showsAdvanced,
        enter = fadeIn(hlAnimation(easing())) + expandVertically(hlAnimation(easing()), Alignment.Top),
        exit = fadeOut(hlAnimation(easing())) + shrinkVertically(hlAnimation(easing()), Alignment.Top),
    ) {
        Column(Modifier.padding(top = HLSpace.md), Arrangement.spacedBy(HLSpace.md)) {
            ServerAccessHeadersEditor(draft.server.headerRows, onChange = {
                draft.server = draft.server.copy(headerRows = it)
                headersChanged()
            })
            accessHeadersError?.let { HLFormErrorText(it, Modifier.fillMaxWidth().testTag(ServerAccessHeadersEditor.errorIdentifier)) }
        }
    }
}

@Composable
private fun ServerURLStepState.offlineProceed(staged: URL) = Column(Modifier.padding(horizontal = HLSpace.xl), Arrangement.spacedBy(HLSpace.xs)) {
    Text(localizedString("onboarding.serverurl.offline.hint"), Modifier.fillMaxWidth(), Font.hlCaption, HLText.secondary)
    HLLinkButton(localizedString("onboarding.serverurl.continueAnyway"), Modifier.testTag("onboarding.serverURLContinueAnyway")) {
        trustBoundaryURL = IdentifiableURL(staged)
    }
}

@Composable
private fun ServerURLStepState.startingNotice() = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
    InlineError(localizedString("Your server is starting up. Try again in a moment."))
    HLButton(
        HLControlWord.retry.text, Modifier.padding(horizontal = HLSpace.xl).testTag("onboarding.serverURLRetry"), variant = HLButton.Variant.secondary,
    ) { Task { commit() } }
}

@Composable
private fun InlineError(text: String) = Row(Modifier.padding(horizontal = HLSpace.xl), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
    Image("exclamationmark.triangle.fill", foregroundStyle = HLColor.statusBad)
    Text(text, font = Font.hlSubhead, foregroundStyle = HLColor.statusBad)
}

/** Names the host and asks once before anything is stored. It can only be left through one of its buttons. */
@Composable
internal fun TrustBoundarySheet(url: URL, onConfirm: () -> Unit, onCancel: () -> Unit) {
    HlSheetPresentation(HLSheetSize.Standard)
    InteractiveDismissDisabled(true)
    Column(Modifier.fillMaxSize().hlScreenBackground()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = HLSpace.xl),
            Arrangement.spacedBy(HLSpace.lg),
        ) {
            Row(Modifier.padding(top = HLSpace.xl), Arrangement.spacedBy(HLSpace.md), Alignment.CenterVertically) {
                Image("exclamationmark.shield.fill", font = Font.hlIcon(HLIconSize.hero), foregroundStyle = HLColor.statusWarn)
                Text(localizedString("onboarding.trustboundary.title"), font = Font.hlTitle2, foregroundStyle = HLText.primary)
            }
            Text(localizedString("onboarding.trustboundary.body"), font = Font.hlBody, foregroundStyle = HLText.primary)
            HLCard {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                    Text(localizedString("onboarding.trustboundary.hostLabel"), font = Font.hlCaption, foregroundStyle = HLText.secondary)
                    Text(
                        url.hostName ?: url.absoluteString, Modifier.testTag("onboarding.trustboundary.host"),
                        Font.hlHeadline.monospaced(), HLText.primary,
                    )
                }
            }
        }
        Column(
            Modifier.padding(start = HLSpace.xl, top = HLSpace.lg, end = HLSpace.xl, bottom = HLSpace.xl),
            Arrangement.spacedBy(HLSpace.sm),
            Alignment.CenterHorizontally,
        ) {
            HLButton(
                localizedString("onboarding.trustboundary.confirm"), Modifier.testTag("onboarding.trustboundary.confirm"),
                systemImage = "checkmark.shield.fill", size = HLButton.Size.large, action = onConfirm,
            )
            HLLinkButton(localizedString("onboarding.trustboundary.cancel"), Modifier.testTag("onboarding.trustboundary.cancel"), action = onCancel)
        }
    }
}

/** The address as the item of a sheet: the same host never stacks two. */
data class IdentifiableURL(val url: URL) {
    val id: String
        get() = url.absoluteString
}

// omitted: tryDemoIdentifier, demoStarting, demoFailed, startDemo, onboarding_serverurl_trydemo, onboarding_serverurl_trydemo_failed: the demonstration without a server has its own package
// omitted: onboarding_serverurl_probe_nonhttp: OkHttp has no answer that is not HTTP; it throws, and that reads as not reachable
// inlined: HLSpace.sm 5 of 6: the question about the host is one column
