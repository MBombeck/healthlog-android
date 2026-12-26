package dev.healthlog.android.screens.personalrecords

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Circle
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.bleeding
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.scaledMetric
import dev.healthlog.android.models.PersonalRecord
import dev.healthlog.android.stores.PersonalRecordsStore
import dev.healthlog.android.util.localized

/** What the records together have reached, as a row of stickers. */
@Composable
fun MilestoneStrip(milestones: List<Milestone>) = Row(
    Modifier.bleeding(HLLayout.pageMargin).horizontalScroll(rememberScrollState()).padding(horizontal = HLLayout.pageMargin),
    Arrangement.spacedBy(HLSpace.md),
) {
    for (milestone in milestones) key(milestone.id) { MilestoneSticker(milestone) }
}

data class Milestone(val id: String, val symbol: String, val titleKey: String) {
    val localizedTitle: String get() = localized(titleKey)

    companion object {
        fun synthesise(from: List<PersonalRecord>): List<Milestone> {
            if (from.isEmpty()) return emptyList()
            val longestStreak = from.filter(PersonalRecordsStore::isStreak).maxOfOrNull { it.base.value } ?: 0.0
            return listOfNotNull(
                Milestone("first", "rosette", "records.milestone.first"),
                Milestone("100days", "calendar", "records.milestone.hundredDays").takeIf { from.any { it.sparklineValues.size >= 100 } },
                Milestone("week-streak", "flame.fill", "records.milestone.weekStreak").takeIf { longestStreak >= 7 },
                Milestone("month-streak", "flame.circle.fill", "records.milestone.monthStreak").takeIf { longestStreak >= 30 },
            )
        }
    }
}

@Composable
private fun MilestoneSticker(milestone: Milestone) {
    val spoken = localizedString("records.milestone.a11y %@", milestone.localizedTitle)
    Column(Modifier.clearAndSetSemantics { contentDescription = spoken }, Arrangement.spacedBy(HLSpace.xs), Alignment.CenterHorizontally) {
        Box(Modifier.size(52.dp).background(HLSurface.tertiary, Circle), Alignment.Center) {
            // Sized to its circle and not to the text.
            Image(milestone.symbol, font = Font.system(24.dp, Font.Weight.semibold), foregroundStyle = HLAccent.userBrandTint)
        }
        Text(
            milestone.localizedTitle, Modifier.width(scaledMetric(96.dp, Font.TextStyle.caption)), Font.hlCaption.weight(Font.Weight.semibold), HLText.secondary,
            lineLimit = 2, multilineTextAlignment = TextAlign.Center,
        )
    }
}

// inlined: isStreak: PersonalRecordsStore.isStreak, one list of the words for the whole app
