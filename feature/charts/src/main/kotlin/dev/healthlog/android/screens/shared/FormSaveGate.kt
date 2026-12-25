package dev.healthlog.android.screens.shared

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.util.HLError

/** The save of one form: a second tap while the first save runs does nothing, so a slow network cannot turn one entry into two. */
class FormSaveGate {
    var isSaving by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set

    /** [operation] answers null when it saved. True: the entry is saved and the sheet may close. */
    suspend fun submit(operation: suspend () -> HLError?): Boolean {
        if (isSaving) return false
        isSaving = true
        error = null
        try {
            error = operation()
            return error == null
        } finally {
            isSaving = false
        }
    }

    fun clearError() {
        error = null
    }
}
