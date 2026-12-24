package dev.healthlog.android.screens.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HlSheetPresentation
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.models.SetupState
import dev.healthlog.android.repositories.SetupRepository
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.SetupFlowModel
import dev.healthlog.android.util.Task

object SetupCardHost {
    /** Whether "Continue setting up" has a native screen to open. */
    fun resumesNatively(person: SetupState.Person, includesHealthKit: Boolean): Boolean =
        SetupFlowPlan.entryScreen(person = person, includesHealthKit = includesHealthKit, owesDeviceScreens = false) != null
}

/**
 * The setup card with its ways out, for the start page. Draws nothing unless the
 * server lists the feature and says the card shows. "Continue setting up" opens
 * the setup flow at the server's current step.
 */
@Composable
fun SetupCardHost(
    container: AppContainer,
    permissions: OnboardingPermissions,
    modifier: Modifier = Modifier,
    openWeb: (String) -> Unit,
    openPage: (SetupTaskRoute) -> Unit,
) {
    val store = container.setupStore
    val person = store.card ?: return
    val includesHealthKit = container.healthKitAvailability.onboardingIncludesHealthKitStep
    var flow by remember { mutableStateOf<SetupFlowModel?>(null) }
    fun close() {
        flow = null
        Task { store.refresh() }
    }
    fun resume() {
        val state = store.state ?: return
        val model = SetupFlowModel(transport = SetupRepository(container.api), includesHealthKit = includesHealthKit)
        Task { if (model.begin(state = state, owesDeviceScreens = false)) flow = model }
    }
    val performer = SetupTaskPerformer(onResumeFlow = ::resume, openWeb = openWeb, openPage = openPage)
    SetupCard(
        rows = SetupTaskPresentation.rows(person.tasks, resumesNatively = SetupCardHost.resumesNatively(person, includesHealthKit)),
        modifier = modifier,
        isHiding = store.isDismissing,
        hideFailure = store.dismissFailure,
        onOpen = { row ->
            store.noteTaskOpened()
            performer.perform(row.route)
        },
        onHide = { Task { store.setCardDismissed(true) } },
    )
    Sheet(flow, onDismiss = ::close) { model ->
        HlSheetPresentation(HLSheetSize.Cover)
        SetupFlowView(model, container, permissions, onFinished = ::close, onClose = ::close)
    }
}

/** Keeps the state behind the card current: once when the page appears, and again on return from where a row led. */
@Composable
fun SetupCardReads(container: AppContainer) {
    LaunchedEffect(container) { container.setupStore.refresh() }
    LifecycleResumeEffect(container) {
        Task { container.setupStore.refreshIfTaskWasOpened() }
        onPauseOrDispose {}
    }
}
