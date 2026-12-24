package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.PasskeyEntry
import dev.healthlog.android.models.auth.WebAuthnKeyName
import dev.healthlog.android.repositories.PasskeyRepository
import dev.healthlog.android.util.HLError

class PasskeyManagementStore(private val repo: PasskeyRepository) : LogoutClearable {
    var passkeys by mutableStateOf(emptyList<PasskeyEntry>())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set

    suspend fun load() {
        isLoading = true
        error = null
        try {
            reporting({ error = it }) { passkeys = repo.list() }
        } finally {
            isLoading = false
        }
    }

    suspend fun delete(id: String) {
        error = null
        reporting({ error = it }) {
            repo.delete(id)
            load()
        }
    }

    suspend fun rename(id: String, name: String): Boolean {
        if (!WebAuthnKeyName.isValid(name)) return false
        error = null
        var renamed = false
        reporting({ error = it }) {
            repo.rename(id, name)
            load()
            renamed = true
        }
        return renamed
    }

    fun clearError() {
        error = null
    }

    override fun clearOnLogout() {
        passkeys = emptyList()
        error = null
    }
}
