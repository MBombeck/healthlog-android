package dev.healthlog.android.screens.coach

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLTileActionItem
import dev.healthlog.android.designsystem.HLTileActions
import dev.healthlog.android.designsystem.HlContainerGap
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.CoachCadenceSuggestion
import dev.healthlog.android.stores.CoachCadenceSuggestionsStore
import dev.healthlog.android.util.Task

/**
 * What the coach proposed in a conversation, on the overview as well: measure
 * something regularly. Accepting makes the reminder, dismissing puts the card
 * away for good. Without a proposal there is no section.
 */
@Composable
fun CoachCadenceSuggestionsSection(store: CoachCadenceSuggestionsStore) {
    if (store.suggestions.isEmpty()) return
    HlContainerGap(HLLayout.cardGap) {
        Column(Modifier.testTag("InsightsScreen.coachCadenceSuggestions"), Arrangement.spacedBy(HLLayout.cardGap)) {
            HLSectionHeader(localizedString("coach.cadenceSuggestion.title"), rank = HLSectionRank.area)
            for (suggestion in store.suggestions) {
                key(suggestion.id) {
                    CoachCadenceSuggestionCard(suggestion, onAccept = { Task { store.accept(suggestion) } }, onDismiss = { Task { store.dismiss(suggestion) } })
                }
            }
        }
    }
}

@Composable
private fun CoachCadenceSuggestionCard(suggestion: CoachCadenceSuggestion, onAccept: () -> Unit, onDismiss: () -> Unit) {
    // A key this app does not know yet still reads as a sentence.
    val name = localizedString(suggestion.label).takeIf { it != suggestion.label } ?: localizedString("coach.cadenceSuggestion.generic")
    HLCard(name, Modifier.testTag("coach.cadenceSuggestion.card")) {
        HLTileActions(
            listOf(
                HLTileActionItem(localizedString("coach.cadenceSuggestion.accept"), identifier = "coach.cadenceSuggestion.accept", action = onAccept),
                HLTileActionItem(localizedString("coach.cadenceSuggestion.dismiss"), identifier = "coach.cadenceSuggestion.dismiss", action = onDismiss),
            ),
            subject = name,
        )
    }
}

// inlined: cadenceLabel: `name`
