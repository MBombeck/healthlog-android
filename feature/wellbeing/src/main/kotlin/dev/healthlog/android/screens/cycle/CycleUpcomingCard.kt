package dev.healthlog.android.screens.cycle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.cycle.CycleProjectedCycle
import dev.healthlog.android.models.cycle.CycleUpcomingContent
import dev.healthlog.android.util.localized

internal object CycleUpcomingCard {
    /** "Around 12 Dec" */
    fun around(cycle: CycleProjectedCycle): String = localized("cycle.upcoming.around %@", CyclePredictionSummary.formatted(cycle.start) ?: cycle.start)

    fun window(cycle: CycleProjectedCycle): String {
        val low = CyclePredictionSummary.formatted(cycle.bandStart)
        val high = CyclePredictionSummary.formatted(cycle.bandEnd)
        if (low == null || high == null) return low ?: high ?: "—"
        return if (low == high) low else localized("cycle.prediction.rangeFormat", low, high)
    }
}

/** The periods after the next one. While the next one is late there are none, and the card says why. */
@Composable
internal fun CycleUpcomingCard(content: CycleUpcomingContent) {
    if (content == CycleUpcomingContent.None) return
    HLSectionHeader(localizedString("cycle.upcoming.title"), rank = HLSectionRank.area)
    HLCard(modifier = Modifier.testTag("cycle.upcoming")) {
        if (content is CycleUpcomingContent.Cycles) {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
                HLFactGroup {
                    for (cycle in content.cycles) {
                        key(cycle.id) { HLFactRow(CycleUpcomingCard.around(cycle), CycleUpcomingCard.window(cycle), Modifier.testTag("cycle.upcoming.row.${cycle.k}")) }
                    }
                }
                Text(localizedString("cycle.upcoming.footnote"), HLTextRole.footnote)
            }
        } else {
            Text(localizedString("cycle.upcoming.late"), HLTextRole.footnote, Modifier.fillMaxWidth().testTag("cycle.upcoming.late"))
        }
    }
}
