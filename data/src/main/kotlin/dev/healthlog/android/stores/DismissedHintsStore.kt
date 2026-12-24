package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.DismissedHint
import dev.healthlog.android.models.DismissedHints
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.repositories.DismissedHintsTransport
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/**
 * The hints this account has closed. A hint goes at once; what the server
 * does not know yet is kept beside its list and sent with the next occasion,
 * also after a restart and only for the account that closed it.
 */
class DismissedHintsStore(
    private val transport: DismissedHintsTransport,
    private val userID: () -> String?,
    private val isOpen: () -> Boolean = { ServerFeatureKeys.isOpen(ServerFeatureKey.accountDismissedHints) },
    private val defaults: UserDefaults = UserDefaults.standard,
) : LogoutClearable {
    @Serializable
    data class Snapshot(
        val server: List<String> = emptyList(),
        val dismiss: List<String> = emptyList(),
        val restore: List<String> = emptyList(),
        /** Refused for good: closed here, never sent again. */
        val localOnly: List<String> = emptyList(),
    )

    var snapshot by mutableStateOf(Snapshot())
        private set
    private var loadedFor: String? = null
    private var isFlushing = false

    /** Without it a hint offers no "never again". */
    val isAvailable: Boolean
        get() = isOpen() && userID() != null

    val effectiveList: List<String>
        get() = currentSnapshot.let { DismissedHints.next(it.server, dismiss = it.dismiss + it.localOnly, restore = it.restore) }

    fun isDismissed(hint: DismissedHint): Boolean = isAvailable && DismissedHints.isDismissed(hint, `in` = effectiveList)

    /** A pure read: a page may ask while it is drawn. */
    private val currentSnapshot: Snapshot
        get() {
            val held = snapshot
            val id = userID() ?: return Snapshot()
            return if (loadedFor == id) held else stored(`for` = id)
        }

    private fun stored(`for`: String): Snapshot =
        defaults.string(forKey = defaultsKeyPrefix + `for`)?.let { tryOrNull { decodeJSON<Snapshot>(it.encodeToByteArray()) } } ?: Snapshot()

    suspend fun dismiss(hint: DismissedHint) {
        if (!isAvailable) return
        adoptAccount()
        val waits = !DismissedHints.isDismissed(hint, `in` = snapshot.server) && hint.id !in snapshot.dismiss
        snapshot = snapshot.copy(
            restore = snapshot.restore - hint.id,
            dismiss = if (waits) snapshot.dismiss + hint.id else snapshot.dismiss,
        )
        persist()
        flush()
    }

    /** A family brings its members back with it. */
    suspend fun restore(hint: DismissedHint) {
        if (!isAvailable) return
        adoptAccount()
        fun covers(id: String) = id == hint.id || id.startsWith("${hint.id}.")
        val waits = snapshot.server.any(::covers) && hint.id !in snapshot.restore
        snapshot = snapshot.copy(
            dismiss = snapshot.dismiss.filterNot(::covers),
            localOnly = snapshot.localOnly.filterNot(::covers),
            restore = if (waits) snapshot.restore + hint.id else snapshot.restore,
        )
        persist()
        flush()
    }

    /** Sends what waits, then reads the list. */
    suspend fun refresh() {
        if (!isAvailable) return
        adoptAccount()
        val account = loadedFor
        flush()
        val fresh = tryOrNull { transport.list() } ?: return
        if (account != userID()) return
        snapshot = snapshot.copy(
            server = fresh,
            dismiss = snapshot.dismiss.filter { it !in fresh },
            restore = snapshot.restore.filter { id -> fresh.any { it == id || it.startsWith("$id.") } },
        )
        persist()
    }

    /** What still waits stays on the phone under the name of its account. */
    override fun clearOnLogout() {
        snapshot = Snapshot()
        loadedFor = null
    }

    private fun adoptAccount() {
        val id = userID() ?: return
        if (loadedFor == id) return
        loadedFor = id
        snapshot = stored(`for` = id)
    }

    private fun persist() {
        val id = loadedFor ?: return
        defaults.set(encodeJSON(snapshot).decodeToString(), forKey = defaultsKeyPrefix + id)
    }

    private suspend fun flush() {
        if (isFlushing) return
        isFlushing = true
        try {
            while (snapshot.dismiss.isNotEmpty() || snapshot.restore.isNotEmpty()) {
                val account = loadedFor
                val dismiss = snapshot.dismiss
                val restore = snapshot.restore
                val answer = try {
                    transport.change(dismiss = dismiss, restore = restore)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    if (error !is HLError || !isRefusedForGood(error)) return
                    null
                }
                if (account != userID() || account != loadedFor) return
                snapshot = snapshot.copy(
                    server = answer ?: snapshot.server,
                    dismiss = snapshot.dismiss - dismiss.toSet(),
                    restore = snapshot.restore - restore.toSet(),
                    localOnly = if (answer == null) (snapshot.localOnly + dismiss).distinct() else snapshot.localOnly,
                )
                persist()
            }
        } finally {
            isFlushing = false
        }
    }

    companion object {
        const val defaultsKeyPrefix = "hl.account.dismissedHints.v1."

        /** However often it is sent. */
        fun isRefusedForGood(error: HLError): Boolean =
            error is HLError.RefusedWithReason || (error is HLError.Server && error.status in setOf(400, 413, 415, 422))
    }
}

// inlined: settleAgainstServer: in refresh
