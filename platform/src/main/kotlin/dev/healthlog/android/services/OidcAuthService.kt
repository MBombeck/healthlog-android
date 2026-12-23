package dev.healthlog.android.services

import dev.healthlog.android.util.URL
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** The one driver of both sign-ins through the browser. A new visit ends the last one. */
class OidcWebAuthenticationSessionDriver(private val sessionFactory: WebAuthenticationSessionCreating) : OidcAuthenticating {
    private class Operation(val session: WebAuthenticationSession, val continuation: CancellableContinuation<OidcAuthOutcome>)

    private var operation: Operation? = null

    override suspend fun authenticate(loginURL: URL, callbackScheme: String): OidcAuthOutcome = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { continuation ->
            operation?.let { complete(it, OidcAuthOutcome.Canceled, cancelsSession = true) }
            lateinit var current: Operation
            val session = sessionFactory.makeSession(loginURL, callbackScheme) { callbackURL ->
                complete(current, if (callbackURL != null) OidcAuthOutcome.Callback(callbackURL) else OidcAuthOutcome.Canceled)
            }
            current = Operation(session, continuation)
            operation = current
            continuation.invokeOnCancellation { session.cancel() }
            if (!session.start()) complete(current, OidcAuthOutcome.Failed)
        }
    }

    /** Only the visit that is open now may say anything. */
    private fun complete(of: Operation, outcome: OidcAuthOutcome, cancelsSession: Boolean = false) {
        if (operation !== of) return
        operation = null
        if (cancelsSession) of.session.cancel()
        if (of.continuation.isActive) of.continuation.resume(outcome)
    }
}
