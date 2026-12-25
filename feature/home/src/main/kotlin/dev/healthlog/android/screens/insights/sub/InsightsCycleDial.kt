package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import dev.healthlog.android.designsystem.HLCycleRing
import dev.healthlog.android.designsystem.HLCycleRingGlow
import dev.healthlog.android.designsystem.HLScoreRing
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString

/** The cycle in the row of the scores: its ring as large as the rings beside it, the day in the middle. */
@Composable
fun InsightsCycleDial(model: HLCycleRing.Model, day: String, diameter: Dp = InsightsScoreTile.ringDiameter) = Box(Modifier.size(diameter).clearAndSetSemantics {}, Alignment.Center) {
    HLCycleRing(
        model, localizedString("cycle.home.title"), day, Modifier.requiredSize(InsightsCycleDial.frameSide(forRing = diameter)),
        motion = HLCycleRing.Motion.none, glow = HLCycleRingGlow.off,
    )
    Text(day, HLTextRole.compactValue, lineLimit = 1, minimumScaleFactor = HLScoreRing.centreValueScaleFloor)
}

object InsightsCycleDial {
    /** The ring keeps room for its light inside its square, so the square is larger than the ring. */
    fun frameSide(forRing: Dp): Dp = forRing / HLCycleRing.drawnFraction.toFloat()
}
