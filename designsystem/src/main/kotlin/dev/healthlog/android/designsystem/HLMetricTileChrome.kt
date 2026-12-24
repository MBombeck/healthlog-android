package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// The one family of parts metric tiles are built of: header glyph, title, chart row. Each tile keeps its own body and
// draws its shared fragments from here.

object HLTileHeaderGlyph {
    /** The size at the standard text size. */
    val baseSize: Dp = 14.dp

    /** Where the glyph stops growing. */
    val largestSize: Dp = HLIconSize.lg
}

/** The metric icon, never tinted. It grows with the title beside it and stops before it takes the title's room in a narrow tile. */
@Composable
fun HLTileHeaderGlyph(systemName: String, modifier: Modifier = Modifier) = Image(
    systemName, modifier.clearAndSetSemantics {},
    Font.hlIcon(minOf(scaledMetric(HLTileHeaderGlyph.baseSize, relativeTo = Font.TextStyle.caption), HLTileHeaderGlyph.largestSize)), HLText.secondary,
)

/** The metric title beside the glyph: one line, a little smaller if need be. At the accessibility sizes it wraps instead of being cut, and a word as long as the tile shrinks. */
@Composable
fun HLTileTitleLabel(title: String, modifier: Modifier = Modifier) =
    Text(title, HLTextRole.tileLabel, modifier, lineLimit = if (LocalDynamicTypeSize.current.isAccessibilitySize) HLStatTile.labelLineLimitAtTheLargest else 1, minimumScaleFactor = 0.8f)

/**
 * The tile's chart row. [chart] is the small chart of the metric
 * (`HLTileMetricChart` of the charts, on iOS chosen by `kind`), so a tile shows
 * the same chart as its page; without one it is the plain [HLSparkline].
 */
@Composable
fun HLTileSparkline(values: List<Double>, modifier: Modifier = Modifier, chart: (@Composable () -> Unit)? = null) =
    Box(modifier.fillMaxWidth().height(HLChartStyle.heightCompact), Alignment.CenterStart, propagateMinConstraints = true) { if (chart != null) chart() else HLSparkline(values) }

/** The canonical tile header: glyph, title, room, and what stands at the end (a trend, a sign). */
@Composable
fun HLTileHeaderRow(icon: String, title: String, modifier: Modifier = Modifier, spacerMinLength: Dp = HLSpace.sm, trailing: (@Composable () -> Unit)? = null) =
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically) {
        HLTileHeaderGlyph(icon)
        HLTileTitleLabel(title, Modifier.weight(1f).padding(end = if (trailing != null) spacerMinLength else 0.dp))
        trailing?.invoke()
    }
// omitted: kind, HLTileMetricChart: chart, the charts are a module of their own
