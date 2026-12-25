package dev.healthlog.android.screens.shared

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.util.HLError

/** One save at a time, and the reason of a failed one, for a sheet whose write answers the error or null. */
class FormSaveGate {
    var isSaving by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set

    /** True when it went through and the sheet may close. */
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
}

// omitted: clearError: no sheet asks for it
