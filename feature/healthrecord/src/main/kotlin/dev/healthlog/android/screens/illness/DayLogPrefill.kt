package dev.healthlog.android.screens.illness

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.Label
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.localizedString
import kotlinx.coroutines.CancellationException

/** The read that fills the form of a day. Without it nothing is saved: the form is a whole day, and would write over what it never saw. */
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

    val canSave: Boolean get() = state == State.ready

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

/** Under the form of a day that could not be read, with the way to read it again. */
@Composable
fun DayLogLoadFailedSection(retry: () -> Unit) = Section {
    HLFormErrorText(localizedString("daylog.loadFailed"))
    // `Button(_:systemImage:)` in a form: symbol and words in the tint of the app.
    Button(retry, Modifier.fillMaxWidth().testTag("daylog.loadFailed.retry")) {
        Label(HLControlWord.retry.text, "arrow.clockwise", foregroundStyle = HLAccent.userBrandTint)
    }
}
// inlined: row: `Found`, a case beside a value of the same name
