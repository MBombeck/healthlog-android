package dev.healthlog.android.designsystem

import android.icu.text.ListFormatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag

/** Loud alarms could not be set for these medications. Says so over the list, with the way to try again. */
@Composable
fun CriticalAlarmFailureBanner(medicationNames: List<String>, modifier: Modifier = Modifier, onRetry: () -> Unit) {
    val joined = ListFormatter.getInstance(LocalConfiguration.current.locales[0]).format(medicationNames)
    val title = localizedString("med.criticalAlarm.failed.title")
    val body = localizedString("med.criticalAlarm.failed.body", joined)
    val retry = localizedString("Try again")
    Row(
        modifier
            .fillMaxWidth()
            .clearAndSetSemantics {
                testTag = "medications.criticalAlarmFailureBanner"
                contentDescription = title
                stateDescription = body
                customActions = listOf(CustomAccessibilityAction(retry) { onRetry(); true })
            }
            .background(HLColor.statusBadFill, RoundedRectangle(HLRadius.md))
            .padding(horizontal = HLSpace.md, vertical = HLSpace.sm),
        horizontalArrangement = Arrangement.spacedBy(HLSpace.sm),
    ) {
        TextEnvironment(font = Font.hlCaption, foregroundStyle = Color.White) {
            Image("exclamationmark.triangle.fill", font = Font.hlBody)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                Text(title, font = Font.hlCaption.weight(Font.Weight.semibold))
                Text(body)
            }
            Button(onRetry, Modifier.halfOfRoom()) { BannerRetryLabel(retry) }
        }
    }
}

/**
 * The surface of a failure under white words, the same in both appearances.
 * `statusBad` is a colour for words and gets lighter in the dark; iOS 1.7 fills
 * the banner with it, and white on that has a contrast of 3.1 to 1.
 */
internal val HLColor.statusBadFill: Color get() = HLColorAssets.StatusBad.resolve(ColorScheme.light)

/** Darker than the banner. iOS 1.7 lightens it, and the white words on it lose their contrast. */
internal val BannerRetryFill: Color = Color.Black.opacity(0.18)

/** The capsule of a banner's button. */
@Composable
internal fun BannerRetryLabel(title: String) = Text(
    title,
    Modifier.background(BannerRetryFill, Capsule).padding(horizontal = HLSpace.sm, vertical = HLSpace.xs),
    Font.hlCaption.weight(Font.Weight.semibold),
    Color.White,
)

// omitted: med_criticalalarm_failed_retry_hint: Android reads the name of an action and has no hint beside it; the name says what it does
