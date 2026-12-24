package dev.healthlog.android.repositories

import dev.healthlog.android.services.APIClient
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.EndpointRouteTemplate
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** The `meta` of a list the server may cut. */
@Serializable(with = ListCapMeta.Serializer::class)
data class ListCapMeta(val truncated: Boolean, val limit: Int?) {
    internal object Serializer : HandWrittenCodable<ListCapMeta>("ListCapMeta") {
        override fun init(c: KeyedDecodingContainer) = ListCapMeta(
            truncated = tryOrNull { c.decodeIfPresent<Boolean>("truncated") } ?: false,
            limit = tryOrNull { c.decodeIfPresent<Int>("limit") },
        )
    }
}

/** One answer with the cap the server reported beside it. */
data class ListPage<T>(
    val data: T,
    /** Null on an older server, and from a transport that cannot see it. */
    val cap: ListCapMeta?,
)

@Serializable(with = ListCapEnvelope.Serializer::class)
private data class ListCapEnvelope(val meta: ListCapMeta?) {
    object Serializer : HandWrittenCodable<ListCapEnvelope>("ListCapEnvelope") {
        override fun init(c: KeyedDecodingContainer) = ListCapEnvelope(tryOrNull { c.decodeIfPresent<ListCapMeta>("meta") })
    }
}

// inlined: ListPageReading: only `APIClient` sees the envelope, `listPage` asks for it by its type

/** The same request as `send`, with the cap from the envelope beside the data. */
suspend fun <T : Any> APIClient.sendListPage(request: APIRequest<T>): ListPage<T> = withContext(isolation) {
    diagnosing(request) {
        val (data, response) = download(request.reading(kotlinx.serialization.builtins.ByteArraySerializer()))
        val payload = recordingFailure(request.method, request.path, response, data) { decodePayload(request, data, status = response.statusCode) }
        ListPage(payload, tryOrNull { hlJson.decodeFromString(ListCapEnvelope.Serializer, data.decodeToString()) }?.meta)
    }
}

/** A list with its cap when the transport can see it. */
suspend fun <T : Any> APIClientProtocol.listPage(request: APIRequest<T>): ListPage<T> =
    if (this is APIClient) sendListPage(request) else ListPage(send(request), cap = null)

/** How the app honours `meta.truncated` on the lists it reads. */
internal object CappedListReader {
    const val maxPages = 20
    const val allergiesCeiling = 200
    const val familyHistoryCeiling = 200
    const val personalRecordsCeiling = 500
    const val sideEffectsCeiling = 200

    /** Reads every page of a list with an `offset` while the server says it was cut. */
    suspend inline fun <reified Page : Any, Item> readAllPages(
        api: APIClientProtocol,
        path: String,
        query: List<Pair<String, String>>,
        noinline items: (Page) -> List<Item>,
    ): List<Item> = readAllPagesKeepingFirst(api, path, query, items).first

    /** The rows, and the first page for what stands beside them. */
    suspend inline fun <reified Page : Any, Item> readAllPagesKeepingFirst(
        api: APIClientProtocol,
        path: String,
        query: List<Pair<String, String>>,
        noinline items: (Page) -> List<Item>,
    ): Pair<List<Item>, Page?> {
        val rows = mutableListOf<Item>()
        var first: Page? = null
        var pageQuery = query
        repeat(maxPages) {
            val answer = api.listPage(APIRequest.get<Page>(path, query = pageQuery))
            if (first == null) first = answer.data
            val pageRows = items(answer.data)
            rows += pageRows
            if (answer.cap?.truncated != true || pageRows.isEmpty()) return rows to first
            pageQuery = query.filter { it.first != "offset" } + ("offset" to rows.size.toString())
        }
        logCut(path)
        return rows to first
    }

    /** Reads a list without an `offset`. Cut, it is asked for once more at the most the route gives. */
    suspend inline fun <reified Page : Any> readUpToCeiling(
        api: APIClientProtocol,
        path: String,
        query: List<Pair<String, String>>,
        limit: Int,
        ceiling: Int,
    ): Page {
        val first = api.listPage(APIRequest.get<Page>(path, query = query))
        if (first.cap?.truncated != true) return first.data
        if (limit >= ceiling) {
            logCut(path)
            return first.data
        }
        val widened = query.filter { it.first != "limit" } + ("limit" to ceiling.toString())
        val second = api.listPage(APIRequest.get<Page>(path, query = widened))
        if (second.cap?.truncated == true) logCut(path)
        return second.data
    }

    /** A list the server cut and the app cannot read further. */
    fun logCut(path: String) = HLLog.api.info("Capped list still partial after reading on: ${EndpointRouteTemplate.template(path)}")
}
