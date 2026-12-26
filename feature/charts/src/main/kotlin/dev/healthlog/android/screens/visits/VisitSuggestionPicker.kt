package dev.healthlog.android.screens.visits

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.VisitSuggestions
import dev.healthlog.android.stores.VisitsStore
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.Task
import java.time.Instant

/**
 * "Belongs to visit": the visits a filed record may come from, as one row. The
 * server decides which are offered. It stands only while there is one, and
 * never holds up a save.
 */
@Composable
fun VisitSuggestionPicker(candidates: List<VisitSuggestions.Candidate>, selection: String?, onSelect: (String?) -> Unit) = HLFormPicker(
    localizedString("visits.suggestion.title"), selection, onSelect, listOf(null) + candidates.map { it.id }, Modifier.testTag("visits.suggestion"),
) { id -> candidates.firstOrNull { it.id == id }?.let(VisitsPresentation::choice) ?: localizedString("visits.suggestion.none") }

/** What is offered for a day, and which one is chosen. */
class VisitSuggestionsReader(private val ask: suspend (Instant) -> VisitSuggestions) {
    var suggestions by mutableStateOf(VisitSuggestions.none)
        private set
    var selection: String? by mutableStateOf(null)

    /** Another day has other visits: a choice still offered stays, else the one the server is sure of. */
    internal suspend fun read(day: Instant) {
        val answer = ask(day)
        suggestions = answer
        if (answer.candidates.none { it.id == selection }) selection = answer.preselected
    }
}

/** Asks again when [day] becomes another day. */
@Composable
fun ReadVisitSuggestions(reader: VisitSuggestionsReader, day: Instant) = LaunchedEffect(reader, Calendar.current.startOfDay(day)) { reader.read(day) }

/** "Belongs to visit" on the page of a document: choosing files it at once, so nothing stands chosen ahead. */
@Composable
fun DocumentVisitSuggestionCard(documentID: String, day: Instant, store: VisitsStore, onLinked: suspend () -> Unit) {
    val reader = remember(store) { VisitSuggestionsReader(store::suggestions) }
    ReadVisitSuggestions(reader, day)
    var chosen: String? by remember { mutableStateOf(null) }
    var error: String? by remember { mutableStateOf(null) }
    if (reader.suggestions.candidates.isEmpty()) return
    HLCard(layout = HLCardLayout.rows) {
        VisitSuggestionPicker(reader.suggestions.candidates, chosen) { id ->
            chosen = id
            if (id != null) {
                Task {
                    error = null
                    if (store.linkDocument(documentID, to = id)) {
                        onLinked()
                    } else {
                        error = store.lastError
                        store.clearError()
                        chosen = null
                    }
                }
            }
        }
        error?.let { HLFormErrorText(it) }
    }
}
