package dev.healthlog.android.screens.illness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.stores.ModuleGate
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized

/** Stands in the place of the journal while the person has it switched off, with the switch. */
@Composable
fun IllnessOptInScreen(moduleGate: ModuleGate, onBack: () -> Unit, onEnabled: (() -> Unit)? = null) {
    var isEnabling by rememberPageStore("illness.isEnabling") { mutableStateOf(false) }
    var enableError by rememberPageStore("illness.enableError") { mutableStateOf<String?>(null) }

    fun enable() = Task {
        isEnabling = true
        enableError = null
        try {
            if (moduleGate.setEnabled(ModuleKey.illness, enabled = true)) onEnabled?.invoke() else enableError = localized("illness.optIn.enableFailed")
        } finally {
            isEnabling = false
        }
    }

    HLNavigationPage(onBack, title = localizedString("illness.optIn.title")) {
        HLPage {
            HLEmptyState("heart.text.square", localizedString("illness.optIn.headline"), message = localizedString("illness.optIn.body"))
            BulletsCard()
            enableError?.let { HLFormErrorText(it) }
            HLButton(
                localizedString("illness.optIn.enable"), Modifier.testTag("illness.optIn.enable"), systemImage = "checkmark.circle",
                variant = HLButton.Variant.primary, isLoading = isEnabling, enabled = !isEnabling,
            ) { enable() }
        }
    }
}

@Composable
private fun BulletsCard() = HLCard {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Bullet("list.bullet.clipboard", localizedString("illness.optIn.bullet.journal"))
        Bullet("waveform.path.ecg", localizedString("illness.optIn.bullet.correlation"))
        Bullet("clock.arrow.circlepath", localizedString("illness.optIn.bullet.retrospective"))
    }
}

/** The sign stands in the column of every row of the app. */
@Composable
private fun Bullet(icon: String, text: String) = Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.Top) {
    HLRowGlyph(icon, tint = HLAccent.userBrandTint)
    Text(text, HLTextRole.prose, Modifier.weight(1f))
}
