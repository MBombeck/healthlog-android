package dev.healthlog.android.porting

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext

// region actor
class SWRCoordinator(dispatcher: CoroutineDispatcher = Dispatchers.Default) {
    private val isolation = dispatcher.limitedParallelism(1)
    private val tasks = CoroutineScope(SupervisorJob() + isolation)
    private val inflight = mutableMapOf<String, Deferred<Any>>()

    suspend fun <T : Any> revalidateSingleFlight(key: String, fetch: suspend () -> T): T = withContext(isolation) {
        val existing = inflight[key]
        if (existing != null) {
            @Suppress("UNCHECKED_CAST")
            return@withContext withContext(NonCancellable) { existing.await() } as T
        }
        val task = tasks.async { fetch() }
        inflight[key] = task
        try {
            withContext(NonCancellable) { task.await() }
        } finally {
            inflight.remove(key)
        }
    }

    // nonisolated: touches no state, so it needs no hop.
    fun describe(key: String): String = "swr:$key"
}
// endregion
