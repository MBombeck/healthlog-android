package dev.healthlog.android.screens.illness

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.designsystem.HLBlockFailure
import dev.healthlog.android.designsystem.HlDiscardQuestion
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.localizedString
import java.time.Instant
import kotlinx.coroutines.CancellationException

/**
 * The read that fills the form of a day. Without it nothing is saved: the form
 * is a whole day, and would write over what it never saw. The fields open with
 * the day ([canEdit]), so no late answer replaces what was typed, and another
 * day picked over changes asks first ([pick]).
 */
class DayLogPrefill {
    enum class State { loading, ready, failed }

    sealed interface Outcome<out Row> {
        /** Nothing is logged for the day. */
        data object Empty : Outcome<Nothing>
        data class Found<out Row>(val row: Row) : Outcome<Row>

        /** The form keeps what it shows and may not save. */
        data object Failed : Outcome<Nothing>

        /** Another day was chosen in the meantime. */
        data object Superseded : Outcome<Nothing>
    }

    var state by mutableStateOf(State.loading)
        private set
    private var currentKey: String? = null

    /** The day picked while the form holds changes, until the person has said what becomes of them. */
    var pendingDay: Instant? by mutableStateOf(null)

    val canSave: Boolean get() = state == State.ready

    /** Whether the fields of the day may be filled in. */
    val canEdit: Boolean get() = state == State.ready

    /** [day] when the form may move to it now. With changes in the form it is kept back and the question comes up. */
    fun pick(day: Instant, isDirty: Boolean): Instant? {
        if (!isDirty) return day
        pendingDay = day
        return null
    }

    suspend fun <Row : Any> load(key: String, read: suspend () -> Row?): Outcome<Row> {
        currentKey = key
        state = State.loading
        return try {
            val row = read()
            if (currentKey != key) return Outcome.Superseded
            state = State.ready
            row?.let { Outcome.Found(it) } ?: Outcome.Empty
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            if (currentKey != key) return Outcome.Superseded
            state = State.failed
            Outcome.Failed
        }
    }
}

/** `.dayLogChangeGuard(_:date:)`: the question before the form of a day moves to another one over changes. */
@Composable
fun DayLogChangeGuard(load: DayLogPrefill, onDate: (Instant) -> Unit) = HlDiscardQuestion(load.pendingDay, onDismiss = { load.pendingDay = null }, onDiscard = onDate)

/** Under the form of a day that could not be read, with the way to read it again. */
@Composable
fun DayLogLoadFailedSection(retry: () -> Unit) = Section {
    HLBlockFailure(message = localizedString("daylog.loadFailed"), retryIdentifier = "daylog.loadFailed.retry") { retry() }
}
// inlined: row: `Found`, a case beside a value of the same name
// inlined: form_discard_confirm_title, form_discard_confirm_message, form_discard_confirm_discard, form_discard_confirm_keep: HlDiscardQuestion
