package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.auth.SessionEntry
import dev.healthlog.android.models.auth.SessionRevokeOthersResponse
import dev.healthlog.android.repositories.SessionsRepository
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.SignOutEverywhereElse
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Where the account is signed in, and ending it there. */
class SessionsStore(private val repo: SessionsRepository, private val serverVersion: suspend () -> ServerVersionInfo) : LogoutClearable {
    var sessions by mutableStateOf(emptyList<SessionEntry>())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var revokingID: String? by mutableStateOf(null)
        private set
    var isRevokingOthers by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var lastRevokedOthersCount: Int? by mutableStateOf(null)
        private set

    /** What "sign out everywhere" does on this server: the words of the page follow it. */
    var sparesThisDevice by mutableStateOf(false)
        private set
    var endsConnectionsAndLinks by mutableStateOf(false)
        private set
    var keepShareLinks by mutableStateOf(false)
    var lastRevokeOthersResult: SessionRevokeOthersResponse? by mutableStateOf(null)
        private set

    suspend fun load() {
        isLoading = true
        error = null
        try {
            coroutineScope {
                val verdict = async { tryOrNull { serverVersion() } }
                guarded { sessions = repo.list() }
                val version = verdict.await()
                sparesThisDevice = version != null && SignOutEverywhereElse.sparesThisDevice(on = version)
                endsConnectionsAndLinks = version != null && SignOutEverywhereElse.endsConnectionsAndLinks(on = version)
            }
        } finally {
            isLoading = false
        }
    }

    suspend fun revoke(id: String) {
        if (revokingID != null) return
        revokingID = id
        error = null
        try {
            guarded {
                repo.revoke(id)
                load()
            }
        } finally {
            revokingID = null
        }
    }

    suspend fun revokeOthers() {
        if (isRevokingOthers) return
        isRevokingOthers = true
        error = null
        try {
            guarded {
                val result = repo.revokeOthers(keepShareLinks = endsConnectionsAndLinks && keepShareLinks)
                lastRevokeOthersResult = result
                lastRevokedOthersCount = result.sessionsRevoked
                load()
            }
        } finally {
            isRevokingOthers = false
        }
    }

    private suspend fun guarded(body: suspend () -> Unit) = reporting({ error = it }, body)

    fun clearError() {
        error = null
    }

    fun clearRevokedOthersConfirmation() {
        lastRevokedOthersCount = null
        lastRevokeOthersResult = null
    }

    /** The people whose access stayed, each once, in the order of the server. */
    val keptGrantNames: List<String>
        get() = lastRevokeOthersResult?.grantsKept.orEmpty().mapNotNull { it.label }.distinct()

    override fun clearOnLogout() {
        sessions = emptyList()
        revokingID = null
        isRevokingOthers = false
        lastRevokedOthersCount = null
        lastRevokeOthersResult = null
        keepShareLinks = false
        sparesThisDevice = false
        endsConnectionsAndLinks = false
        error = null
    }
}

// inlined: resolvedVerdict: in `load`
