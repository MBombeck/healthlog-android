package dev.healthlog.android.screens.onboarding

import androidx.compose.runtime.Composable
import dev.healthlog.android.designsystem.localizedString

/**
 * The `profile` screen of "someone I look after" and "both": one sentence and
 * Continue. Continue answers the flow's `confirm` step, so the flow never ends
 * unconfirmed. The managed profile is created later on the web and stays an open
 * row of the setup card until then.
 */
@Composable
internal fun SetupProfileStep(isWorking: Boolean, onContinue: () -> Unit) = SetupStepScaffold(
    symbol = "person.badge.plus",
    title = localizedString("setup.profile.title"),
    message = localizedString("setup.profile.body"),
    isWorking = isWorking,
    onContinue = onContinue,
    content = null,
)
