package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.ServerSyncStateDTO
import dev.healthlog.android.repositories.OutboxDiscardNotice
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.SyncStateRepository
import dev.healthlog.android.repositories.waitingCount
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The one source that knows when this device last spoke to the server, what waits and what was given up. */
class SyncStateStore(
    private val repo: SyncStateRepository,
    /** How long "sent" stands after the last waiting write. */
    private val drainConfirmationHold: Duration = 2.5.seconds,
    /** A fast answer is still seen as an exchange. */
    private val minimumSyncingHold: Duration = 600.milliseconds,
    private val doneHold: Duration = 1.5.seconds,
) : LogoutClearable, SyncStateReading {
    var state: ServerSyncStateDTO? by mutableStateOf(null)
        private set
    override var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var lastHandshakeAt: Instant? by mutableStateOf(null)
        private set

    // MARK: - Perceivable handshake phases

    override var phase by mutableStateOf(SyncPhase.idle)
        private set

    // MARK: - Honest sync-progress quantities

    override var pendingOutboxCount by mutableIntStateOf(0)
        private set
    var activeRevalidationCount by mutableIntStateOf(0)
        private set
    override val pendingSyncCount: Int
        get() = pendingOutboxCount + activeRevalidationCount
    override var showsDrainConfirmation by mutableStateOf(false)
        private set

    // MARK: - Writes that were given up

    var failedDropCount by mutableIntStateOf(0)
        private set
    var showsFailedDrop by mutableStateOf(false)
        private set

    /** Which ones, and why. */
    var discardedWrites: List<OutboxDiscardNotice> by mutableStateOf(emptyList())
        private set

    // MARK: - One sync-activity source

    var lastOutboxDrain: SyncActivity? by mutableStateOf(null)
        private set
    private var outboxDrainBeforeConfirmation: SyncActivity? = null
    var outboxPendingSince: Instant? by mutableStateOf(null)
        private set
    override val lastSync: SyncActivity?
        get() = SyncActivity.latest(listOf(lastHandshakeAt?.let { SyncActivity(it, SyncChannel.foreground) }, lastOutboxDrain))

    override fun attention(now: Instant): SyncAttention? = SyncAttention.resolve(
        isInFlight = phase == SyncPhase.syncing || isLoading,
        failedWriteCount = if (showsFailedDrop) failedDropCount else 0,
        handshakeFailed = error != null,
        queuedWriteCount = pendingOutboxCount,
        queuedSince = outboxPendingSince,
        lastSync = lastSync,
        now = now,
    )

    val indicatorGlyph: SyncIndicatorGlyph?
        get() = SyncIndicatorGlyph.resolve(phase, isLoading)

    fun slotGlyph(now: Instant = HLClock.now()): SyncSlotGlyph? = SyncSlotGlyph.resolve(indicatorGlyph, attention(now))

    private var outboxObservationTask: Job? = null
    private var revalidationObservationTask: Job? = null
    private var drainConfirmationTask: Job? = null
    private var phaseDecayTask: Job? = null
    private var handshakeGeneration = 0L

    fun bindOutbox(outbox: OutboxQueue) {
        outboxObservationTask?.cancel()
        outboxObservationTask = Task {
            outbox.changes.collect { ops -> noteOutboxPending(withContext(outbox.isolation) { outbox.waitingCount(ops) }) }
        }
    }

    fun bindRevalidations(swr: SWRCoordinator) {
        revalidationObservationTask?.cancel()
        revalidationObservationTask = Task { swr.inflightCounts.collect(::noteActiveRevalidations) }
    }

    fun noteActiveRevalidations(count: Int) {
        activeRevalidationCount = count
    }

    fun noteOutboxPending(count: Int) {
        val previous = pendingOutboxCount
        pendingOutboxCount = count
        if (count == 0) {
            outboxPendingSince = null
        } else if (previous == 0 || outboxPendingSince == null) {
            outboxPendingSince = HLClock.now()
        }
        if (count == 0 && previous > 0) {
            // The queue got empty because a write was given up: that is no success.
            if (showsFailedDrop) {
                drainConfirmationTask?.cancel()
                showsDrainConfirmation = false
            } else {
                armDrainConfirmation()
                outboxDrainBeforeConfirmation = lastOutboxDrain
                lastOutboxDrain = SyncActivity(HLClock.now(), SyncChannel.foreground)
            }
        } else if (count > 0) {
            drainConfirmationTask?.cancel()
            showsDrainConfirmation = false
        }
    }

    fun noteDeadLettered(count: Int) {
        if (count <= 0) return
        failedDropCount += count
        showsFailedDrop = true
        revokeDrainConfirmation()
    }

    fun noteDiscarded(notices: List<OutboxDiscardNotice>) {
        if (notices.isEmpty()) return
        discardedWrites = discardedWrites + notices
        failedDropCount += notices.size
        showsFailedDrop = true
        revokeDrainConfirmation()
    }

    /** The word of the loss can come after the queue got empty: then "sent" was wrong. */
    private fun revokeDrainConfirmation() {
        if (showsDrainConfirmation) lastOutboxDrain = outboxDrainBeforeConfirmation
        drainConfirmationTask?.cancel()
        showsDrainConfirmation = false
    }

    fun clearFailedDrop() {
        failedDropCount = 0
        showsFailedDrop = false
        discardedWrites = emptyList()
    }

    private fun armDrainConfirmation() {
        showsDrainConfirmation = true
        drainConfirmationTask?.cancel()
        drainConfirmationTask = Task {
            delay(drainConfirmationHold)
            showsDrainConfirmation = false
        }
    }

    /** `GET /api/sync/state`, and the phases of it. A newer one takes the place of this one. */
    override suspend fun handshake() {
        handshakeGeneration += 1
        val generation = handshakeGeneration
        phaseDecayTask?.cancel()
        isLoading = true
        error = null
        phase = SyncPhase.syncing
        try {
            val snapshot = coroutineScope {
                val minimumBeat = launch { delay(minimumSyncingHold) }
                try {
                    repo.handshake().also { minimumBeat.join() }
                } finally {
                    // A failure does not wait.
                    minimumBeat.cancel()
                }
            }
            if (generation != handshakeGeneration) return
            state = snapshot
            lastHandshakeAt = HLClock.now()
            phase = SyncPhase.done
            scheduleDoneDecay(generation)
        } catch (cancellation: CancellationException) {
            if (generation == handshakeGeneration) phase = SyncPhase.idle
            throw cancellation
        } catch (failure: Exception) {
            if (generation != handshakeGeneration) return
            error = failure.asHLError()
            phase = SyncPhase.idle
        } finally {
            if (generation == handshakeGeneration) isLoading = false
        }
    }

    private fun scheduleDoneDecay(generation: Long) {
        phaseDecayTask?.cancel()
        phaseDecayTask = Task {
            delay(doneHold)
            if (handshakeGeneration == generation) phase = SyncPhase.idle
        }
    }

    override fun clearOnLogout() {
        state = null
        error = null
        lastHandshakeAt = null
        lastOutboxDrain = null
        outboxDrainBeforeConfirmation = null
        // Emptying the outbox at the sign-out is no success. The counts settle again through the streams.
        drainConfirmationTask?.cancel()
        drainConfirmationTask = null
        showsDrainConfirmation = false
        clearFailedDrop()
        // What is still under way finds a newer generation.
        handshakeGeneration += 1
        phaseDecayTask?.cancel()
        phaseDecayTask = null
        phase = SyncPhase.idle
        isLoading = false
    }
}

// omitted: failedDropCaption: no page shows it, SyncActivityCopy.attention says the same
// omitted: lastHealthSyncPass, healthSyncAdmissionRefusalCount, healthSyncHeldItemCount, healthSyncLastPassWasComplete, healthSyncSchedulingClaim, noteHealthSyncPass: the pass over the health data, with the sync module
// omitted: liveMeasurementCount, tombstonedMeasurementCount, previousCheckpoint, clockSkewSeconds: the page about the sync, with the settings package
