package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlFocusOnSettle
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.auth.ChangePasswordValidation
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.ChangePasswordOutcome

/** The old password, the new one twice. The sheet stays open, so the person reads that the other sessions have ended. */
@Composable
fun ChangePasswordSheet(container: AppContainer) {
    val store = container.accountSecurityStore
    var current by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val currentFocused = remember { FocusRequester() }
    val edited: () -> Unit = { if (store.outcome != null) store.clearOutcome() }
    HLSheetScaffold(
        localizedString("settings.security.password.title"),
        action = HLSheetAction.confirm(localizedString("settings.security.password.submit"), isEnabled = !store.isSaving) {
            store.changePassword(current = current, new = newPassword, confirm = confirm)
            if (store.outcome == ChangePasswordOutcome.Success) {
                current = ""
                newPassword = ""
                confirm = ""
            }
            false
        },
    ) {
        HlFocusOnSettle(currentFocused)
        HLPage {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                PlateField(localizedString("settings.security.password.current"), current, { current = it; edited() }, PlateKind.password, Modifier.focusRequester(currentFocused))
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                    PlateField(localizedString("settings.security.password.new"), newPassword, { newPassword = it; edited() }, PlateKind.newPassword)
                    Text(localizedString("settings.security.password.hint"), HLTextRole.footnote)
                }
                PlateField(localizedString("settings.security.password.confirm"), confirm, { confirm = it; edited() }, PlateKind.newPassword)
            }
            store.outcome?.let { Outcome(container, it) }
        }
    }
}

@Composable
private fun Outcome(container: AppContainer, outcome: ChangePasswordOutcome) = when (outcome) {
    is ChangePasswordOutcome.Success -> Column(Modifier.testTag("security.password.success"), Arrangement.spacedBy(HLSpace.xs)) {
        HLBadge(localizedString("settings.security.password.updated"), icon = "checkmark.circle.fill", tone = HLBadge.Tone.success, form = HLBadge.Form.text)
        Text(localizedString("settings.security.password.otherSessionsEnded"), HLTextRole.rowSubtitle)
    }
    is ChangePasswordOutcome.Validation -> Refusal(
        localizedString(if (outcome.failure == ChangePasswordValidation.Failure.mismatch) "settings.security.password.mismatch" else "settings.security.password.incomplete"),
    )
    is ChangePasswordOutcome.WrongCurrentPassword -> Refusal(localizedString("settings.security.password.wrongCurrent"))
    is ChangePasswordOutcome.StepUpRequired -> {
        Column(Modifier.testTag("security.password.stepUp"), Arrangement.spacedBy(HLSpace.xs)) {
            HLRowTitle(localizedString("settings.security.stepUp.title"))
            Text(localizedString("settings.security.stepUp.body"), HLTextRole.rowSubtitle)
        }
        WebSecurityRow(container, "security.password.stepUpLink", localizedString("settings.security.stepUp.openWeb"))
    }
    is ChangePasswordOutcome.Failure -> Refusal(outcome.message)
}

@Composable
private fun Refusal(message: String) = RedLine(message, Modifier.testTag("security.password.error"), HLTextRole.prose.font)

// inlined: HLSettingsActionRow: WebSecurityRow
// inlined: HLSpace.md 1 of 2, HLRadius.sm 0 of 1: hlFieldPlate in PlateField
// inlined: font hlSubhead 1 of 2: Refusal says the words of the app and those of the server
