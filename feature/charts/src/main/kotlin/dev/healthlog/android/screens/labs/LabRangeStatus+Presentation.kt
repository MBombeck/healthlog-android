package dev.healthlog.android.screens.labs

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.util.localized

/*
 * The verdict of the server on a reading, shown as it is. Inside the range is green, outside it orange, because there
 * something may need doing; never the red of an alarm.
 */

val LabRangeStatus.badgeTone: HLBadge.Tone
    get() = when (this) {
        LabRangeStatus.inRange -> HLBadge.Tone.success
        LabRangeStatus.below, LabRangeStatus.above -> HLBadge.Tone.warning
        LabRangeStatus.unknown -> HLBadge.Tone.neutral
    }

val LabRangeStatus.badgeIcon: String?
    get() = when (this) {
        LabRangeStatus.inRange -> "checkmark"
        LabRangeStatus.below -> "arrow.down"
        LabRangeStatus.above -> "arrow.up"
        LabRangeStatus.unknown -> null
    }

val LabRangeStatus.localizedLabel: String
    get() = when (this) {
        LabRangeStatus.inRange -> localized("labs.range.inRange")
        LabRangeStatus.below -> localized("labs.range.below")
        LabRangeStatus.above -> localized("labs.range.above")
        LabRangeStatus.unknown -> localized("labs.range.unknown")
    }

/** Under the value of a row. A reading without a range says nothing there; its page names the gap. */
val LabRangeStatus.rowStatus: HLRowStatus?
    get() = if (this == LabRangeStatus.unknown) null else HLRowStatus(localizedLabel, icon = badgeIcon, tone = badgeTone)

/** The verdict as quiet text, the one form on every surface of the labs. */
@Composable
fun LabRangeBadge(status: LabRangeStatus, modifier: Modifier = Modifier, form: HLBadge.Form = HLBadge.Form.text) =
    HLBadge(status.localizedLabel, modifier, icon = status.badgeIcon, tone = status.badgeTone, form = form)
