package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull

/** The name of the practice on a report. The last one is offered once, and never over something a person wrote. */
class ReportPracticeNameStore(
    /** `lastReportPracticeName` of `GET /api/auth/me`. */
    private val lastPracticeName: suspend () -> String?,
) : LogoutClearable {
    var draft by mutableStateOf("")
        private set
    var didPrefill by mutableStateOf(false)
        private set

    /** Stays: an emptied field stays empty. */
    var userEdited by mutableStateOf(false)
        private set

    val practiceName: String?
        get() = draft.trimmingWhitespacesAndNewlines().ifEmpty { null }

    private val acceptsPrefill: Boolean
        get() = !didPrefill && !userEdited && draft.isEmpty()

    fun setDraftFromUser(value: String) {
        if (value == draft) return
        draft = value
        userEdited = true
    }

    fun applyPrefill(serverValue: String?): Boolean {
        val name = serverValue?.trimmingWhitespacesAndNewlines()
        if (!acceptsPrefill || name.isNullOrEmpty()) return false
        draft = name
        didPrefill = true
        return true
    }

    /** Fails without a word: it is an offer. */
    suspend fun loadPrefill() {
        if (acceptsPrefill) applyPrefill(tryOrNull { lastPracticeName() })
    }

    override fun clearOnLogout() {
        draft = ""
        didPrefill = false
        userEdited = false
    }
}
