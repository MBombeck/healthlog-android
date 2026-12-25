package dev.healthlog.android.screens.timeline

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLRowIndicator
import dev.healthlog.android.designsystem.HLRowLayout
import dev.healthlog.android.designsystem.HLSettingsIconChip
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.repositories.TimelineRepository
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.observed

/** The quiet way from the first page of the insights to the timeline: one row at its foot. Offered only by a server that has the timeline. */
@Composable
fun InsightsTimelineEntry(modifier: Modifier = Modifier, onOpen: () -> Unit) {
    if (!TimelineRepository.isTimelineAvailable(serverVersion = KnownServerVersion.observed.value)) return
    Button(onOpen, modifier.testTag("insights.timeline.entry"), style = hlPressable()) {
        HLCard {
            HLRowLayout(
                localizedString("timeline.title"), subtitle = localizedString("timeline.insights.subtitle"), indicator = HLRowIndicator.Disclosure,
                leading = { HLSettingsIconChip("calendar.day.timeline.left", HLAccent.userBrandTint) },
            )
        }
    }
}
