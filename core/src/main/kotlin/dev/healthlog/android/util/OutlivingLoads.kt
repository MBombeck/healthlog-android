package dev.healthlog.android.util

import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * **Loads that run to their end although their page went away.**
 *
 * A page that leaves takes its effects along. Somebody who looked into Insights
 * for a second and went back threw away every request on the wire, and the next
 * look sent them all again. Such a load runs here instead, in a task of its own
 * (`HlFreshTask(outlivesView = true)`).
 *
 * What the end of the page no longer stops, the end of the account must. Every
 * sign-out, change of the server or the record and every data reset calls
 * [cancelAll] before it drops a cache or clears a store, and [settle] after the
 * caches are gone, so a load of the old account neither starts another request
 * nor writes into a store that was just emptied.
 */
class OutlivingLoads {
    private val running = mutableMapOf<UUID, Job>()

    val isIdle: Boolean
        get() = running.isEmpty()

    fun start(load: suspend () -> Unit): Job {
        val id = UUID.randomUUID()
        val task = Task {
            try {
                withContext(current.asContextElement(id)) { load() }
            } finally {
                running.remove(id)
            }
        }
        running[id] = task
        // Cancelled before its first step it never gets to the line above.
        task.invokeOnCompletion { if (it is CancellationException) running.remove(id) }
        return task
    }

    fun cancelAll() {
        for (task in running.values.toList()) task.cancel()
    }

    /**
     * Waits until the cancelled loads have ended, [within] milliseconds at the
     * most: a sign-out must never hang on a request that ignores its end.
     */
    suspend fun settle(within: Long = 1_000) {
        val own = current.get()
        val deadline = System.nanoTime() + within * 1_000_000
        // A sign-out from within a load runs in a task that was just cancelled itself; its wait and what follows must go on.
        withContext(NonCancellable) {
            while (running.keys.any { it != own } && System.nanoTime() < deadline) {
                withContext(Dispatchers.Default) { delay(5) }
            }
        }
    }

    companion object {
        val shared = OutlivingLoads()

        /**
         * The load the current task belongs to. A 401 inside one runs the
         * sign-out from within it, and that must not wait for itself, only for
         * the others.
         */
        private val current = ThreadLocal<UUID?>()
    }
}
