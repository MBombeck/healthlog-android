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
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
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
import dev.healthlog.android.designsystem.hlOnboardingColumn
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.swiftUISpring
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.DeviceLocalSetupState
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
import dev.healthlog.android.stores.hasEverRequestedHealthData
import dev.healthlog.android.stores.knowServerCapabilities
import dev.healthlog.android.stores.onboardingIncludesHealthKitStep
import dev.healthlog.android.stores.webLoginAvailability
import dev.healthlog.android.util.Task
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.withTimeoutOrNull

/** What `OnboardingFlow` does. Its state is the draft of the container. */
internal class OnboardingFlowModel(internal val container: AppContainer, private val permissions: OnboardingPermissions) {
    val authStore: AuthStore get() = container.authStore
    val draft: OnboardingDraftStore get() = container.onboardingDraft

    /** Differs from the step only where that step makes no sense, see [OnboardingFlowRoute.resolveStep]. */
    val resolvedStep: OnboardingStep
        get() = OnboardingFlowRoute.resolveStep(step, hasServerAddress = container.backendAvailability.hasServerAddress, phase = authStore.phase)

    /** False on a phone that cannot run Health Connect. */
    val includesHealthKit: Boolean
        get() = container.onboardingIncludesHealthKitStep

    val canGoBack: Boolean
        get() = OnboardingFlowRoute.previousStep(from = resolvedStep, setupScope = setupScope, includesHealthKit = includesHealthKit) != null

    val routeProgress: RouteProgress
        get() = OnboardingFlowRoute.progress(resolvedStep, setupScope = setupScope, includesHealthKit = includesHealthKit)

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
        OnboardingFlowRoute.previousStep(from = resolvedStep, setupScope = setupScope, includesHealthKit = includesHealthKit)?.let { step = it }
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
        val owner: PostAuthenticationRouteInput.Owner? = authStore.authenticatedRouteOwner
        if (owner == null) {
            // Nobody to ask about, so nobody could answer. The whole walk stays the floor; it never opens the app.
            enter(PostAuthenticationSetupScope.full)
            return
        }
        val store = container.onboardingTourStore
        routeResolution?.cancel()
        advance(to = OnboardingStep.checkingCompletion)
        routeResolution = Task {
            // What the server offers decides whether the page of Health Connect is on the way. Unknown, it would lead to a connection that cannot come about.
            withTimeoutOrNull(5.seconds) { container.knowServerCapabilities() }
            store.refresh(owner = owner)
            if (authStore.authenticatedRouteOwner != owner) return@Task
            // Not settled: the answer was thrown away.
            val answer = store.resolution ?: return@Task
            val route = PostAuthenticationRouteResolver.resolve(server = answer, cache = store.evidence)
            // A server from 1.50 on says itself where the setup stands.
            if (enterServerSetupIfOwed(accountRoute = route, owner = owner)) return@Task
            if (authStore.authenticatedRouteOwner != owner) return@Task
            follow(route)
        }
    }

    /** Swift: `apply(_:)`. Whether the account is done says nothing about this phone, so the phone is asked for its own half. */
    private fun follow(route: PostAuthenticationRoute) = when (route) {
        PostAuthenticationRoute.authenticatedShell ->
            enter(PostAuthenticationRouteResolver.setupScope(accountSetupComplete = true, deviceLocalSetup = deviceLocalSetupState()))
        PostAuthenticationRoute.setup -> enter(PostAuthenticationSetupScope.full)
        PostAuthenticationRoute.retryCompletionLookup -> advance(to = OnboardingStep.completionUnavailable)
    }

    /** The scope the bar measures and the page that is shown come from one decision. */
    fun enter(scope: PostAuthenticationSetupScope) {
        setupScope = scope
        when (scope) {
            PostAuthenticationSetupScope.none -> {
                advance(to = OnboardingStep.done)
                authStore.completeOnboarding()
            }
            PostAuthenticationSetupScope.deviceLocalOnly, PostAuthenticationSetupScope.full ->
                advance(to = OnboardingFlowRoute.firstPostAuthenticationStep(includesHealthKit = includesHealthKit))
        }
    }

    fun deviceLocalSetupState(): DeviceLocalSetupState = OnboardingFlowRoute.deviceLocalSetupState(
        includesHealthKit = includesHealthKit,
        healthKitRequested = container.hasEverRequestedHealthData,
        notificationPermissionOpen = if (includesHealthKit) null else permissions.notificationPermissionIsOpen,
    )

    fun advance(to: OnboardingStep) {
        step = to
    }

    fun advanceFromHealthKit() = advance(to = OnboardingStep.notifications)

    fun advanceFromNotifications() {
        // The account answered the rest where it was set up. It is complete there already, so nothing is stamped.
        if (setupScope == PostAuthenticationSetupScope.deviceLocalOnly) {
            advance(to = OnboardingStep.done)
            authStore.completeOnboarding()
            return
        }
        advance(to = OnboardingStep.aiSource)
    }

    fun advanceFromAISource() = advance(to = OnboardingStep.anamnesis)

    fun advanceFromAnamnesis() = advance(to = OnboardingStep.baselineProfile)

    /** The end of the walk: from here on the app itself is shown. */
    fun finishOnboarding() {
        advance(to = OnboardingStep.done)
        authStore.completeOnboarding()
        stampOnboardingComplete()
    }

    /** Tells the server, so a reinstall, another device and the browser know it too. Only for somebody who walked the setup here. */
    private fun stampOnboardingComplete() {
        val store = container.onboardingTourStore
        if (store.isCompleted) return
        // On the scope of the app: this page is gone in the same moment.
        Task { store.markCompleted(owner = authStore.authenticatedRouteOwner) }
    }
}

/** From the welcome over the address of the server to the signed-in account. */
@Composable
fun OnboardingFlow(container: AppContainer, permissions: OnboardingPermissions, modifier: Modifier = Modifier) {
    val flow = remember(container, permissions) { OnboardingFlowModel(container, permissions) }
    LaunchedEffect(flow) { flow.onAppear() }
    OnChange(container.authStore.phase) { _, newPhase -> flow.handlePhase(newPhase) }
    BackHandler(enabled = flow.canGoBack) { flow.goBack() }
    Column(modifier.fillMaxSize().background(HLColor.background)) {
        // The setup of the server brings its own bar and its own progress.
        if (flow.resolvedStep != OnboardingStep.serverSetup) flow.RouteChrome()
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
                Box(Modifier.fillMaxSize()) { flow.Step(step, container, permissions) }
            }
        }
        // Once, after an account was deleted.
        AccountDeletionReceiptNote(flow.authStore, Modifier.navigationBarsPadding())
    }
}

@Composable
private fun OnboardingFlowModel.Step(shown: OnboardingStep, container: AppContainer, permissions: OnboardingPermissions) = when (shown) {
    OnboardingStep.welcome -> WelcomeStep(onNext = this::advanceFromWelcome)
    OnboardingStep.serverURL -> ServerURLStep(container, onContinue = this::handleServerURLContinue)
    OnboardingStep.auth -> {
        LaunchedEffect(Unit) { probeIfNeeded() }
        ServerAuthStep(
            authStore, container.configuredServer, registrationEnabled, draft.inviteToken, setupRequired, oidcStatus, webLoginAvailability,
            onChangeServer = this::goToServerURL,
        )
    }
    OnboardingStep.checkingCompletion -> CompletionLookupStep()
    OnboardingStep.completionUnavailable -> CompletionUnavailableStep(onRetry = this::resolvePostAuthenticationRoute)
    OnboardingStep.healthKit -> HealthKitPermissionStep(container, permissions, onNext = this::advanceFromHealthKit, onSkip = this::advanceFromHealthKit)
    OnboardingStep.notifications -> NotificationsPermissionStep(permissions, onNext = this::advanceFromNotifications, onSkip = this::advanceFromNotifications)
    OnboardingStep.aiSource -> AISourceStep(container, onNext = this::advanceFromAISource, onSkip = this::advanceFromAISource)
    OnboardingStep.anamnesis -> AnamnesisStep(container, onNext = this::advanceFromAnamnesis, onSkip = this::advanceFromAnamnesis)
    OnboardingStep.baselineProfile -> BaselineProfileStep(container, onNext = this::finishOnboarding, onSkip = this::finishOnboarding)
    OnboardingStep.serverSetup -> ServerSetupStep(permissions)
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
private fun OnboardingFlowModel.RouteChrome() = Column(Modifier.statusBarsPadding().hlOnboardingColumn()) {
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

// omitted: consumeInviteTokenIfPresent: every server is somebody's own, so no address of an invite opens this app; a pasted or scanned one goes through ServerURLStep
// omitted: askRelayQuestionInFlow: the app has no push from the server, so there is nothing to ask
// omitted: fallbackDraft: there is always a container
// inlined: resumePostAuthenticationRouteIfNeeded: onAppear
