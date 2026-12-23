package dev.healthlog.android.screens.medications

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.strokeBorder

// The round button stands on the capture sheet and on the intake sheet of the home page, not on these pages.
// omitted: MedicationQuickMarkState, PresentationDescriptor, MedicationQuickMarkButton, takenToday, actionable, upcoming, notScheduledToday: comes with those sheets
// omitted: resolve, presentationDescriptor, state, onTap, symbolName, isSymbolHidden, isActionable, isDisabled: comes with those sheets
// omitted: visualSize, symbolSize, hitTarget, minHitTarget, accessibilityLabel, accessibilityHint: comes with those sheets

/** "Saved, waiting to sync", for three seconds at the top of the page. The sign breathes, because something is still going on. */
@Composable
fun QuickMarkQueuedBanner(modifier: Modifier = Modifier) {
    val shape = RoundedRectangle(HLRadius.md)
    Row(
        modifier
            .padding(start = HLLayout.cardInset, end = HLLayout.cardInset, top = HLSpace.sm)
            .fillMaxWidth()
            .background(HLColor.surfaceElevated, shape)
            .strokeBorder(HLColor.separator, 1.dp, shape)
            .padding(horizontal = HLSpace.md, vertical = HLSpace.sm)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(HLSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image("arrow.triangle.2.circlepath", Modifier.symbolPulse(!LocalAccessibilityReduceMotion.current), Font.hlIcon(HLIconSize.rowAction), HLText.secondary)
        Text(localizedString("medication.quick_mark.queued"), HLTextRole.prose, Modifier.weight(1f))
    }
}

// omitted: symbolEffect: drawn by hand below
/** `.symbolEffect(.pulse)`: the system fades the symbol to about a third and back, once a second or so. */
@Composable
private fun Modifier.symbolPulse(isActive: Boolean): Modifier {
    if (!isActive) return this
    val opacity by rememberInfiniteTransition(label = "pulse").animateFloat(
        1f,
        0.35f,
        infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Reverse),
        label = "opacity",
    )
    return graphicsLayer { alpha = opacity }
}
