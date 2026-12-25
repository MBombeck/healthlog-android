package dev.healthlog.android.screens.notifications

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLButtonPair
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLIconTextRow
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.util.Task

/**
 * What the forms of ntfy, Telegram, webhook and e-mail share: the switch on
 * top, the fields while it is on, "Save" with "Test" beside it, and what came
 * of either. The fields hold what is stored once, then what is typed.
 */
@Composable
internal fun ServiceChannelCard(
    /** `ntfy`, `telegram`, `webhook`, `email`, as the keys and the identifiers name it. */
    channel: String,
    title: String,
    enableTitle: String,
    enabled: Boolean,
    onEnable: (Boolean) -> Unit,
    isWorking: Boolean,
    /** What is missing before it can be saved. */
    invalid: String?,
    onSave: suspend () -> Unit,
    /** True when the test arrived. */
    onTest: suspend () -> Boolean,
    testSucceeded: Boolean,
    error: String?,
    description: String? = null,
    testFailure: (@Composable () -> Unit)? = null,
    canTest: Boolean = true,
    sentText: String = localizedString("notifications.channel.test.sent"),
    fields: @Composable () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val save = @Composable {
        HLButton(
            localizedString("notifications.channel.save"), Modifier.testTag("notifications.$channel.saveButton"), variant = HLButton.Variant.secondary,
            isLoading = isWorking, enabled = !isWorking && invalid == null,
        ) { Task { onSave() } }
    }
    HLCard(title, Modifier.testTag("notifications.$channel.card")) {
        HLSettingsToggleRow(enableTitle, description, enabled, onEnable, accessibilityID = "notifications.$channel.enableToggle")
        if (enabled) {
            fields()
            invalid?.let { Text(it, HLTextRole.rowStatus, Modifier.testTag("notifications.$channel.validation"), HLColor.statusBad) }
            HLButtonPair(
                primary = { save() },
                secondary = {
                    HLButton(
                        localizedString("notifications.channel.test"), Modifier.testTag("notifications.$channel.testButton"), systemImage = "paperplane",
                        variant = HLButton.Variant.secondary, isLoading = isWorking, enabled = !isWorking && canTest,
                    ) { Task { if (onTest()) haptics.performHapticFeedback(HapticFeedbackType.Confirm) } }
                },
            )
        } else {
            save()
        }
        if (testSucceeded) {
            HLIconTextRow("checkmark.seal.fill", sentText, Modifier.testTag("notifications.$channel.testOk").semantics(mergeDescendants = true) {})
        }
        testFailure?.invoke()
        error?.let { Text(it, HLTextRole.rowStatus, Modifier.testTag("notifications.$channel.error"), HLColor.statusBad) }
    }
}
