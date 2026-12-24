package dev.healthlog.android.screens.mood

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.util.localized
import kotlin.math.abs

internal object MoodTagInsightSection {
    const val collapsedCap = 6

    /** "Sport +0.7" */
    fun badgeTitle(delta: MoodTagDelta): String = "${delta.tag} ${deltaString(delta.delta)}"

    fun symbol(delta: MoodTagDelta): String = if (delta.isPositive) "arrow.up" else "arrow.down"

    /** With a true minus, as a hyphen is too short beside a plus. */
    fun deltaString(delta: Double): String = HLValueFormat.number(abs(delta), fractionDigits = 1..1).let { if (delta >= 0) "+$it" else "−$it" }

    fun accessibilityValue(delta: MoodTagDelta): String =
        localized("Average %@, %@ versus your baseline", HLValueFormat.number(delta.average, fractionDigits = 1..1), deltaString(delta.delta))
}

/** The tags of the days that were better or worse than the average. */
@Composable
fun MoodTagInsightSection(deltas: List<MoodTagDelta>) {
    if (deltas.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    HLCard(localizedString("What tracks with your mood")) {
        Column(Modifier.fillMaxWidth().expands(), Arrangement.spacedBy(HLSpace.md)) {
            HLFlowLayout {
                for (delta in if (expanded) deltas else deltas.take(MoodTagInsightSection.collapsedCap)) {
                    key(delta.id) {
                        val spoken = MoodTagInsightSection.accessibilityValue(delta)
                        HLBadge(
                            MoodTagInsightSection.badgeTitle(delta),
                            Modifier.clearAndSetSemantics {
                                contentDescription = delta.tag
                                stateDescription = spoken
                            },
                            icon = MoodTagInsightSection.symbol(delta),
                        )
                    }
                }
            }
            if (deltas.size > MoodTagInsightSection.collapsedCap) MoodShowMoreLink(expanded, { expanded = it })
        }
    }
}
// inlined: visible, chip: in the card
