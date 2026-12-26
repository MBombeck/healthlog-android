package dev.healthlog.android.stores

import dev.healthlog.android.models.AccountAccessEntry
import dev.healthlog.android.services.APIClient
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.isAtLeast
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import kotlinx.serialization.Serializable

/**
 * `POST /api/search`: one search over everything recorded. It only reads, and
 * it is a POST because what a person looks for is health data and stays out of
 * addresses and their logs. Neither the words nor the answer are kept.
 */
class RecordSearchRepository(private val api: APIClientProtocol) {
    @Serializable
    private data class Body(val q: String, val limit: Int)

    /** Not sent again by the client: the person types on, and a search the server holds back is asked again by the store. */
    suspend fun search(query: String, limit: Int): RecordSearchAnswer =
        api.send(APIRequest(HTTPMethod.post, APIClient.recordSearchPath, body = encodeJSON(Body(query, limit)), maxRetries = 0))

    companion object {
        /** The bounds of the server, in UTF-16 units. */
        val queryLength = 2..100

        /** Hits of each kind in a first answer, and the most the server gives. */
        const val firstLimit = 5
        const val fullLimit = 20

        /** As it goes out. Null while there is too little to search for. */
        fun wireQuery(typed: String): String? {
            val trimmed = typed.trimmingWhitespacesAndNewlines()
            var end = minOf(trimmed.length, queryLength.last)
            // Never through the middle of a character.
            if (end in 1 until trimmed.length && trimmed[end - 1].isHighSurrogate()) end -= 1
            return trimmed.take(end).takeIf { it.length >= queryLength.first }
        }
    }
}

/** Whether the search is offered: the server has it and did not refuse it, and the record is one's own or shared as a whole. */
object RecordSearchAvailability {
    const val minimumServerVersion = "1.42.2"

    fun isAvailable(serverVersion: String?, active: AccountAccessEntry?, isRefused: Boolean): Boolean = when {
        isRefused || active?.allowsWholeRecord(write = false) == false -> false
        serverVersion == null -> true
        else -> ServerVersionInfo(serverVersion).isAtLeast(minimumServerVersion)
    }

    /** A server without the route, or a share that does not reach the whole record. Neither is an error to show. */
    fun isRefusal(error: Throwable): Boolean = when (error) {
        is HLError.Server -> error.status in setOf(403, 404, 405)
        is HLError.ModuleDisabled -> true
        else -> false
    }
}
