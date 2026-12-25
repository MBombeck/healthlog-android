package dev.healthlog.android.screens.notifications

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.recent
import dev.healthlog.android.screens.dashboard.tiles.VorsorgeNextDue
import dev.healthlog.android.util.HlFreshTask
import dev.healthlog.android.util.LoadFreshness
import kotlinx.coroutines.CancellationException

/** The last readings as small bars. */
@Composable
fun VorsorgeTrendStripView(heights: List<Double>) {
    val spoken = localizedString("vorsorge.card.trendStrip.label")
    Row(Modifier.height(22.dp).semantics { contentDescription = spoken }, Arrangement.spacedBy(HLSpace.xxs), Alignment.Bottom) {
        for (height in heights) {
            Box(Modifier.size(6.dp, (height * 22).dp).background(HLText.tertiary.opacity(0.45), RoundedRectangle(1.dp)))
        }
    }
}

/** The bars of one type, so that those of another are never shown for it. */
data class VorsorgeTrend(val measurementType: String, val heights: List<Double>) {
    data class Read(val trend: VorsorgeTrend?, val arrived: Boolean)

    companion object {
        /** An answer replaces what is held. Without one the bars of the same type stay. */
        suspend fun read(type: String, holding: VorsorgeTrend?, read: suspend () -> List<Double>): Read = try {
            Read(VorsorgeCard.stripHeights(read())?.let { VorsorgeTrend(type, it) }, arrived = true)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            val arrived = LoadFreshness.arrived(despite = error)
            Read(if (arrived) null else holding?.takeIf { it.measurementType == type }, arrived)
        }
    }
}

@Composable
fun VorsorgeTrendStripRead(measurementType: String?, trend: VorsorgeTrend?, onChange: (VorsorgeTrend?) -> Unit, recent: suspend (MetricKind) -> List<Double>) {
    HlFreshTask(id = measurementType.orEmpty()) {
        val kind = VorsorgeNextDue.prefillKind(forServerType = measurementType)
        if (measurementType == null || kind == null) {
            onChange(null)
            return@HlFreshTask true
        }
        val result = VorsorgeTrend.read(measurementType, holding = trend) { recent(kind) }
        onChange(result.trend)
        result.arrived
    }
}
