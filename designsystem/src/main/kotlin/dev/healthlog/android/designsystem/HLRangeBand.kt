package dev.healthlog.android.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.localized

/** A target and how much of the last 30 days lay in it. */
data class RangeBand(
    /** As the caller writes the value: "71", "120/70". */
    val lowerLabel: String,
    val upperLabel: String,
    val pctInRange: Int,
    val unit: String? = null,
) {
    /** "Target 71–74 kg" */
    val targetLine: String
        get() = if (unit.isNullOrEmpty()) localized("Target %@–%@", lowerLabel, upperLabel) else localized("Target %@–%@ %@", lowerLabel, upperLabel, unit)

    companion object {
        /** A share of the last 30 days, never a number of days. */
        fun spokenShare(pct: Int): String = localized("rangeBand.share30Days %lld", pct.coerceIn(0, 100))

        fun fillFraction(pct: Int): Float = pct.coerceIn(0, 100) / 100f

        fun tone(pct: Int): RangeBandTone = when {
            pct >= 80 -> RangeBandTone.ok
            pct >= 50 -> RangeBandTone.warn
            else -> RangeBandTone.bad
        }
    }
}

enum class RangeBandTone {
    ok,
    warn,
    bad,
    ;

    internal val color: Color
        get() = when (this) {
            ok -> HLColor.statusOK
            warn -> HLColor.statusWarn
            bad -> HLColor.statusBad
        }
}

object HLRangeBandMetrics {
    val railHeight: Dp = 8.dp

    /** Tighter than the token grid: on a rail this low it reads cleaner. */
    val cornerRadius: Dp = 4.dp
    val trackTone: Color get() = HLColor.backgroundEleva
}

object RangeBandRow {
    /** What the line above the rail says. */
    sealed interface Heading {
        /** The band itself, on a tile. */
        data class Band(val band: RangeBand) : Heading

        /** "In range", with the window the share is measured over. */
        data class Share(val pct: Int, val window: String?) : Heading
    }

    fun pct(heading: Heading): Int = when (heading) {
        is Heading.Band -> heading.band.pctInRange
        is Heading.Share -> heading.pct
    }.coerceIn(0, 100)

    fun title(heading: Heading): String = when (heading) {
        is Heading.Band -> heading.band.targetLine
        is Heading.Share -> localized("In range") + if (heading.window == null) "" else " (${heading.window})"
    }

    fun spokenText(heading: Heading): String = when (heading) {
        is Heading.Band -> RangeBand.spokenShare(pct(heading))
        is Heading.Share ->
            if (heading.window == null) {
                localized("%lld percent of measurements in range", pct(heading))
            } else {
                localized("%lld percent of measurements in range over %@", pct(heading), heading.window)
            }
    }

    /** From the accessibility sizes on the share stands under the words, so the band they name is never cut. */
    fun stacks(at: DynamicTypeSize): Boolean = at.isAccessibilitySize

    /** In a card the line is one more fact row, on a tile it is the meta line, and only there the share takes the tone. */
    fun roles(`for`: Heading): Roles = when (`for`) {
        is Heading.Share -> Roles(title = HLFactRow.labelRole, share = HLFactRow.valueRole, tonedShare = false)
        is Heading.Band -> Roles(title = HLTextRole.rowSubtitle, share = HLTextRole.rowStatus, tonedShare = true)
    }

    data class Roles(val title: HLTextRole, val share: HLTextRole, val tonedShare: Boolean)
}

@Composable
fun RangeBandRow(band: RangeBand, modifier: Modifier = Modifier) = Rail(RangeBandRow.Heading.Band(band), modifier)

/** Headed by "In range" and the window ("30 T"), for a page that shows the band elsewhere. */
@Composable
fun RangeBandRow(share: Int, modifier: Modifier = Modifier, window: String? = null) = Rail(RangeBandRow.Heading.Share(share, window), modifier)

/** The one rail of the app: what is measured, the share in the target, and the share as a bar in its tone. */
@Composable
private fun Rail(heading: RangeBandRow.Heading, modifier: Modifier) {
    val pct = RangeBandRow.pct(heading)
    val tone = RangeBand.tone(pct).color
    val roles = RangeBandRow.roles(heading)
    val share = HLNumberFormat.percent(pct)
    val shareColor = if (roles.tonedShare) tone else roles.share.color
    val spoken = RangeBandRow.spokenText(heading)
    val fraction by animateFloatAsState(
        RangeBand.fillFraction(pct),
        if (LocalAccessibilityReduceMotion.current) snap() else swiftUISnappy(0.3),
        label = "share",
    )
    Column(
        modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken },
        verticalArrangement = Arrangement.spacedBy(HLSpace.xs),
    ) {
        if (RangeBandRow.stacks(LocalDynamicTypeSize.current)) {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                Text(RangeBandRow.title(heading), roles.title)
                Text(share, font = roles.share.font.monospacedDigit(), foregroundStyle = shareColor)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                Text(RangeBandRow.title(heading), Modifier.weight(1f).alignByBaseline(), roles.title.font, roles.title.color, lineLimit = 1)
                Text(share, Modifier.alignByBaseline(), roles.share.font.monospacedDigit(), shareColor)
            }
        }
        val shape = RoundedRectangle(HLRangeBandMetrics.cornerRadius)
        Box(Modifier.fillMaxWidth().height(HLRangeBandMetrics.railHeight).background(HLRangeBandMetrics.trackTone, shape)) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(tone, shape))
        }
    }
}
