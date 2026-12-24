package dev.healthlog.android.repositories

import dev.healthlog.android.models.MedicationInventoryCreate
import dev.healthlog.android.models.MedicationInventoryItemDTO
import dev.healthlog.android.models.MedicationInventoryListDTO
import dev.healthlog.android.models.MedicationInventoryPatch
import dev.healthlog.android.models.MedicationMutationAck
import dev.healthlog.android.models.MedicationSideEffectCreate
import dev.healthlog.android.models.MedicationSideEffectDTO
import dev.healthlog.android.models.MedicationSideEffectListDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlin.math.abs
import kotlinx.serialization.Serializable
import okio.ByteString

/** The logbook of side effects, and what is left of a medication. An actor in Swift, without state here. */
class MedicationTherapyLogRepository(private val api: APIClientProtocol, private val outbox: OutboxQueue) {
    // MARK: - Side-effects

    /** The newest first. */
    suspend fun sideEffects(medicationID: String, sinceDays: Int? = null, limit: Int = 50): List<MedicationSideEffectDTO> {
        val query = buildList {
            add("limit" to "$limit")
            sinceDays?.let { add("from" to iso8601(Calendar(HLClock.zone()).dateByAddingDays(-it, to = HLClock.now()))) }
        }
        return CappedListReader.readUpToCeiling<MedicationSideEffectListDTO>(
            api = api, path = sideEffectsPath(medicationID), query = query, limit = limit, ceiling = CappedListReader.sideEffectsCeiling,
        ).items
    }

    suspend fun createSideEffect(medicationID: String, body: MedicationSideEffectCreate): MedicationSideEffectDTO {
        val key = IdempotencyKey()
        val payload = OutboxQueue.Payloads.encode(TherapyLogOutboxPayloads.CreateMedicationSideEffect(medicationID, body))
        return writeAhead(OutboxKind.createMedicationSideEffect, payload, key) { postSideEffect(medicationID, body, key) }
    }

    suspend fun replayCreateSideEffect(medicationID: String, body: MedicationSideEffectCreate, idempotencyKey: String): MedicationSideEffectDTO =
        postSideEffect(medicationID, body, IdempotencyKey(idempotencyKey))

    /**
     * Takes back an entry that still waits to be sent, so the server never hears
     * of it. False when none waits, or when it is going out or may already have
     * arrived.
     */
    suspend fun withdrawSideEffect(medicationID: String, entry: String, severity: Int, occurredAt: Instant): Boolean =
        outbox.withdrawPending(acceptingMaybeLanded = false) { op ->
            val queued = if (op.kind != OutboxKind.createMedicationSideEffect) {
                null
            } else {
                tryOrNull { OutboxQueue.Payloads.decode<TherapyLogOutboxPayloads.CreateMedicationSideEffect>(op.payload) }
            }
            val queuedAt = queued?.body?.occurredAt
            queuedAt != null && queued.medicationId == medicationID && queued.body.entry == entry && queued.body.severity == severity &&
                abs(queuedAt.timeIntervalSince(occurredAt)) < 1
        } is PendingWithdrawal.Withdrawn

    suspend fun deleteSideEffect(medicationID: String, logID: String) {
        val key = IdempotencyKey()
        val payload = OutboxQueue.Payloads.encode(TherapyLogOutboxPayloads.DeleteMedicationSideEffect(medicationID, logID))
        writeAhead(OutboxKind.deleteMedicationSideEffect, payload, key) { sendDeleteSideEffect(medicationID, logID, key) }
    }

    suspend fun replayDeleteSideEffect(medicationID: String, logID: String, idempotencyKey: String) =
        sendDeleteSideEffect(medicationID, logID, IdempotencyKey(idempotencyKey))

    private suspend fun postSideEffect(medicationID: String, body: MedicationSideEffectCreate, idempotencyKey: IdempotencyKey): MedicationSideEffectDTO =
        api.send(APIRequest.post<MedicationSideEffectDTO, _>(sideEffectsPath(medicationID), body, idempotencyKey = idempotencyKey))

    private suspend fun sendDeleteSideEffect(medicationID: String, logID: String, idempotencyKey: IdempotencyKey) {
        api.send(APIRequest.delete<MedicationMutationAck>("${sideEffectsPath(medicationID)}/$logID", idempotencyKey = idempotencyKey))
    }

    // MARK: - Inventory

    suspend fun inventory(medicationID: String): List<MedicationInventoryItemDTO> = inventoryList(medicationID).items

    suspend fun inventoryList(medicationID: String): MedicationInventoryListDTO =
        api.send(APIRequest.get<MedicationInventoryListDTO>(inventoryPath(medicationID)))

    suspend fun createInventoryItem(medicationID: String, body: MedicationInventoryCreate): MedicationInventoryItemDTO {
        val key = IdempotencyKey()
        val payload = OutboxQueue.Payloads.encode(TherapyLogOutboxPayloads.CreateMedicationInventory(medicationID, body))
        return writeAhead(OutboxKind.createMedicationInventory, payload, key) { postInventory(medicationID, body, key) }
    }

    suspend fun replayCreateInventoryItem(medicationID: String, body: MedicationInventoryCreate, idempotencyKey: String): MedicationInventoryItemDTO =
        postInventory(medicationID, body, IdempotencyKey(idempotencyKey))

    suspend fun updateInventoryItem(medicationID: String, itemID: String, patch: MedicationInventoryPatch): MedicationInventoryItemDTO {
        val key = IdempotencyKey()
        val payload = OutboxQueue.Payloads.encode(TherapyLogOutboxPayloads.UpdateMedicationInventory(medicationID, itemID, patch))
        return writeAhead(OutboxKind.updateMedicationInventory, payload, key) { patchInventory(medicationID, itemID, patch, key) }
    }

    suspend fun replayUpdateInventoryItem(
        medicationID: String,
        itemID: String,
        patch: MedicationInventoryPatch,
        idempotencyKey: String,
    ): MedicationInventoryItemDTO = patchInventory(medicationID, itemID, patch, IdempotencyKey(idempotencyKey))

    suspend fun deleteInventoryItem(medicationID: String, itemID: String) {
        val key = IdempotencyKey()
        val payload = OutboxQueue.Payloads.encode(TherapyLogOutboxPayloads.DeleteMedicationInventory(medicationID, itemID))
        writeAhead(OutboxKind.deleteMedicationInventory, payload, key) { sendDeleteInventory(medicationID, itemID, key) }
    }

    suspend fun replayDeleteInventoryItem(medicationID: String, itemID: String, idempotencyKey: String) =
        sendDeleteInventory(medicationID, itemID, IdempotencyKey(idempotencyKey))

    private suspend fun postInventory(medicationID: String, body: MedicationInventoryCreate, idempotencyKey: IdempotencyKey): MedicationInventoryItemDTO =
        api.send(APIRequest.post<MedicationInventoryItemDTO, _>(inventoryPath(medicationID), body, idempotencyKey = idempotencyKey))

    private suspend fun patchInventory(
        medicationID: String,
        itemID: String,
        patch: MedicationInventoryPatch,
        idempotencyKey: IdempotencyKey,
    ): MedicationInventoryItemDTO =
        api.send(APIRequest.patch<MedicationInventoryItemDTO, _>("${inventoryPath(medicationID)}/$itemID", patch, idempotencyKey = idempotencyKey))

    private suspend fun sendDeleteInventory(medicationID: String, itemID: String, idempotencyKey: IdempotencyKey) {
        api.send(APIRequest.delete<MedicationMutationAck>("${inventoryPath(medicationID)}/$itemID", idempotencyKey = idempotencyKey))
    }

    // MARK: - Outbox helper

    private suspend fun <Result> writeAhead(kind: OutboxKind, payload: ByteString, key: IdempotencyKey, send: suspend () -> Result): Result =
        outbox.writeAhead(OutboxQueue.Operation(kind = kind, payload = payload, idempotencyKey = key.raw)) { send() }

    private fun sideEffectsPath(medicationID: String) = "/api/medications/$medicationID/side-effects"
    private fun inventoryPath(medicationID: String) = "/api/medications/$medicationID/inventory"
}

/** Swift nests these in `OutboxQueue.Payloads`. */
object TherapyLogOutboxPayloads {
    @Serializable
    data class CreateMedicationSideEffect(val medicationId: String, val body: MedicationSideEffectCreate)

    @Serializable
    data class DeleteMedicationSideEffect(val medicationId: String, val logId: String)

    @Serializable
    data class CreateMedicationInventory(val medicationId: String, val body: MedicationInventoryCreate)

    @Serializable
    data class UpdateMedicationInventory(val medicationId: String, val itemId: String, val patch: MedicationInventoryPatch)

    @Serializable
    data class DeleteMedicationInventory(val medicationId: String, val itemId: String)
}

// omitted: encoder: hlJson writes every body
