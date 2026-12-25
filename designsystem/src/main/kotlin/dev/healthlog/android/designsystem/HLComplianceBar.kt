package dev.healthlog.android.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import dev.healthlog.android.util.HLNumberFormat

object HLComplianceBar {
    /** From the accessibility sizes on the rate stands under its label. */
    fun stacks(at: DynamicTypeSize): Boolean = at.isAccessibilitySize
}

/**
 * The intake rate as one more fact row of its card, with a track of 6 pt under
 * it. Two ticks at 40 and 70 % show the bands without their colour.
 */
@Composable
fun HLComplianceBar(label: String, rate: Int?, modifier: Modifier = Modifier) {
    if (rate == null) return Loading(modifier)
    val spoken = localizedString("med.card.compliance.a11y", label, rate)
    val filled by animateFloatAsState(rate.coerceIn(0, 100) / 100f, hlAnimation(swiftUISmooth(0.4)), label = "rate")
    val fillColor = ComplianceBand.band(forPercent = rate).color
    val empty = HLColor.backgroundEleva
    val tick = HLText.tertiary.opacity(0.55)
    val labelText = @Composable { Text(label, HLFactRow.labelRole) }
    val rateText = @Composable { Text(HLNumberFormat.percent(rate), HLFactRow.valueRole) }
    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }, verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        if (HLComplianceBar.stacks(LocalDynamicTypeSize.current)) {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                labelText()
                rateText()
            }
        } else {
            HLLabelAndValue {
                labelText()
                rateText()
            }
        }
        Canvas(Modifier.fillMaxWidth().height(6.dp)) {
            val round = CornerRadius(size.height / 2)
            drawRoundRect(empty, cornerRadius = round)
            drawRoundRect(fillColor, size = Size(size.width * filled, size.height), cornerRadius = round)
            for (band in listOf(0.40f, 0.70f)) drawRect(tick, Offset(size.width * band, 0f), Size(1.dp.toPx(), size.height))
        }
    }
}

// inlined: HLSpace.sm 0 of 1: the gap of HLLabelAndValue

/** The outline of the bar while the server is being asked. */
@Composable
private fun Loading(modifier: Modifier) {
    val spoken = localizedString("med.compliance.loading")
    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }, verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        HLSkeleton(HLSkeleton.Shape.capsule, width = 140.dp, height = 14.dp)
        Box(Modifier.fillMaxWidth().height(6.dp).background(HLSurface.tertiary, Capsule))
    }
}
