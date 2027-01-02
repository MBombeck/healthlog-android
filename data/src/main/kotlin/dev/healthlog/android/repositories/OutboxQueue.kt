package dev.healthlog.android.repositories

import dev.healthlog.android.models.MoodEntryPatch
import dev.healthlog.android.models.cycle.CycleDayLogPatch
import dev.healthlog.android.models.cycle.CycleDayLogWrite
import dev.healthlog.android.models.cycle.CyclePeriodRequest
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.KeychainStoring
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.util.value
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okio.ByteString
import okio.ByteString.Companion.toByteString

/**
 * Writes on their way to the server. Every write is stored before it is sent,
 * so none is lost when the app ends in between. An actor in Swift.
 */
class OutboxQueue(
    openStore: suspend () -> OutboxStore,
    /** The account that is signed in, or was when the last session ended. */
    internal val currentOwnerProvider: () -> String?,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    defaults: () -> UserDefaults = { UserDefaults.standard },
) {
    constructor(store: OutboxStore, currentOwnerProvider: () -> String? = { null }, dispatcher: CoroutineDispatcher = Dispatchers.Default) :
        this(openStore = { store }, currentOwnerProvider = currentOwnerProvider, dispatcher = dispatcher)

    data class Operation(
        val id: UUID = UUID.randomUUID(),
        val kind: OutboxKind,
        val payload: ByteString,
        val idempotencyKey: String = UUID.randomUUID().toString(),
        val createdAt: Instant = HLClock.now(),
        val attempts: Int = 0,
        val lastAttemptAt: Instant? = null,
        /** Null when a repository hands it in; the queue stamps the account of now. */
        val ownerUserID: String? = null,
        val delivered: Boolean = false,
        val clientEntityId: String? = null,
        /** The note of the replay. Holds since when a send is unconfirmed. */
        val lastError: String? = null,
    ) {
        internal constructor(snap: OutboxOperationSnapshot) : this(
            id = snap.id,
            kind = OutboxKind.entries.fromRawValue(snap.kindRaw) ?: OutboxKind.unrecognized,
            payload = snap.payload,
            idempotencyKey = snap.idempotencyKey,
            createdAt = snap.createdAt,
            attempts = snap.attempts,
            lastAttemptAt = snap.lastAttemptAt,
            ownerUserID = snap.ownerUserID,
            delivered = snap.delivered,
            clientEntityId = snap.clientEntityId,
            lastError = snap.lastError,
        )
    }

    /** What a row of each kind holds. */
    object Payloads {
        @Serializable
        data class CreateMedication(val body: MedicationsRepository.MedicationCreate)

        @Serializable
        data class UpdateMedication(val id: String, val patch: MedicationsRepository.MedicationPatch)

        @Serializable
        data class DeleteMedication(val id: String)

        @Serializable
        data class UpdateIntake(
            val medicationId: String,
            val eventId: String,
            val patch: MedicationsRepository.IntakePatch,
            /** What the page showed. Somebody may have changed the row by the time this goes out. */
            val seen: SeenIntake? = null,
        )

        @Serializable
        data class DeleteIntake(
            val medicationId: String,
            val eventId: String,
            val expectedSyncVersion: Int? = null,
            val expectedIdempotencyKey: String? = null,
            val seen: SeenIntake? = null,
        ) {
            val expected: IntakeUndoPrecondition?
                get() = IntakeUndoPrecondition.of(syncVersion = expectedSyncVersion, idempotencyKey = expectedIdempotencyKey)
        }

        /** `takeMedication` over the bulk route. */
        @Serializable
        data class ReminderIntake(val entry: MedicationsRepository.BulkIntakeEntry, val resent: ResentDose? = null)

        @Serializable
        data class UpdateMood(val id: String, val patch: MoodEntryPatch)

        @Serializable
        data class DeleteMood(val id: String)

        @Serializable
        data class LogCycleDayLog(val write: CycleDayLogWrite)

        @Serializable
        data class UpdateCycleDayLog(val id: String, val patch: CycleDayLogPatch)

        @Serializable
        data class DeleteCycleDayLog(val id: String)

        @Serializable
        data class CyclePeriod(val request: CyclePeriodRequest)

        /** `logMedicationIntake` over the route of one medication. */
        @Serializable
        data class LogMedicationIntake(
            val medicationId: String,
            val body: MedicationsRepository.MedicationIdIntakeBody,
            val resent: ResentDose? = null,
            /** See [logIntakeReturningSlot]. Read by this phone alone. */
            val likelySlot: WireDate? = null,
        )

        inline fun <reified T> encode(payload: T): ByteString = encodeJSON(payload).toByteString()
        inline fun <reified T> decode(payload: ByteString): T = decodeJSON(payload.toByteArray())
    }

    internal val isolation = dispatcher.limitedParallelism(1)
    private val tasks = CoroutineScope(SupervisorJob() + isolation)
    private val store = tasks.async(start = CoroutineStart.LAZY) { openStore() }

    /** Rows whose first send runs right now. They wait for nothing. */
    internal val liveSendIDs = mutableSetOf<UUID>()

    /** What the first sends of right now change, see [targetKeys]. The same one twice when two change it. */
    internal val liveTargets = mutableListOf<String>()

    /** Those of them something queued up behind. */
    internal val waitingTurns = mutableSetOf<String>()

    /** Set by the replay: something waits only for its turn, not for time. */
    @Volatile
    internal var onTurnWaiting: (() -> Unit)? = null

    /** See [wipingCycle]. */
    internal val cycleWipe = CycleWipeState(defaults)

    /** Rows the replay sends right now. */
    internal val replaySendIDs = mutableSetOf<UUID>()

    /** The ids of the server for records this process created under one of its own. */
    internal val landedEntityIDs = mutableMapOf<String, String>()

    /** Counts the announcements, so a write that came and went can tell whether anyone saw it. */
    internal var broadcastGeneration = 0L
        private set

    /** What the listeners hold. Null: nobody listens, or the next one needs a fresh reading. */
    private val announced = MutableStateFlow<List<Operation>?>(null)
    private var fullReadsInFlight = 0
    private var readsBegun = 0L
    private var readTaken = 0L

    /** For tests: let the named write to the store fail. */
    internal enum class InjectableFault { entityRemap, remove }

    internal val injectedFaults = mutableSetOf<InjectableFault>()

    val isStoreOpen: Boolean
        get() = store.isCompleted

    /** Opens the store now. The app calls it after its first frame. */
    suspend fun prepareStore() {
        resolvedStore()
    }

    internal suspend fun resolvedStore(): OutboxStore = store.value()

    suspend fun hasLiveOperation(idempotencyKey: String): Boolean = snapshot().any { it.idempotencyKey == idempotencyKey }

    suspend fun snapshot(): List<Operation> = withContext(isolation) {
        tryOrNull { resolvedStore().snapshot().map(::Operation) }
            ?: emptyList<Operation>().also { HLLog.outbox.warning("Outbox snapshot fetch failed") }
    }

    suspend fun pendingCount(): Int = snapshot().size

    /** The queue now and after every change. It listens before it reads: a write in between is announced to it and not lost. */
    val changes: Flow<List<Operation>>
        get() = announced.onSubscription { withContext(isolation) { if (announced.value == null) readForListeners() } }.filterNotNull()

    /** Of two readings that overlap, the one that began later knows more, whichever ends first. */
    private suspend fun readForListeners() {
        val number = ++readsBegun
        fullReadsInFlight += 1
        val read = try {
            snapshot()
        } finally {
            fullReadsInFlight -= 1
        }
        if (number <= readTaken) return
        readTaken = number
        announced.value = read
    }

    suspend fun enqueue(op: Operation) = withContext(isolation) { persist(op, ownerUserID = op.ownerUserID ?: currentOwnerProvider()) }

    private suspend fun persist(op: Operation, ownerUserID: String?, announce: Boolean = true) {
        // Only ever read. Written, a later version would send something else than was meant.
        if (op.kind == OutboxKind.unrecognized) throw HLError.Unknown("refusing to persist the unrecognized-kind sentinel")
        resolvedStore().enqueue(
            id = op.id,
            kindRaw = op.kind.rawValue,
            payload = op.payload,
            idempotencyKey = op.idempotencyKey,
            createdAt = op.createdAt,
            attempts = op.attempts,
            ownerUserID = ownerUserID,
            clientEntityId = op.clientEntityId,
            lastError = op.lastError,
        )
        if (announce) broadcast()
    }

    /** For a row whose send starts in the same breath. Listeners hear of it only if it stays. */
    internal suspend fun enqueueUnannounced(op: Operation) = persist(op, ownerUserID = op.ownerUserID ?: currentOwnerProvider(), announce = false)

    internal suspend fun removeUnannounced(id: UUID) {
        if (InjectableFault.remove in injectedFaults) throw HLError.Unknown("injected outbox remove fault")
        resolvedStore().delete(id)
    }

    suspend fun remove(id: UUID) = withContext(isolation) {
        removeUnannounced(id)
        broadcast(BroadcastChange.Removed(id))
    }

    suspend fun markDelivered(id: UUID) = withContext(isolation) {
        resolvedStore().markDelivered(id)
        broadcast(BroadcastChange.Delivered(id))
    }

    suspend fun markDeadLetter(id: UUID, lastError: String? = null, now: Instant = HLClock.now()): Boolean = withContext(isolation) {
        resolvedStore().markDeadLetter(id, lastError, now).also { if (it) broadcast() }
    }

    suspend fun incrementAttempts(id: UUID, lastError: String? = null) = withContext(isolation) {
        resolvedStore().incrementAttempts(id, lastError)
        broadcast()
    }

    suspend fun touchAttempt(id: UUID, lastError: String? = null) = withContext(isolation) {
        resolvedStore().touchAttempt(id, lastError)
        broadcast()
    }

    /** The note alone, null takes it off. */
    internal suspend fun setLastError(note: String?, id: UUID) = withContext(isolation) { tryOrNull { resolvedStore().setLastError(note, id) } }

    /** Something waits only for its turn, not for time. */
    internal fun requestReplay() {
        onTurnWaiting?.invoke()
    }

    suspend fun applyEntityRemap(from: String, to: String): Int = withContext(isolation) {
        if (InjectableFault.entityRemap in injectedFaults) throw HLError.Unknown("injected outbox remap fault")
        // A write that is queued later is turned to the new id from here.
        landedEntityIDs[from] = to
        resolvedStore().applyEntityRemap(from, to).also { if (it > 0) broadcast() }
    }

    /** Every row goes: the account is deleted. A sign-out keeps them for their owner. */
    suspend fun clearAll() = withContext(isolation) {
        if (tryOrNull { resolvedStore().deleteAll() } == null) {
            HLLog.outbox.error("Outbox clearAll failed")
            return@withContext
        }
        broadcast()
    }

    suspend fun markDeadLetters(among: Set<UUID>, maxAttempts: Int, minAge: Double, now: Instant = HLClock.now()): List<Operation> = withContext(isolation) {
        val dropped = resolvedStore().markDeadLetters(among, maxAttempts, minAge, now)
        if (dropped.isNotEmpty()) broadcast()
        dropped.map(::Operation)
    }

    suspend fun deadLetterCount(): Int = withContext(isolation) { tryOrNull { resolvedStore().deadLetterCount() } ?: 0 }

    suspend fun deadLetteredOperations(): List<Operation> = withContext(isolation) {
        tryOrNull { resolvedStore().deadLetteredSnapshots().map(::Operation) }.orEmpty()
    }

    suspend fun resubmitDeadLetter(id: UUID): Boolean = withContext(isolation) {
        resolvedStore().resubmit(id).also { if (it) broadcast() }
    }

    internal sealed interface BroadcastChange {
        data class Removed(val id: UUID) : BroadcastChange
        data class Delivered(val id: UUID) : BroadcastChange
    }

    /** A full reading opens every row, so a change that can be applied to what the listeners hold is applied to it. */
    internal suspend fun broadcast(change: BroadcastChange? = null) {
        broadcastGeneration += 1
        if (announced.subscriptionCount.value == 0) {
            // What is still being read is older than this change.
            readTaken = readsBegun
            announced.value = null
            return
        }
        // Not while a reading is under way: it may have begun before the change and would bring the row back.
        val applied = change.takeIf { fullReadsInFlight == 0 }?.let { announced.value?.let { held -> apply(it, to = held) } }
        if (applied != null) announced.value = applied else readForListeners()
    }

    companion object {
        /** The account of now, or the one the last sign-out left: a write that arrives just then is still theirs. */
        fun ownerProvider(keychain: KeychainStoring): () -> String? =
            { keychain.getString(KeychainKey.userID) ?: keychain.getString(KeychainKey.lastSessionUserID) }

        /** Null when [to] does not hold the row. */
        internal fun apply(change: BroadcastChange, to: List<Operation>): List<Operation>? = when (change) {
            is BroadcastChange.Removed -> to.filter { it.id != change.id }.takeIf { it.size < to.size }
            is BroadcastChange.Delivered ->
                to.map { if (it.id == change.id) it.copy(delivered = true) else it }.takeIf { to.any { op -> op.id == change.id } }
        }
    }
}

// omitted: OwnerLeaseError, staleOwner, AuthLease, captureAuthLease, validateAuthLease: batches of health data hold on to one session; they come with the sync module
// omitted: WriteRefusal, noBackgroundExecutionTime, description, mutateStore: iOS ends an app that holds a file while it is put to sleep; Android does not
// omitted: StoreHandle, deferred, makeWithRecovery, defaultOwnerProvider, defaultAuthTokenProvider: AppContainer hands in the store and the account
// omitted: UpdateMeasurement, DeleteMeasurement, BulkDeleteMeasurements, UpdateThresholds: MeasurementOutboxPayloads and ThresholdOutboxPayloads, beside their repositories
// omitted: CreateMedicationSideEffect, DeleteMedicationSideEffect, CreateMedicationInventory, UpdateMedicationInventory: TherapyLogOutboxPayloads, beside its repository
// omitted: DeleteMedicationInventory: TherapyLogOutboxPayloads, beside its repository
// omitted: UpdateInsightsLayout, UploadWorkoutBatch: each comes with the page that writes it
// omitted: diastolicId, diastolicValue, glucoseContext, ids, layout, logId, itemId, workouts: fields of those payloads
// omitted: maxDeltasBetweenFullReads, injectFault, clearFaults, useCipher: a test sets `injectedFaults`, the cipher comes with the store
// omitted: bearerToken, authorizationHeader, validatesCredentialGeneration: fields of AuthLease
// omitted: legacyWrite: a name older rows of iOS have; there are none here
// omitted: container: the ModelContainer of SwiftData
// inlined: landedPeerIDs, withDiastolicId: diastolicLanded keeps the id of the second row and writes it into a waiting correction
// omitted: replacesTake: see MedicationsRepository+WireBodies.kt
// inlined: replayTrigger: onTurnWaiting
// inlined: LandedEntity, peerID: landedEntityIDs keeps the id alone, landedDiastolicID the one of the lower value
// inlined: slotAt: `seen` of UpdateIntake and DeleteIntake names the dose as its scheduledFor
