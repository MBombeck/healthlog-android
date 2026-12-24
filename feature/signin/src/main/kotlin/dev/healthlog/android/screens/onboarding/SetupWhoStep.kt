package dev.healthlog.android.screens.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.localizedString

object SetupWhoStep {
    /** The server's record targets, in its order. */
    val targets = listOf("me", "someone-else", "both")

    /** The key of the text. */
    fun title(`for`: String): String = when (`for`) {
        "someone-else" -> "setup.who.someoneElse"
        "both" -> "setup.who.both"
        else -> "setup.who.me"
    }

    fun hint(`for`: String): String? = when (`for`) {
        "someone-else" -> "setup.who.someoneElse.hint"
        "both" -> "setup.who.both.hint"
        else -> null
    }
}

/** Whose record this is. Nothing is chosen up front; the answer pins the segments of the flow on the server. */
@Composable
internal fun SetupWhoStep(answered: String?, isWorking: Boolean, onContinue: (String) -> Unit) {
    var selection by rememberSaveable { mutableStateOf(answered) }
    SetupStepScaffold(
        symbol = "person.2",
        title = localizedString("setup.who.title"),
        message = localizedString("setup.who.body"),
        isWorking = isWorking,
        canContinue = selection != null,
        onContinue = { selection?.let(onContinue) },
    ) {
        HLCard(layout = HLCardLayout.rows) {
            for (target in SetupWhoStep.targets) {
                key(target) {
                    HLChoiceRow(
                        localizedString(SetupWhoStep.title(target)),
                        detail = SetupWhoStep.hint(target)?.let { localizedString(it) },
                        Modifier.testTag("setup.who.$target"),
                        isSelected = selection == target,
                        mode = HLChoiceRow.Mode.singleOpen,
                        wraps = true,
                    ) { selection = target }
                }
            }
        }
    }
}
