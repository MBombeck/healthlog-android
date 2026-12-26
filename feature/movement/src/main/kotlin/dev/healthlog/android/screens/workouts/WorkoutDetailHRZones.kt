package dev.healthlog.android.screens.workouts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Capsule
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.util.rounded
import kotlin.math.floor

/** The time in one zone of the heart rate. */
data class HRZone(
    val index: Int,
    val label: String,
    val seconds: Double,
    /** The place on the ramp of colours, 1 to 5, where the zones are not five. Null: the index is the place. */
    val ramp: Double? = null,
) {
    val id: Int get() = index

    companion object {
        /** Where a zone of [of] stands on the ramp, from 1 (easy) to 5 (hard). */
        fun ramp(zone: Int, of: Int): Double = if (of <= 1) 1.0 else 1 + 4 * (zone.coerceIn(1, of) - 1).toDouble() / (of - 1)
    }
}

/** The share of each zone as one bar, and under it how long it was. */
@Composable
fun HRZoneBar(zones: List<HRZone>, modifier: Modifier = Modifier) {
    val summary = localizedString("workout.hrZones.a11y.summary %lld", zones.size)
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        Row(Modifier.fillMaxWidth().height(14.dp).clip(Capsule).semantics { contentDescription = summary }) {
            for (zone in zones) if (zone.seconds > 0) Box(Modifier.weight(zone.seconds.toFloat()).fillMaxHeight().background(HRZoneBar.color(zone)))
        }
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
            for (zone in zones) {
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(HRZoneBar.color(zone), CircleShape))
                    Text(zone.label, Modifier.weight(1f), Font.hlCaption.weight(Font.Weight.semibold), HLText.secondary)
                    Text(HRZoneBar.durationLabel(zone.seconds), font = Font.hlCaption.monospacedDigit(), foregroundStyle = HLText.primary)
                }
            }
        }
    }
}

object HRZoneBar {
    /** Between two steps the colours blend, so nine zones are nine colours. */
    internal fun color(zone: HRZone): Color {
        val ramp = zone.ramp ?: return color(zone.index)
        val step = floor(ramp).toInt()
        val share = ramp - step
        return if (share > 0.001) lerp(color(step), color(step + 1), share.toFloat()) else color(step)
    }

    /** From rest to the highest, from cool to warm. */
    private fun color(index: Int): Color = when (index) {
        0 -> HLChartTints.seriesLow
        1 -> HLChartTints.series.opacity(0.45)
        2 -> HLChartTints.series.opacity(0.7)
        3 -> HLChartTints.series
        4 -> HLColor.statusWarn.opacity(0.8)
        else -> HLColor.statusBad.opacity(0.85)
    }

    fun durationLabel(seconds: Double): String {
        val total = seconds.rounded().toInt()
        val hours = total / 3600
        val minutes = total % 3600 / 60
        return when {
            hours > 0 -> "$hours h $minutes min"
            minutes > 0 -> "$minutes min"
            else -> "$total s"
        }
    }
}
