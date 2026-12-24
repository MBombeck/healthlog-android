package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.PractitionerEntry
import dev.healthlog.android.models.PractitionerSuggestions
import dev.healthlog.android.models.PractitionerWrite
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.repositories.PractitionersRepository
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.localizedStandardCompare
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException

/**
 * The address book of the record: doctors and practices, by name. Read when the
 * address book or a form that offers it opens, never at the start.
 *
 * Who treats a person is part of their record. The store is cleared on a
 * sign-out and when another record is selected; an answer that arrives after
 * that is dropped.
 */
class PractitionersStore(private val repository: PractitionersRepository, private val defaults: UserDefaults = UserDefaults.standard) : LogoutClearable {
    var entries: List<PractitionerEntry> by mutableStateOf(emptyList())
        private set
    var hasLoaded by mutableStateOf(false)
        private set

    /** The last read failed and there is nothing to show. */
    var hasFailed by mutableStateOf(false)
        private set
    private var generation = 0

    fun entry(id: String?): PractitionerEntry? = if (id == null) null else entries.firstOrNull { it.id == id }

    /** A failure keeps what is known. */
    suspend fun load() {
        val started = generation
        try {
            val fetched = repository.list()
            if (started != generation) return
            entries = sorted(fetched)
            hasLoaded = true
            hasFailed = false
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started != generation) return
            HLLog.ui.error("Address book request failed: ${error::class.simpleName}")
            hasFailed = !hasLoaded
        }
    }

    /** What the form offers while an entry is typed; nothing on a server without the route. */
    suspend fun suggestions(): PractitionerSuggestions {
        if (!ServerFeatureKeys.isOpen(ServerFeatureKey.practitionerSuggestions, defaults = defaults)) return PractitionerSuggestions.none
        return tryOrNull { repository.suggestions() } ?: PractitionerSuggestions.none
    }

    /** What a save came to: the entry, or what the form says. */
    sealed interface SaveResult {
        data class Saved(val entry: PractitionerEntry) : SaveResult
        data class Refused(val sentence: String) : SaveResult
    }

    /** [CreateAttempt.filed] tells whether [body] was filed or an earlier try whose answer had been lost. */
    suspend fun create(body: PractitionerWrite, attempt: CreateAttempt<PractitionerWrite>): SaveResult =
        write { repository -> attempt.send(body) { sent, key -> repository.create(sent, idempotencyKey = key) } }

    suspend fun update(id: String, body: PractitionerWrite): SaveResult = write { it.update(id = id, body = body) }

    private suspend fun write(send: suspend (PractitionersRepository) -> PractitionerEntry): SaveResult {
        val started = generation
        return try {
            val saved = send(repository)
            if (started != generation) return SaveResult.Refused("")
            entries = sorted(entries.filter { it.id != saved.id } + saved)
            SaveResult.Saved(saved)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            SaveResult.Refused(sentence(error, fallback = "practitioners.saveFailed"))
        }
    }

    /** The visits keep its name. Null when it is gone. */
    suspend fun delete(entry: PractitionerEntry): String? {
        val started = generation
        try {
            repository.delete(id = entry.id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if ((error as? HLError.Server)?.status != 404) return sentence(error, fallback = "practitioners.deleteFailed")
        }
        if (started == generation) entries = entries.filter { it.id != entry.id }
        return null
    }

    override fun clearOnLogout() {
        generation += 1
        entries = emptyList()
        hasLoaded = false
        hasFailed = false
    }

    private fun sentence(`for`: Exception, fallback: String): String {
        HLLog.ui.error("Address book write failed: ${`for`::class.simpleName}")
        if (`for` is HLError.Server && (`for`.status == 404 || `for`.status == 422 || `for`.status == 409)) {
            return localized(if (`for`.status == 404) "practitioners.notFound" else fallback)
        }
        return HLError.userFacingText(`for`)
    }

    companion object {
        internal fun sorted(list: List<PractitionerEntry>): List<PractitionerEntry> =
            list.sortedWith { one, other -> localizedStandardCompare(one.name.orEmpty(), other.name.orEmpty()).takeIf { it != 0 } ?: one.id.compareTo(other.id) }
    }
}

// omitted: writesAllowed: the demonstration that ships inside the iPhone app; this app has none
// omitted: seedForTesting: the tests answer the requests
