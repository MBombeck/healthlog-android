package dev.healthlog.android.screens.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Capsule
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLIconButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.swiftUISpring
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.OnboardingDraftStore
import dev.healthlog.android.stores.OnboardingStep
import dev.healthlog.android.stores.PostAuthenticationRoute
import dev.healthlog.android.stores.PostAuthenticationRouteInput
import dev.healthlog.android.stores.PostAuthenticationRouteResolver
import dev.healthlog.android.stores.PostAuthenticationSetupScope
import dev.healthlog.android.stores.WebLoginAvailability
import dev.healthlog.android.stores.authenticatedRouteOwner
import dev.healthlog.android.stores.fetchOidcStatus
import dev.healthlog.android.stores.fetchRegistrationStatus
import dev.healthlog.android.stores.webLoginAvailability
import dev.healthlog.android.util.Task
import kotlin.math.roundToInt

/** What `OnboardingFlow` does. Its state is the draft of the container. */
internal class OnboardingFlowModel(private val container: AppContainer) {
    val authStore: AuthStore get() = container.authStore
    val draft: OnboardingDraftStore get() = container.onboardingDraft

    /** Differs from the step only where that step makes no sense, see [OnboardingFlowRoute.resolveStep]. */
    val resolvedStep: OnboardingStep
        get() = OnboardingFlowRoute.resolveStep(step, hasServerAddress = container.backendAvailability.hasServerAddress, phase = authStore.phase)

    val canGoBack: Boolean
        get() = OnboardingFlowRoute.previousStep(from = resolvedStep, setupScope = setupScope) != null

    val routeProgress: RouteProgress
        get() = OnboardingFlowRoute.progress(resolvedStep, setupScope = setupScope)

    fun onAppear() {
        draft.prepareForAppearance(phase = authStore.phase)
        // The phase itself is asked, not a change of it: one that came while the page was away was told to nobody.
        handlePhase(authStore.phase)
    }

    fun advanceFromWelcome() {
        hasStartedServerSetup = true
        advance(to = OnboardingStep.serverURL)
    }

    /** From the sign-in to the address, always possible. */
    fun goToServerURL() = advance(to = OnboardingStep.serverURL)

    fun goBack() {
        OnboardingFlowRoute.previousStep(from = resolvedStep, setupScope = setupScope)?.let { step = it }
    }

    /** Asks the new server which ways into an account it has. The page shows them as the answers arrive. */
    fun handleServerURLContinue() {
        Task { applyRegistrationStatus(authStore.fetchRegistrationStatus()) }
        Task { oidcStatus = authStore.fetchOidcStatus() }
        Task { webLoginAvailability = authStore.webLoginAvailability() }
        advance(to = OnboardingStep.auth)
    }

    /** For a sign-in page nobody asked for: after a session ended, the draft starts anew. */
    suspend fun probeIfNeeded() {
        if (step == OnboardingStep.auth && webLoginAvailability == WebLoginAvailability.probing) webLoginAvailability = authStore.webLoginAvailability()
    }

    /** Every way in ends in `Authenticating`. Whether the setup is behind the person is looked up, never assumed. */
    fun handlePhase(newPhase: AuthStore.Phase) {
        if (newPhase !is AuthStore.Phase.Authenticating) {
            routeResolution?.cancel()
            routeResolution = null
            return
        }
        if (!OnboardingFlowRoute.shouldResolvePostAuthenticationRoute(step, newPhase)) return
        resolvePostAuthenticationRoute()
    }

    /** Also the retry. The answer counts only for the account it was asked for. */
    fun resolvePostAuthenticationRoute() {
        val owner: PostAuthenticationRouteInput.Owner = authStore.authenticatedRouteOwner ?: return
        val store = container.onboardingTourStore
        routeResolution?.cancel()
        advance(to = OnboardingStep.checkingCompletion)
        routeResolution = Task {
            store.refresh(owner = owner)
            if (authStore.authenticatedRouteOwner != owner) return@Task
            // Not settled: the answer was thrown away.
            val answer = store.resolution ?: return@Task
            follow(PostAuthenticationRouteResolver.resolve(server = answer, cache = store.evidence))
        }
    }

    /** Swift: `apply(_:)`. */
    private fun follow(route: PostAuthenticationRoute) = when (route) {
        PostAuthenticationRoute.authenticatedShell -> enter(PostAuthenticationSetupScope.none)
        PostAuthenticationRoute.setup -> enter(PostAuthenticationSetupScope.full)
        PostAuthenticationRoute.retryCompletionLookup -> advance(to = OnboardingStep.completionUnavailable)
    }

    /**
     * The steps behind the sign-in are not in this app yet, so both ways lead
     * into it. An open setup is not marked as done: the browser and the iPhone
     * still offer it.
     */
    private fun enter(scope: PostAuthenticationSetupScope) {
        setupScope = scope
        advance(to = OnboardingStep.done)
        authStore.completeOnboarding()
    }

    private fun advance(to: OnboardingStep) {
        step = to
    }
}

/** From the welcome over the address of the server to the signed-in account. */
@Composable
fun OnboardingFlow(container: AppContainer, modifier: Modifier = Modifier) {
    val flow = remember(container) { OnboardingFlowModel(container) }
    LaunchedEffect(flow) { flow.onAppear() }
    OnChange(container.authStore.phase) { _, newPhase -> flow.handlePhase(newPhase) }
    BackHandler(enabled = flow.canGoBack) { flow.goBack() }
    Column(modifier.fillMaxSize().background(HLColor.background)) {
        flow.RouteChrome()
        val spring = hlAnimation(swiftUISpring<IntOffset>(response = 0.3, dampingFraction = 0.85))
        // The note takes the room of the system bar, so the step ends right above it.
        val hasNote = flow.authStore.deletionReceipt != null
        AnimatedContent(
            targetState = flow.resolvedStep,
            modifier = Modifier.weight(1f).fillMaxWidth().then(if (hasNote) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier),
            // Forwards and back alike, as on iOS: the new step from the right, the old one to the left.
            transitionSpec = { ContentTransform(slideInHorizontally(spring) { it }, slideOutHorizontally(spring) { -it }, sizeTransform = null) },
            label = "step",
        ) { step ->
            val bottom = if (hasNote) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            CompositionLocalProvider(LocalSafeAreaInsets provides PaddingValues(bottom = bottom)) {
                Box(Modifier.fillMaxSize()) { flow.Step(step, container) }
            }
        }
        AccountDeletionReceiptNote(flow.authStore, Modifier.navigationBarsPadding())
    }
}

@Composable
private fun OnboardingFlowModel.Step(shown: OnboardingStep, container: AppContainer) = when (shown) {
    OnboardingStep.welcome -> WelcomeStep(onNext = this::advanceFromWelcome)
    OnboardingStep.serverURL -> ServerURLStep(container, onContinue = this::handleServerURLContinue)
    OnboardingStep.auth -> {
        LaunchedEffect(Unit) { probeIfNeeded() }
        ServerAuthStep(
            authStore, container.configuredServer, registrationEnabled, setupRequired, oidcStatus, webLoginAvailability,
            onChangeServer = this::goToServerURL,
        )
    }
    OnboardingStep.checkingCompletion -> CompletionLookupStep()
    OnboardingStep.completionUnavailable -> CompletionUnavailableStep(onRetry = this::resolvePostAuthenticationRoute)
    OnboardingStep.done -> LoadingHandoffView()
}

/** Nobody answered whether the setup is done. The app says so and offers the one thing that helps. */
@Composable
internal fun CompletionUnavailableStep(onRetry: () -> Unit) = HLEmptyState(
    "arrow.clockwise.circle", localizedString("onboarding.route.unavailable.title"), Modifier.padding(horizontal = HLSpace.xl),
    localizedString("onboarding.route.unavailable.body"),
) { HLButton(HLControlWord.retry.text, Modifier.testTag("onboarding.route.retry"), variant = HLButton.Variant.secondary, action = onRetry) }

/** The way back and the progress. The row keeps its height without a button, so nothing jumps. */
@Composable
private fun OnboardingFlowModel.RouteChrome() = Column(Modifier.statusBarsPadding()) {
    Box(Modifier.padding(start = HLSpace.lg, top = HLSpace.lg, end = HLSpace.lg).fillMaxWidth().height(44.dp), Alignment.CenterStart) {
        if (canGoBack) HLIconButton("chevron.left", localizedString("onboarding.back"), Modifier.testTag("onboarding.backButton"), action = { goBack() })
    }
    ProgressIndicator(routeProgress)
}

@Composable
private fun ProgressIndicator(progress: RouteProgress) {
    val fraction = animateFloatAsState(
        progress.fraction.toFloat(), hlAnimation(swiftUISpring(response = 0.3, dampingFraction = 0.85, visibilityThreshold = 0.001f)), label = "progress",
    )
    Box(
        Modifier.padding(start = HLSpace.xl, top = HLSpace.sm, end = HLSpace.xl).fillMaxWidth().height(4.dp).background(HLColor.surface, Capsule)
            .clearAndSetSemantics {
                testTag = "onboarding.progress"
                contentDescription = progress.label
                stateDescription = progress.value
            },
    ) {
        // The width is read in the layout, so the bar grows without a composition.
        Box(
            Modifier.layout { measurable, constraints ->
                val width = (constraints.maxWidth * fraction.value.coerceIn(0f, 1f)).roundToInt() // allowed: a width in pixels
                val bar = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                layout(bar.width, bar.height) { bar.place(0, 0) }
            }.fillMaxHeight().background(HLText.primary, Capsule),
        )
    }
}

/** For the moment until the app itself is there. */
@Composable
private fun LoadingHandoffView() = Column(
    Modifier.fillMaxSize(),
    Arrangement.spacedBy(HLSpace.md, Alignment.CenterVertically),
    Alignment.CenterHorizontally,
) {
    ProgressView(controlSize = ControlSize.large)
    Text(localizedString("Preparing HealthLog…"), font = Font.hlSubhead, foregroundStyle = HLText.secondary)
}

// omitted: consumeInviteTokenIfPresent: no link can bring an invite into this app, see ServerAuthStep.kt
// omitted: includesHealthKit, deviceLocalSetupState, advanceFromHealthKit, advanceFromNotifications, advanceFromAISource, advanceFromAnamnesis: the steps behind the sign-in, with their package
// omitted: finishOnboarding, stampOnboardingComplete, askRelayQuestionInFlow: nobody walks the setup here, so nothing is marked as walked
// omitted: fallbackDraft: there is always a container
// omitted: resumePostAuthenticationRouteIfNeeded: onAppear
// omitted: HealthKitPermissionStep, NotificationsPermissionStep, AISourceStep, AnamnesisStep, BaselineProfileStep: the steps after the sign-in come with their packages
