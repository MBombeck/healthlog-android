package dev.healthlog.android.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.LocalSyncState
import dev.healthlog.android.designsystem.NavigationStack
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.repositories.runOnce
import dev.healthlog.android.screens.documents.DocumentIntake
import dev.healthlog.android.screens.documents.DocumentIntakeLaunchers
import dev.healthlog.android.screens.documents.LocalDocumentIntake
import dev.healthlog.android.screens.onboarding.MedicalDisclaimerAckSheet
import dev.healthlog.android.screens.onboarding.MfaEnrollmentDestination
import dev.healthlog.android.screens.onboarding.MfaEnrollmentGateSheet
import dev.healthlog.android.screens.onboarding.OnboardingFlow
import dev.healthlog.android.screens.onboarding.ServerURLStep
import dev.healthlog.android.screens.personalrecords.CelebrationOverlay
import dev.healthlog.android.screens.settings.sub.MedicalSourcesScreen
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.DisclaimerAckStore
import dev.healthlog.android.stores.MfaEnrollmentGateStore
import dev.healthlog.android.stores.authenticatedRouteOwner
import dev.healthlog.android.stores.resetNavigationForSignOut
import dev.healthlog.android.stores.resolveSealedEnvironment
import dev.healthlog.android.stores.revalidateDoseStateOnOpen
import dev.healthlog.android.stores.warmCachesAfterLaunch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

object RootView {
    /** What the window shows. Swift nests a `switch` and an `if` chain, the order is the same. */
    enum class Content {
        loading,
        onboarding,

        /** Signed in without an address: the question comes before the app. */
        serverAddress,
        disclaimer,
        mfaEnrollment,
        shell,
    }

    fun content(container: AppContainer): Content = when (val phase = container.authStore.phase) {
        is AuthStore.Phase.Unknown -> Content.loading
        is AuthStore.Phase.Unauthenticated, is AuthStore.Phase.Authenticating -> Content.onboarding
        is AuthStore.Phase.Authenticated -> when {
            needsServerAddressGate(phase, hasServerAddress = container.backendAvailability.hasServerAddress) -> Content.serverAddress
            needsDisclaimerGate(container) -> Content.disclaimer
            needsMfaEnrollmentGate(container) && container.environment.baseURL != null -> Content.mfaEnrollment
            else -> Content.shell
        }
    }

    /** Before the sign-in the setup asks for the address itself. */
    fun needsServerAddressGate(phase: AuthStore.Phase, hasServerAddress: Boolean): Boolean = !hasServerAddress && phase is AuthStore.Phase.Authenticated

    /** The second factor the server demands wins. */
    private fun needsDisclaimerGate(container: AppContainer): Boolean = !container.mfaEnrollmentGateStore.isEnforcedByServer &&
        DisclaimerAckStore.shouldGate(container.disclaimerAckStore.hasLoaded, container.disclaimerAckStore.isAcknowledged)

    private fun needsMfaEnrollmentGate(container: AppContainer): Boolean =
        MfaEnrollmentGateStore.shouldGate(container.mfaEnrollmentGateStore.hasLoaded, container.mfaEnrollmentGateStore.isEnforcedByServer)
}

/** The one place that decides between the setup, a page that has to be answered first, and the app. */
@Composable
fun RootView(container: AppContainer, intake: DocumentIntake = rememberIntake(container)) = CompositionLocalProvider(LocalSyncState provides container.syncStateStore) {
    val foreground = remember(container) { ForegroundCoordinator(container) }
    val lock = remember(container) { AppLock(container) }
    // Above the lock: it takes the pages away while the person is in the browser or in Health Connect, and the answer has to arrive all the same.
    val permissions = rememberOnboardingPermissions(container, lock)
    DocumentIntakeLaunchers(intake)
    LaunchedEffect(container) {
        // The Keystore may have given no answer when the process started.
        container.resolveSealedEnvironment()
        container.authStore.bootstrap()
        // Without a session every one of these requests would be refused.
        if (container.authStore.phase is AuthStore.Phase.Authenticated) container.warmCachesAfterLaunch()
    }
    // `.task(id: phaseKey)`
    val phaseKey = container.authStore.phase::class
    OnChange(phaseKey) { _, _ ->
        foreground.retire()
        // An answer for whoever was here before tells the next person nothing.
        permissions.connection.invalidate()
    }
    LaunchedEffect(phaseKey) {
        // Today's doses first.
        container.revalidateDoseStateOnOpen()
        if (container.authStore.phase is AuthStore.Phase.Unauthenticated) container.appRouter.resetNavigationForSignOut()
        if (container.authStore.phase !is AuthStore.Phase.Authenticated) return@LaunchedEffect
        loadProfileOnAuthenticationIfNeeded(container)
        refreshLaunchGatesIfReady(container)
    }
    // `scenePhase == .active`
    LifecycleResumeEffect(foreground) {
        foreground.begin()
        onPauseOrDispose {}
    }
    CompositionLocalProvider(LocalDocumentIntake provides intake) {
        LockedContent(container, lock) {
            RootContent(container, permissions)
            Celebration(container)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun RootContent(container: AppContainer, permissions: PhoneOnboardingPermissions) {
    fun <T> fade(): FiniteAnimationSpec<T> = tween(300, easing = EaseInOut)
    val alpha = hlAnimation(fade<Float>())
    val offset = hlAnimation(fade<IntOffset>())
    AnimatedContent(
        targetState = RootView.content(container),
        // An identifier of iOS is there for every tool that reads the screen, also in a released app.
        modifier = Modifier.fillMaxSize().background(HLColor.background).semantics { testTagsAsResourceId = true },
        transitionSpec = {
            // The setup also moves in from the lower edge, and out again.
            val enter = if (targetState == RootView.Content.onboarding) fadeIn(alpha) + slideInVertically(offset) { it } else fadeIn(alpha)
            val exit = if (initialState == RootView.Content.onboarding) fadeOut(alpha) + slideOutVertically(offset) { it } else fadeOut(alpha)
            ContentTransform(enter, exit, sizeTransform = null)
        },
        label = "root",
    ) { shown ->
        when (shown) {
            RootView.Content.loading -> LoadingScreen()
            RootView.Content.onboarding -> OnboardingFlow(container, permissions)
            RootView.Content.serverAddress -> ServerAddressGate(container)
            RootView.Content.disclaimer -> DisclaimerGate(container)
            RootView.Content.mfaEnrollment -> MfaEnrollmentGate(container)
            RootView.Content.shell -> AuthenticatedShell(container, permissions)
        }
    }
}

@Composable
private fun rememberIntake(container: AppContainer): DocumentIntake {
    val context = LocalContext.current.applicationContext
    return remember(container) { DocumentIntake(container, context) }
}

/** A new record, over every page. Behind the lock with everything else: it names a value. */
@Composable
private fun Celebration(container: AppContainer) {
    val coordinator = container.overview.celebrationCoordinator
    // What it says stays while it fades.
    var last by remember { mutableStateOf(coordinator.current) }
    if (coordinator.current != null) last = coordinator.current
    AnimatedVisibility(coordinator.current != null, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
        last?.let { CelebrationOverlay(it, container.settingsStore.unitPreferences, coordinator::dismiss) }
    }
}

/** Both share one read of the account. */
private suspend fun loadProfileOnAuthenticationIfNeeded(container: AppContainer) {
    if (container.settingsStore.profile != null) return
    coroutineScope {
        launch { container.settingsStore.load() }
        launch { container.moduleGate.load() }
    }
}

/** None waits for another: on a slow server the second factor would push a used app aside. */
private suspend fun refreshLaunchGatesIfReady(container: AppContainer) = coroutineScope {
    launch { container.disclaimerAckStore.refresh() }
    launch { container.mfaEnrollmentGateStore.refresh() }
    launch { container.onboardingTourStore.refresh(owner = container.authStore.authenticatedRouteOwner) }
}

@Composable
private fun ServerAddressGate(container: AppContainer) {
    val insets = WindowInsets.systemBars.asPaddingValues()
    CompositionLocalProvider(LocalSafeAreaInsets provides PaddingValues(top = insets.calculateTopPadding(), bottom = insets.calculateBottomPadding())) {
        ServerURLStep(container, onContinue = {}, notice = localizedString("onboarding.serverurl.recovery.notice"))
    }
}

/** From `RootView+DisclaimerGate.swift`. */
@Composable
private fun DisclaimerGate(container: AppContainer) {
    val store = container.disclaimerAckStore
    val path = remember { mutableStateListOf<Any>() }
    NavigationStack(
        path,
        root = {
            MedicalDisclaimerAckSheet(
                onAcknowledge = { store.acknowledge() },
                isSubmitting = store.isAcknowledging,
                errorMessage = store.error?.userFacingDescription,
                onOpenSources = { if (path.isEmpty()) path += Unit },
            )
        },
        destination = { MedicalSourcesScreen(onBack = { path.pop() }) },
    )
}

/** From `RootView+MfaEnrollmentGate.swift`. */
@Composable
private fun MfaEnrollmentGate(container: AppContainer) {
    val store = container.mfaEnrollmentGateStore
    val baseURL = container.environment.baseURL ?: return
    MfaEnrollmentGateSheet(
        destination = MfaEnrollmentDestination.current(baseURL),
        requiredSince = store.requiredSinceDueAt,
        isRechecking = store.isRechecking,
        recheckFoundNoFactor = store.recheckFoundNoFactor,
        // What waited while the requests were held goes out now.
        onRecheck = { userInitiated -> if (store.recheck(userInitiated)) container.outboxReplay.runOnce() },
        onSignOut = { container.authStore.logout() },
    )
}

@Composable
internal fun LoadingScreen() = Box(Modifier.fillMaxSize(), Alignment.Center) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md), horizontalAlignment = Alignment.CenterHorizontally) {
        Image("heart.text.square.fill", font = Font.hlIcon(HLIconSize.cover, Font.Weight.bold), foregroundStyle = HLText.primary)
        ProgressView()
    }
}
