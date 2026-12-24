package dev.healthlog.android.fhir

import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.queryItems
import dev.healthlog.android.util.stringValue
import dev.healthlog.android.util.swiftInt
import dev.healthlog.android.util.url
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral

/**
 * The record as FHIR, `GET /api/fhir/Patient/$everything`, page by page and put
 * together as one bundle. The server cuts it to the saved choice of the
 * account; whoever never saved one gets an empty bundle with a healthy 200, so
 * the number of entries goes along. The resources stay as they came.
 */
class ServerFHIREverythingService(private val api: APIClientProtocol) {
    class EverythingBundle(val json: ByteArray, val entryCount: Int) {
        val isEmpty: Boolean
            get() = entryCount == 0
    }

    suspend fun fetchEverything(): EverythingBundle {
        val combined = fetchEverythingBundle()
        val text = pretty.encodeToString(JsonElement.serializer(), sorted(combined))
        return EverythingBundle(json = text.encodeToByteArray(), entryCount = (combined["entry"] as? JsonArray)?.size ?: 0)
    }

    private suspend fun fetchEverythingBundle(): JsonObject {
        val accumulatedEntries = mutableListOf<JsonElement>()
        var total: JsonElement? = null
        var nextQuery: List<Pair<String, String>>? = listOf("_count" to "$pageCount", "_offset" to "0")
        var pages = 0
        // A server that sends the same page as the next one must not be asked for ever.
        var lastOffset: Int? = null
        while (pages < maxPages) {
            val query = nextQuery ?: break
            pages += 1
            val page = fetchPage(query)
            if (total == null) total = page["total"]
            accumulatedEntries += (page["entry"] as? JsonArray).orEmpty()
            val currentOffset = query.firstOrNull { it.first == "_offset" }?.second?.swiftInt()
            if (currentOffset != null && currentOffset == lastOffset) break
            lastOffset = currentOffset
            nextQuery = nextPageQuery(page)
        }
        return JsonObject(
            buildMap {
                put("resourceType", JsonPrimitive("Bundle"))
                put("type", JsonPrimitive("searchset"))
                total?.let { put("total", it) }
                if (accumulatedEntries.isNotEmpty()) put("entry", JsonArray(accumulatedEntries))
            },
        )
    }

    private suspend fun fetchPage(query: List<Pair<String, String>>): JsonObject {
        val request = APIRequest<ByteArray>(
            method = HTTPMethod.get,
            path = "/api/fhir/Patient/\$everything",
            query = query,
            extraHeaders = mapOf("Accept" to "application/fhir+json"),
            // A 429 is an answer of FHIR and not one to repeat.
            maxRetries = 0,
        )
        val page = hlJson.parseToJsonElement(api.download(request).first.decodeToString()) as? JsonObject
        if (page == null || page["resourceType"].stringValue != "Bundle") throw SerializationException("no FHIR bundle")
        return page
    }

    companion object {
        /** 40,000 resources, far more than any record has. */
        private const val maxPages = 200
        private const val pageCount = 200
        private val pretty = Json { prettyPrint = true }

        /** The query of the `next` link, null on the last page. The address may be relative; only its query counts. */
        internal fun nextPageQuery(from: JsonObject): List<Pair<String, String>>? {
            val next = (from["link"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
                .firstOrNull { it["relation"].stringValue?.lowercase() == "next" }
            return next?.get("url").stringValue?.let(::url)?.queryItems.orEmpty()
                .mapNotNull { (name, value) -> value?.let { name to it } }.ifEmpty { null }
        }

        @OptIn(ExperimentalSerializationApi::class)
        private fun sorted(element: JsonElement): JsonElement = when (element) {
            is JsonObject -> JsonObject(element.toSortedMap().mapValues { sorted(it.value) })
            is JsonArray -> JsonArray(element.map(::sorted))
            // Written as a number it would lose its last zero, and 1.10 says how exactly somebody measured.
            is JsonPrimitive -> if (element.isString || element is JsonNull) element else JsonUnquotedLiteral(element.content)
        }
    }
}

// inlined: decoder: `hlJson`
// inlined: /api/fhir/Patient/$everything: the path of fetchPage, with the dollar sign escaped
