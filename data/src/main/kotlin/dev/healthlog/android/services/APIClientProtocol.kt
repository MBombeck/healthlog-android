package dev.healthlog.android.services

import dev.healthlog.android.models.APIEnvelope
import dev.healthlog.android.models.APIEnvelopeMeta
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HTTPURLResponse
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.serialization.builtins.ByteArraySerializer

/** Everything the repositories need of the network. Swift declares it at the top of `APIClient.swift`. */
interface APIClientProtocol : WebLoginRouteProbing {
    suspend fun <T : Any> send(request: APIRequest<T>): T
    suspend fun sendVoid(request: APIRequest<EmptyPayload>)

    /** The bytes as they came. */
    suspend fun download(request: APIRequest<ByteArray>): Pair<ByteArray, HTTPURLResponse>

    /**
     * The answer line by line as it arrives. Everything a refusal says is thrown
     * before the first line. This one here waits for all of it, which is enough
     * for a stand-in; [APIClient] has the real one.
     */
    suspend fun streamLines(request: APIRequest<ByteArray>): Flow<String> = download(request).first.decodeToString().lineSequence().asFlow()

    /** Removes what a session may have kept of its answers. Part of every sign-out. */
    suspend fun purgeCachedResponses() = Unit

    /**
     * Ends the reads several callers share. They belong to no caller, so none of
     * the cancelled ones ends them; only the end of the account does.
     */
    suspend fun cancelSharedReads() = Unit
}

/** Data and `meta` together, also when the data is null. [APIClientProtocol.send] would take that for an error. */
suspend fun <T : Any> APIClientProtocol.sendEnvelope(request: APIRequest<T>): Pair<T?, APIEnvelopeMeta?> {
    val (data, response) = download(request.reading(ByteArraySerializer()))
    val text = data.decodeToString()
    val envelope = tryOrNull { hlJson.decodeFromString(APIEnvelope.Serializer(request.response), text) }
    if (envelope == null) {
        // A proxy that strips the frame.
        tryOrNull { hlJson.decodeFromString(request.response, text) }?.let { return it to null }
        throw HLError.Decoding("sendEnvelope: could not decode envelope for ${request.path}")
    }
    val error = envelope.error
    if (error != null) throw HLError.Server(response.statusCode, envelope.meta?.errorCode ?: envelope.errorCode, error)
    return envelope.data to envelope.meta
}

/** `GET /api/version`, without a sign-in. */
suspend fun APIClientProtocol.fetchServerVersion(): ServerVersionInfo = send(APIRequest.get<ServerVersionInfo>("/api/version"))
