package dev.healthlog.android.services

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive

/** Who was signed in when some work began. Asked again before every effect of that work. */
class AuthenticatedSessionLease(val ownerID: String, val generation: Long, private val current: () -> Boolean) {
    /** Still the same session, and the work was not cancelled. */
    suspend fun isCurrent(): Boolean = currentCoroutineContext().isActive && current()

    /** The session alone, whether or not the work was cancelled: for putting a loading flag down. */
    val ownsRegistryGeneration: Boolean
        get() = current()

    suspend fun requireCurrent() {
        currentCoroutineContext().ensureActive()
        if (!current()) throw CancellationException("The session has ended")
    }
}

class AuthenticatedSessionLeaseRegistry {
    private var generation = 0L
    private var ownerID: String? = null
    private val admissionObservers = CopyOnWriteArrayList<(String) -> Unit>()

    /** Called after each sign-in, in the order of registration. */
    fun observeAdmissions(observer: (ownerID: String) -> Unit) {
        admissionObservers += observer
    }

    fun activate(ownerID: String): AuthenticatedSessionLease? {
        if (ownerID.isEmpty()) return null
        val generation = synchronized(this) {
            this.generation += 1
            this.ownerID = ownerID
            this.generation
        }
        for (observer in admissionObservers) observer(ownerID)
        return lease(ownerID, generation)
    }

    fun capture(ownerID: String): AuthenticatedSessionLease? {
        if (ownerID.isEmpty()) return null
        val generation = synchronized(this) { generation.takeIf { this.ownerID == ownerID } } ?: return null
        return lease(ownerID, generation)
    }

    fun invalidate() = synchronized(this) {
        generation += 1
        ownerID = null
    }

    private fun lease(ownerID: String, generation: Long) =
        AuthenticatedSessionLease(ownerID, generation, current = { isCurrent(ownerID, generation) })

    private fun isCurrent(ownerID: String, generation: Long): Boolean =
        synchronized(this) { this.ownerID == ownerID && this.generation == generation }
}

/** What the end and the begin of a session call around the cleanup. */
class AuthenticatedSessionBoundaryHooks(
    val invalidate: () -> Unit,
    val awaitQuiescence: suspend () -> Unit,
    val activate: (ownerID: String) -> Unit,
)
