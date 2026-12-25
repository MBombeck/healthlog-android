package dev.healthlog.android.screens.dashboard.tiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTileHeaderRow
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.RhythmEventsDTO
import dev.healthlog.android.util.localized

/** "Your watch sent 2 notifications", and the way to them. It says how many and never what they mean. */
@Composable
fun RhythmEventsTile(summary: RhythmEventsTileModel.Summary, modifier: Modifier = Modifier, onOpen: () -> Unit) =
    Button(onOpen, modifier.testTag("dashboard.rhythmEvents.tile"), style = hlPressable(HLPressableButtonStyle.Hover.lift)) {
        HLCard {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                HLTileHeaderRow("waveform.path.ecg", localizedString("dashboard.rhythmEvents.tile.eyebrow"))
                Text(summary.subtitle, HLTextRole.rowTitle)
            }
        }
    }

object RhythmEventsTileModel {
    data class Summary(val count: Int, val subtitle: String)

    /** Null without an event: no empty card. */
    fun summary(`for`: List<RhythmEventsDTO.Event>): Summary? =
        if (`for`.isEmpty()) null else Summary(`for`.size, localized("dashboard.rhythmEvents.tile.subtitle %lld", `for`.size))
}
