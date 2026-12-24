package dev.healthlog.android.screens.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.localizedString

/** Settings, Account: "Show the setup card again". Lifts the hide of the whole account, so it shows on every device while rows are open. */
@Composable
fun SetupCardShowAgainRow(isWorking: Boolean = false, failed: Boolean = false, action: () -> Unit) = HLSettingsActionRow(
    localizedString("setup.card.showAgain"),
    HLSettingsActionRow.Presents.confirm,
    Modifier.testTag("settings.account.showSetupCardRow"),
    icon = "checklist",
    subtitle = localizedString(if (failed) "setup.card.showAgain.failed" else "setup.card.showAgain.detail"),
    enabled = !isWorking,
    action = action,
)
