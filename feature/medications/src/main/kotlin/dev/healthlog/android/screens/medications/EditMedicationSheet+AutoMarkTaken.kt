package dev.healthlog.android.screens.medications

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.swiftUISmooth
import dev.healthlog.android.models.MedicationAutoMarkTakenFormValue
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import java.time.Instant

object MedicationAutoMarkTakenSection {
    /** "Since …" only while the switch is on as served: one just turned on has no moment yet, the server stamps it. */
    fun sinceText(value: MedicationAutoMarkTakenFormValue, since: Instant?): String? {
        if (!value.isOn || value.server != true || since == null) return null
        return localized("med.edit.autoMarkTaken.since %@ %@", HLDateFormat.date(since, HLDateFormat.Style.abbreviated), HLTimeFormat.time(since, UserDefaults.standard))
    }
}

/**
 * "Record doses automatically" in the editor, behind "Advanced": rare, so it
 * waits. On, the server records every planned dose at its time, a dose the
 * person logs wins, and nothing reminds. Unfolded from the start while it is on:
 * what acts is never hidden.
 */
@Composable
fun MedicationAutoMarkTakenSection(
    value: MedicationAutoMarkTakenFormValue,
    onChange: (MedicationAutoMarkTakenFormValue) -> Unit,
    /** The server's `autoMarkTakenSince`. */
    since: Instant?,
) {
    var isExpanded by rememberSaveable { mutableStateOf(value.server == true) }
    Column {
        HLLinkButton(localizedString("Advanced"), Modifier.testTag("med.edit.advanced"), isExpanded = isExpanded) { isExpanded = !isExpanded }
        AnimatedVisibility(
            isExpanded,
            enter = fadeIn(hlAnimation(swiftUISmooth(0.2))) + expandVertically(hlAnimation(swiftUISmooth(0.2))),
            exit = fadeOut(hlAnimation(swiftUISmooth(0.2))) + shrinkVertically(hlAnimation(swiftUISmooth(0.2))),
        ) {
            Section(Modifier.padding(top = HLLayout.cardGap)) {
                HLSettingsToggleRow(
                    title = localizedString("med.edit.autoMarkTaken.label"),
                    description = localizedString("med.edit.autoMarkTaken.helper"),
                    isOn = value.isOn,
                    onChange = { onChange(value.copy(isOn = it)) },
                    accessibilityID = "med.edit.autoMarkTaken",
                )
                MedicationAutoMarkTakenSection.sinceText(value, since)?.let {
                    Text(it, HLTextRole.rowSubtitle, Modifier.testTag("med.edit.autoMarkTaken.since"))
                }
            }
        }
    }
}
