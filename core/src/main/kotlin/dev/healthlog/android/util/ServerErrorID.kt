package dev.healthlog.android.util

import kotlinx.serialization.json.JsonObject

/** The server's id for a failed request: `meta.requestId`, or the `x-request-id` header. */
object ServerErrorID {
    const val headerName = "x-request-id"

    /** A 2xx body is never read: it does not carry the field. */
    fun extract(from: HTTPURLResponse, body: ByteArray): String? {
        val bodyID = if (from.statusCode in 200..299) null else fields(body).requestId
        return bodyID ?: wellFormed(from.value(forHTTPHeaderField = headerName))
    }

    /** What the operator searches for. */
    fun short(id: String): String = id.take(8)

    internal data class Fields(val requestId: String?, val errorCode: String?)

    /** `meta.errorCode`, else the older top-level `errorCode`, as `ensureSuccess` reads them. */
    internal fun fields(body: ByteArray): Fields {
        if (body.isEmpty() || body.size > maxEnvelopeBytes) return Fields(null, null)
        val root = jsonObject(with = body) ?: return Fields(null, null)
        val meta = root["meta"] as? JsonObject
        val code = wellFormedCode(meta?.get("errorCode").stringValue) ?: wellFormedCode(root["errorCode"].stringValue)
        return Fields(wellFormed(meta?.get("requestId").stringValue), code)
    }

    internal fun wellFormed(value: String?): String? =
        value?.takeIf { it.length in 8..64 && it.all { char -> isASCIIAlphanumeric(char) || char == '-' } }

    /** Anything with other characters is prose, not a code. */
    internal fun wellFormedCode(value: String?): String? =
        value?.takeIf { it.length in 1..80 && it.all { char -> isASCIIAlphanumeric(char) || char in "._:-" } }

    private fun isASCIIAlphanumeric(char: Char): Boolean = char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9'

    private const val maxEnvelopeBytes = 64 * 1024
}
