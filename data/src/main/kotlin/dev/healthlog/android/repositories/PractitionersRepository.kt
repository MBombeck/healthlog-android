package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.PractitionerEntry
import dev.healthlog.android.models.PractitionerEntryPage
import dev.healthlog.android.models.PractitionerSuggestions
import dev.healthlog.android.models.PractitionerWrite
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.services.IdempotencyKey

/**
 * The record's own address book, and what it already holds as suggestions. No
 * cache and no outbox: the list is read when the address book or a form opens,
 * never at the start.
 */
class PractitionersRepository(private val api: APIClientProtocol, private val swr: SWRCoordinator? = null) {
    /**
     * Every entry, by name; page by page while a page comes back full. An older
     * server ignores `offset` and sends its first page again, so a page without a
     * new entry is the end.
     */
    suspend fun list(): List<PractitionerEntry> {
        val entries = LinkedHashMap<String, PractitionerEntry>()
        var offset = 0
        repeat(maxPages) {
            val page = page(offset = offset)
            val before = entries.size
            for (entry in page.entries) entries.putIfAbsent(entry.id, entry)
            offset += page.rowCount
            if (entries.size == before || page.rowCount < pageLimit) return entries.values.toList()
        }
        return entries.values.toList()
    }

    private suspend fun page(offset: Int): PractitionerEntryPage {
        val query = listOfNotNull("limit" to pageLimit.toString(), if (offset > 0) "offset" to offset.toString() else null)
        return api.send(APIRequest.get<PractitionerEntryPage>(path, query = query))
    }

    /** The key makes a repeated send of the same body land once. */
    suspend fun create(body: PractitionerWrite, idempotencyKey: IdempotencyKey): PractitionerEntry =
        api.send(APIRequest.post<PractitionerEntry, _>(path, body, idempotencyKey = idempotencyKey))

    /** The records that name the entry show the new name, so their lists are read again. */
    suspend fun update(id: String, body: PractitionerWrite): PractitionerEntry {
        val saved = api.send(APIRequest.patch<PractitionerEntry, _>(path(id), body))
        swr?.invalidate(listOf(CacheKey.Visits, CacheKey.Vaccinations))
        return saved
    }

    /** The visits that name it keep its name. */
    suspend fun delete(id: String) = api.sendVoid(APIRequest.delete<EmptyPayload>(path(id)))

    /** Asked only of a server that lists `practitioners.suggestions`. */
    suspend fun suggestions(): PractitionerSuggestions = api.send(APIRequest.get<PractitionerSuggestions>("$path/suggestions"))

    companion object {
        const val path = "/api/practitioners"

        /** The largest page of the server. */
        const val pageLimit = 200

        /** Far more pages than an address book has; it only ends the reading. */
        const val maxPages = 25

        internal fun path(id: String): String = "$path/${VisitsRepository.escaped(id)}"
    }
}
