package dev.healthlog.android.services

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.encoding.encodeStructure
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.serializer

enum class HTTPMethod(override val rawValue: String) : RawRepresentable {
    get("GET"),
    post("POST"),
    put("PUT"),
    patch("PATCH"),
    delete("DELETE"),
    ;

    val requiresIdempotency: Boolean
        get() = when (this) {
            post, put, patch -> true
            get, delete -> false
        }
}

/** One request. [response] knows how to read the answer; Swift has that in the type alone. */
class APIRequest<Response : Any>(
    val response: KSerializer<Response>,
    val method: HTTPMethod,
    val path: String,
    val query: List<Pair<String, String>> = emptyList(),
    val body: ByteArray? = null,
    val extraHeaders: Map<String, String> = emptyMap(),
    val idempotencyKey: IdempotencyKey = IdempotencyKey(),
    val maxRetries: Int = 3,
    /** For a sign-in someone waits for: does not wait for a network and gives up early. */
    val failFast: Boolean = false,
    /** The answer arrives piece by piece. */
    val streaming: Boolean = false,
    /** False for a request that carries the bearer of its own session: a 401 must not end the one of now. */
    val allowsAuthenticationRecovery: Boolean = true,
    /** See [sentOnce]. */
    val onlyOnce: Boolean = false,
) {
    /** The same request, its answer read as [other]. */
    fun <Other : Any> reading(other: KSerializer<Other>): APIRequest<Other> = APIRequest(
        other, method, path, query, body, extraHeaders, idempotencyKey, maxRetries, failFast, streaming, allowsAuthenticationRecovery,
        onlyOnce,
    )

    /**
     * For a route that keeps no key and makes something that gives access: each time it arrives there is one more. Not
     * sent again by the client nor by the connection below it. After an unclear answer the caller reads the list.
     */
    fun sentOnce(): APIRequest<Response> = APIRequest(
        response, method, path, query, body, extraHeaders, idempotencyKey, maxRetries = 0, failFast, streaming, allowsAuthenticationRecovery,
        onlyOnce = true,
    )

    /** The server spends the elevation when it acts, so such a request is never sent twice. */
    fun withStepUpElevation(elevation: String?): APIRequest<Response> {
        if (elevation.isNullOrEmpty()) return this
        return APIRequest(
            response, method, path, query, body, extraHeaders + (SecurityHTTPHeader.stepUp to elevation), idempotencyKey,
            maxRetries = 0, failFast, streaming, allowsAuthenticationRecovery, onlyOnce = true,
        )
    }

    companion object {
        inline operator fun <reified Response : Any> invoke(
            method: HTTPMethod,
            path: String,
            query: List<Pair<String, String>> = emptyList(),
            body: ByteArray? = null,
            extraHeaders: Map<String, String> = emptyMap(),
            idempotencyKey: IdempotencyKey = IdempotencyKey(),
            maxRetries: Int = 3,
            failFast: Boolean = false,
            streaming: Boolean = false,
            allowsAuthenticationRecovery: Boolean = true,
        ): APIRequest<Response> = APIRequest(
            serializer<Response>(), method, path, query, body, extraHeaders, idempotencyKey, maxRetries, failFast, streaming,
            allowsAuthenticationRecovery,
        )

        inline fun <reified Response : Any> get(path: String, query: List<Pair<String, String>> = emptyList()): APIRequest<Response> =
            APIRequest<Response>(method = HTTPMethod.get, path = path, query = query)

        inline fun <reified Response : Any, reified Body> post(
            path: String,
            body: Body,
            idempotencyKey: IdempotencyKey = IdempotencyKey(),
            maxRetries: Int = 3,
            failFast: Boolean = false,
        ): APIRequest<Response> = APIRequest<Response>(
            method = HTTPMethod.post, path = path, body = encodeJSON(body), idempotencyKey = idempotencyKey, maxRetries = maxRetries,
            failFast = failFast,
        )

        inline fun <reified Response : Any, reified Body> patch(
            path: String,
            body: Body,
            idempotencyKey: IdempotencyKey = IdempotencyKey(),
            maxRetries: Int = 3,
        ): APIRequest<Response> = APIRequest<Response>(
            method = HTTPMethod.patch, path = path, body = encodeJSON(body), idempotencyKey = idempotencyKey, maxRetries = maxRetries,
        )

        inline fun <reified Response : Any, reified Body> put(
            path: String,
            body: Body,
            idempotencyKey: IdempotencyKey = IdempotencyKey(),
            maxRetries: Int = 3,
        ): APIRequest<Response> = APIRequest<Response>(
            method = HTTPMethod.put, path = path, body = encodeJSON(body), idempotencyKey = idempotencyKey, maxRetries = maxRetries,
        )

        inline fun <reified Response : Any> delete(path: String, idempotencyKey: IdempotencyKey = IdempotencyKey()): APIRequest<Response> =
            APIRequest<Response>(method = HTTPMethod.delete, path = path, idempotencyKey = idempotencyKey)

        /** A delete with a body, for routes that take a list of ids. */
        inline fun <reified Response : Any, reified Body> deleteWithBody(
            path: String,
            body: Body,
            idempotencyKey: IdempotencyKey = IdempotencyKey(),
        ): APIRequest<Response> =
            APIRequest<Response>(method = HTTPMethod.delete, path = path, body = encodeJSON(body), idempotencyKey = idempotencyKey)
    }
}

/** For an answer without a content of interest: `{}`, nothing, or anything else. */
@Serializable(with = EmptyResponseSerializer::class)
class EmptyResponse

internal object EmptyResponseSerializer : AnyJSONSerializer<EmptyResponse>("EmptyResponse", ::EmptyResponse)

/** Reads any JSON as the same value, as a Swift type without properties does. */
abstract class AnyJSONSerializer<T : Any>(name: String, private val create: () -> T) : KSerializer<T> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor(name)

    override fun deserialize(decoder: Decoder): T {
        (decoder as JsonDecoder).decodeJsonElement()
        return create()
    }

    override fun serialize(encoder: Encoder, value: T) = encoder.encodeStructure(descriptor) {}
}

/** The wire header with a single-use proof. */
object SecurityHTTPHeader {
    const val stepUp = "X-Step-Up"
}

/**
 * The account a request must be sent for. The outbox sends rows of one
 * account, and the bearer is read when the request is built: a sign-out of A
 * and a sign-in of B in between would file A's dose under B.
 */
class RequestOwnerBinding(val owner: String?) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<RequestOwnerBinding> {
        /**
         * Whether [signedIn] may send for the bound [owner]. No binding admits
         * anyone. Nobody signed in admits too: that request carries no bearer
         * and comes back 401. Only another account is refused.
         */
        fun admits(owner: String?, signedIn: String?): Boolean {
            val bound = canonical(owner) ?: return true
            val current = canonical(signedIn) ?: return true
            return bound == current
        }

        fun canonical(value: String?): String? = value?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }
    }
}

// omitted: hlDefault: is hlJson, see JSONDecoder+HLDefault.kt
