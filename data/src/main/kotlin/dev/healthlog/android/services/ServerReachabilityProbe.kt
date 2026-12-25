package dev.healthlog.android.services

import dev.healthlog.android.util.Bundle
import dev.healthlog.android.util.ServerAccessHeader
import dev.healthlog.android.util.ServerAccessHeaders
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.URLRequest
import dev.healthlog.android.util.hostName
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.url
import okhttp3.OkHttpClient

/** "Is this a HealthLog server?", asked before the app takes on a new address. */
class ServerReachabilityProbe(
    private val pinner: CertificatePinner = CertificatePinner(fromBundle = Bundle.main),
    private val httpClient: OkHttpClient = OkHttpClient(),
) {
    /** The page words it. */
    sealed interface Outcome {
        data object MalformedURL : Outcome
        data object Reachable : Outcome

        /** 404: someone else answers there. */
        data object NotHealthLogServer : Outcome

        /** 503: still starting. Worth another try in a moment. */
        data object ServerStarting : Outcome
        data class UnexpectedStatus(val status: Int) : Outcome

        /** Another host answered, which is what a proxy does with a request that lacks its headers. */
        data class RedirectedToOtherHost(val host: String) : Outcome
        /** [message] is written for the person: the network stack of Android only speaks English. */
        data class TransportFailure(val message: String) : Outcome
    }

    suspend fun probe(url: URL, userAgent: String, accessHeaders: List<ServerAccessHeader> = emptyList()): Outcome {
        val authority = url.rawAuthority ?: return Outcome.MalformedURL
        val probeURL = url("${url.scheme}://$authority/api/auth/registration-status") ?: return Outcome.MalformedURL
        val request = URLRequest(probeURL)
        request.setValue("application/json", forHTTPHeaderField = "Accept")
        request.setValue(userAgent, forHTTPHeaderField = "User-Agent")
        request.timeoutInterval = 10.0
        ServerAccessHeaders.apply(accessHeaders, to = request)
        return try {
            val (_, http) = healthLogProbeSession(pinner, httpClient).data(request)
            classify(http.statusCode, requestedURL = probeURL, answeredURL = http.url)
        } catch (error: URLError) {
            Outcome.TransportFailure(sentence(error.code))
        }
    }

    companion object {
        private fun sentence(code: URLError.Code): String = when (code) {
            URLError.Code.cannotFindHost -> localized("android.probe.unknownHost")
            URLError.Code.secureConnectionFailed -> localized("android.probe.certificate")
            else -> localized("android.probe.noAnswer")
        }

        internal fun classify(statusCode: Int, requestedURL: URL, answeredURL: URL?): Outcome = when {
            answeredURL != null && !ServerAccessHeaders.isSameHost(requestedURL, answeredURL) ->
                Outcome.RedirectedToOtherHost(answeredURL.hostName.orEmpty())
            statusCode in 200..299 -> Outcome.Reachable
            statusCode == 404 -> Outcome.NotHealthLogServer
            statusCode == 503 -> Outcome.ServerStarting
            else -> Outcome.UnexpectedStatus(statusCode)
        }
    }
}

// omitted: nonHTTPResponse: OkHttp speaks nothing else
