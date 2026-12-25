package dev.healthlog.android.screens.timeline

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.swiftUISmooth

/** What the timeline still lacks, folded away behind one quiet link: a row for each empty lane, its sentence and what to do about it. */
@Composable
fun TimelineGapsSection(gaps: List<TimelineGap>, modifier: Modifier = Modifier, open: (TimelineGap) -> Unit) {
    if (gaps.isEmpty()) return
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        HLLinkButton(localizedString("timeline.gaps.title"), Modifier.testTag("timeline.gaps"), isExpanded = isExpanded) { isExpanded = !isExpanded }
        AnimatedVisibility(
            isExpanded,
            enter = fadeIn(hlAnimation(swiftUISmooth(duration = 0.2))) + expandVertically(hlAnimation(swiftUISmooth(duration = 0.2))),
            exit = fadeOut(hlAnimation(swiftUISmooth(duration = 0.2))) + shrinkVertically(hlAnimation(swiftUISmooth(duration = 0.2))),
        ) {
            HLCard(modifier = Modifier.padding(top = HLSpace.sm).widthIn(max = HLLayout.readableWidth), layout = HLCardLayout.rows) {
                for (gap in gaps) {
                    key(gap.id) {
                        HLRowButton({ open(gap) }, Modifier.testTag("timeline.gaps.${gap.rawValue}")) {
                            HLRow(gap.sentence, detail = gap.step, accessory = HLRowAccessory.Chevron, wraps = true) { HLRowGlyph(gap.symbol) }
                        }
                    }
                }
            }
        }
    }
}
// inlined: openTimelineGap: TimelineRoutes.openGap, the pages behind it belong to other modules
