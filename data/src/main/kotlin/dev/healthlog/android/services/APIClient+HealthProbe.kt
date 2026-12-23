package dev.healthlog.android.services

import dev.healthlog.android.util.URLRequest
import dev.healthlog.android.util.appendingPathComponent
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** Whether the server answers. A hotel network says "connected" and lets nothing through. */
suspend fun APIClient.probeReachable(timeout: Double = 4.0): Boolean = probeHealth(timeout).reachable

/** `GET /api/health`: whether it answered, and whether it says that it is unwell. */
suspend fun APIClient.probeHealth(timeout: Double = 4.0): HealthProbeOutcome = withContext(isolation) {
    // Without a server nothing goes out.
    val baseURL = environment.baseURL ?: return@withContext HealthProbeOutcome.unreachable
    val req = URLRequest(baseURL.appendingPathComponent("/api/health"))
    applySessionHeaders(to = req)
    req.setValue("application/json", forHTTPHeaderField = "Accept")
    req.ignoresCache = true
    req.timeoutInterval = maxOf(1.0, timeout)
    environment.applyAccessHeaders(to = req)
    try {
        // The session that does not wait for a network: this is the question whether there is one.
        val (data, http) = authSession.data(req)
        APIClient.healthOutcome(data, http.statusCode)
    } catch (_: URLError) {
        HLLog.api.debug("health probe failed: not reachable")
        HealthProbeOutcome.unreachable
    }
}

internal fun APIClient.Companion.isHealthEnvelope(data: ByteArray): Boolean = healthResponse(data) != null

private fun healthResponse(data: ByteArray): HealthProbeResponse? =
    tryOrNull { decodeJSON<HealthProbeResponse>(data) }?.takeIf { it.status.isNotEmpty() }

/** Reachable only with our own answer, so the page of a hotel network does not count. */
internal fun APIClient.Companion.healthOutcome(data: ByteArray, statusCode: Int): HealthProbeOutcome {
    val probe = healthResponse(data) ?: return HealthProbeOutcome.unreachable
    val degraded = statusCode == 503 || probe.status.lowercase() == "degraded"
    return HealthProbeOutcome(
        reachable = true,
        degraded = degraded,
        serverKeyMismatch = degraded && probe.reason == HealthProbeResponse.keyMismatchReason,
    )
}

@Serializable
internal data class HealthProbeResponse(
    val status: String,
    /** Only for something a person has to fix. */
    val reason: String? = null,
) {
    companion object {
        const val keyMismatchReason = "encryption_key_mismatch"
    }
}

data class HealthProbeOutcome(
    val reachable: Boolean,
    /** The server is there, but its database or its worker is not. */
    val degraded: Boolean,
    /** Its key does not fit its data. Every other route answers 503 meanwhile. */
    val serverKeyMismatch: Boolean = false,
) {
    companion object {
        val unreachable = HealthProbeOutcome(reachable = false, degraded = false)
    }
}

/** The last outcome, for whoever must not count a failure against a write while the server is unwell. */
class ServerHealthSignal(dispatcher: CoroutineDispatcher = Dispatchers.Default) {
    private val isolation = dispatcher.limitedParallelism(1)
    private var lastOutcome: HealthProbeOutcome = HealthProbeOutcome.unreachable

    suspend fun lastOutcome(): HealthProbeOutcome = withContext(isolation) { lastOutcome }

    suspend fun record(outcome: HealthProbeOutcome) = withContext(isolation) { lastOutcome = outcome }

    suspend fun isKnownDegraded(): Boolean = withContext(isolation) { lastOutcome.reachable && lastOutcome.degraded }
}
