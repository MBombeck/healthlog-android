package dev.healthlog.android.screens.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLIconButton
import dev.healthlog.android.designsystem.HLInlineProgress
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlOnboardingColumn
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ProfilePatch
import dev.healthlog.android.models.SetupAnswer
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.SetupFlowModel
import dev.healthlog.android.util.Task

/**
 * The setup flow as the server resolved it (server 1.50.0): the segments as the
 * progress display, one native screen per screen id the app knows, each answer
 * written before the next screen shows. Used after the sign-in and from
 * "Continue setting up" on the setup card.
 */
@Composable
fun SetupFlowView(
    model: SetupFlowModel,
    container: AppContainer,
    permissions: OnboardingPermissions,
    /** The flow reached its end, or has no further screen on this device. */
    onFinished: () -> Unit,
    /** Null where the flow cannot be left: the first run after the sign-in. */
    onClose: (() -> Unit)? = null,
) {
    OnChange(model.isFinished) { _, finished -> if (finished) onFinished() }
    BackHandler(enabled = model.canGoBack || onClose != null) { if (model.canGoBack) model.goBack() else onClose?.invoke() }
    // Over the start page it is a window of its own, which learns of the bars of the system only after its first picture.
    val top = WindowInsets.statusBars.union(WindowInsets(top = LocalSafeAreaInsets.current.calculateTopPadding()))
    Column(Modifier.testTag("setup.flow").fillMaxSize().background(HLColor.background).windowInsetsPadding(top)) {
        Row(
            Modifier.hlOnboardingColumn().heightIn(min = HLLayout.rowMinHeight).padding(horizontal = HLLayout.pageMargin),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (model.canGoBack) HLIconButton("chevron.left", localizedString("onboarding.back"), Modifier.testTag("setup.flow.back"), action = model::goBack)
            Spacer(Modifier.weight(1f))
            if (onClose != null) HLIconButton("xmark", localizedString("setup.flow.later"), Modifier.testTag("setup.flow.close"), action = onClose)
        }
        val screen = model.screen
        val person = model.state?.person
        if (screen != null && person != null) {
            SetupSegmentBar(
                segments = model.progress,
                position = SetupFlowPlan.position(person = person, current = screen).position,
                modifier = Modifier.hlOnboardingColumn().padding(horizontal = HLLayout.pageMargin),
            )
        }
        if (model.error != null) {
            // The answer did not arrive: the screen stays and says so.
            Text(
                localizedString("setup.flow.failed"), HLTextRole.note,
                Modifier.hlOnboardingColumn().padding(start = HLLayout.pageMargin, top = HLLayout.rowGap, end = HLLayout.pageMargin).testTag("setup.flow.failed"),
                status = HLColor.statusBad, multilineTextAlignment = TextAlign.Center,
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            if (screen != null) key(screen) { model.Step(screen, container, permissions) } else HLInlineProgress()
        }
    }
}

@Composable
private fun SetupFlowModel.Step(screen: SetupFlowPlan.NativeScreen, container: AppContainer, permissions: OnboardingPermissions) = when (screen) {
    SetupFlowPlan.NativeScreen.who -> SetupWhoStep(answered = ledger.needs.recordTarget, isWorking = isWorking) { send(SetupAnswer.Who(recordTarget = it)) }
    SetupFlowPlan.NativeScreen.areas -> SetupAreasStep(
        answered = ledger.needs.areas,
        isWorking = isWorking,
        onContinue = { send(SetupAnswer.Areas(it)) },
        onSkip = { send(SetupAnswer.Skipped(step = screen.rawValue)) },
    )
    SetupFlowPlan.NativeScreen.units -> SetupUnitsStep(
        needs = ledger.needs,
        displayName = container.settingsStore.profile?.displayName.orEmpty(),
        isWorking = isWorking,
        onContinue = { answer -> Task { submitUnits(answer, container) } },
        onSkip = { send(SetupAnswer.Skipped(step = screen.rawValue)) },
    )
    SetupFlowPlan.NativeScreen.profile -> SetupProfileStep(isWorking = isWorking) { send(SetupAnswer.Confirm(managedRecordId = null)) }
    SetupFlowPlan.NativeScreen.sources -> HealthKitPermissionStep(
        container, permissions,
        // The server knows no Health Connect among its sources yet, and a name that is another source's would be a false answer.
        // The step is answered either way, and which phone sends the server sees by itself.
        onNext = { send(SetupAnswer.Sources(emptyList())) },
        onSkip = { send(SetupAnswer.Skipped(step = screen.rawValue)) },
    )
    SetupFlowPlan.NativeScreen.reminders -> NotificationsPermissionStep(
        permissions,
        onNext = { send(SetupAnswer.Reminders) },
        onSkip = { send(SetupAnswer.Skipped(step = screen.rawValue)) },
    )
    // Listed by the server only while a provider can serve the Coach.
    SetupFlowPlan.NativeScreen.ai -> AISourceStep(
        container,
        onNext = { send(SetupAnswer.Ai) },
        onSkip = { send(SetupAnswer.Skipped(step = screen.rawValue)) },
    )
}

/** Swift: `submit(_:)` of the view. */
private fun SetupFlowModel.send(answer: SetupAnswer) {
    Task { submit(answer) }
}

/** The name goes through the profile, the rest through the answers, which write the same columns of the account as the settings do. */
private suspend fun SetupFlowModel.submitUnits(answer: SetupUnitsStep.Answer, container: AppContainer) {
    val store = container.settingsStore
    if (answer.displayName.isNotEmpty() && answer.displayName != store.profile?.displayName.orEmpty()) {
        store.updateProfile(ProfilePatch(displayName = RecordPatchField.Set(answer.displayName)))
    }
    submit(SetupAnswer.Units(unitPreference = answer.unitPreference.rawValue, glucoseUnit = answer.glucoseUnit?.serverValue, timezone = answer.timezone))
}

// omitted: apple-health: see the step of the sources
