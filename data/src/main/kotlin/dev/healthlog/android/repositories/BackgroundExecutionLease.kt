package dev.healthlog.android.repositories

/** Time in the background around something that must not be cut off half way. */
interface BackgroundExecutionLeasing {
    /** Null WITHOUT running [body] when no time was granted. Not something to try again in the same moment. */
    suspend fun <T : Any> withLease(named: String, body: suspend () -> T): T?
}

/** Always grants. */
class UnconditionalBackgroundExecutionLease : BackgroundExecutionLeasing {
    override suspend fun <T : Any> withLease(named: String, body: suspend () -> T): T = body()
}

// omitted: UIKitBackgroundExecutionLease, Expiry, attach, expire, markEnded: the assertion of iOS. What keeps an app of Android alive is a job, and the first one comes with the sync module
