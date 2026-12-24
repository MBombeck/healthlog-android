package dev.healthlog.android.screens.onboarding

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import dev.healthlog.android.designsystem.Capsule
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.swiftUISpring

/** One bar per segment the server pinned, so the count never changes during a flow. A segment with several screens fills a part per screen. */
@Composable
internal fun SetupSegmentBar(
    segments: List<SetupFlowPlan.SegmentProgress>,
    /** The place of the current segment, from 1, spoken with the count. */
    position: Int,
    modifier: Modifier = Modifier,
) {
    val label = localizedString("setup.progress.label")
    val value = localizedString("setup.progress.value %lld %lld", position, segments.size)
    Row(
        modifier.fillMaxWidth().height(HLSpace.xs).clearAndSetSemantics {
            testTag = "setup.progress"
            contentDescription = label
            stateDescription = value
        },
        Arrangement.spacedBy(HLSpace.xs),
    ) {
        for (segment in segments) {
            key(segment.id) {
                val fraction by animateFloatAsState(
                    segment.fraction.toFloat(),
                    hlAnimation(swiftUISpring(response = 0.3, dampingFraction = 0.85, visibilityThreshold = 0.001f)),
                    label = "segment",
                )
                Box(Modifier.weight(1f).fillMaxHeight().clip(Capsule).background(HLColor.surface)) {
                    Box(
                        Modifier.fillMaxSize().graphicsLayer {
                            scaleX = fraction
                            transformOrigin = TransformOrigin(0f, 0.5f)
                        }.background(HLText.primary, Capsule),
                    )
                }
            }
        }
    }
}
