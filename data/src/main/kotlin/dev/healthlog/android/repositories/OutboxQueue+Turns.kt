package dev.healthlog.android.repositories

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Two changes of one record reach the server in the order they were made. iOS
// 1.7 sends the newer one past an older one that waits, and the older one,
// sent later, then writes its values over it.

/**
 * The records a write changes. Read from the row and not stored with it, so a
 * row of an earlier build has them too. Empty for a write that makes something
 * new and for one the server puts in order by itself.
 */
internal val OutboxQueue.Operation.targetKeys: Set<String>
    get() = when (kind) {
        OutboxKind.updateMedication, OutboxKind.deleteMedication -> named("medication", "id")
        OutboxKind.updateIntake, OutboxKind.deleteIntake -> named("intake", "eventId")
        OutboxKind.undoUnansweredIntake -> named("intake", "rowId")
        OutboxKind.updateMeasurement -> named("measurement", "id") + named("measurement", "diastolicId")
        OutboxKind.deleteMeasurement -> named("measurement", "id")
        OutboxKind.bulkDeleteMeasurements -> named("measurement", "ids")
        OutboxKind.updateMood, OutboxKind.deleteMood -> named("mood", "id")
        OutboxKind.updateThresholds -> setOf("thresholds")
        OutboxKind.updateInsightsLayout -> setOf("insightsLayout")
        OutboxKind.deleteMedicationSideEffect -> named("sideEffect", "logId")
        OutboxKind.updateMedicationInventory, OutboxKind.deleteMedicationInventory -> named("inventory", "itemId")
        // The day itself is the record of the one, its row that of the others.
        OutboxKind.logCycleDayLog -> named("cycleDay", "date", within = "write")
        OutboxKind.updateCycleDayLog, OutboxKind.deleteCycleDayLog -> named("cycleDayLog", "id")
        OutboxKind.updateLab, OutboxKind.deleteLab -> named("lab", "id")
        OutboxKind.restoreLabs -> named("lab", "ids")
        OutboxKind.updateBiomarker, OutboxKind.deleteBiomarker -> named("biomarker", "id")
        OutboxKind.updateIllnessEpisode, OutboxKind.deleteIllnessEpisode, OutboxKind.restoreIllnessEpisode, OutboxKind.resolveIllnessEpisode ->
            named("illness", "id")
        OutboxKind.upsertIllnessDayLog -> named("illness", "episodeId").flatMap { episode -> named("$episode/day", "date", within = "body") }.toSet()
        OutboxKind.updateAllergy, OutboxKind.deleteAllergy -> named("allergy", "id")
        OutboxKind.updateFamilyHistory, OutboxKind.deleteFamilyHistory -> named("familyHistory", "id")
        OutboxKind.updateCustomMetric, OutboxKind.deleteCustomMetric -> named("customMetric", "id")
        OutboxKind.updateCustomMetricEntry, OutboxKind.deleteCustomMetricEntry -> named("customMetricEntry", "entryID")
        OutboxKind.tickVisitQuestion -> named("visitQuestion", "questionId")
        // The start and the end of a period close over one another.
        OutboxKind.cyclePeriod -> setOf("cyclePeriod")
        // New records.
        OutboxKind.createMeasurement, OutboxKind.logMood, OutboxKind.createMedication, OutboxKind.createMedicationSideEffect,
        OutboxKind.createMedicationInventory, OutboxKind.createLab, OutboxKind.createBiomarker, OutboxKind.createIllnessEpisode,
        OutboxKind.createAllergy, OutboxKind.createFamilyHistory, OutboxKind.createMentalHealthAssessment, OutboxKind.createCustomMetric,
        OutboxKind.createCustomMetricEntry, OutboxKind.logNutrientWater, OutboxKind.createSymptomEvent,
        OutboxKind.addVisitQuestion,
        // The server finds the slot of a dose.
        OutboxKind.takeMedication, OutboxKind.logMedicationIntake,
        // An answer to one question each.
        OutboxKind.coachAboutMeAdopt, OutboxKind.coachAboutMeDismissQuestion,
        // Batches of the health data, recognised by the ids of their entries.
        OutboxKind.syncHealthKitSample, OutboxKind.uploadWorkoutBatch, OutboxKind.deleteHealthKitSamples,
        OutboxKind.uploadAppleHealthSymptoms, OutboxKind.deleteAppleHealthRecords,
        OutboxKind.unrecognized,
        -> emptySet()
    }

/** What keeps a row behind another: the records it changes, the one it waits for, and the dose it takes or takes back. */
internal val OutboxQueue.Operation.orderKeys: Set<String>
    get() = targetKeys + setOfNotNull(clientEntityId, instantKey) + newEntryID + doseOrderKeys

/** A new value of a custom metric has two names: the metric it waits for stands in the column, its own one only in here. */
private val OutboxQueue.Operation.newEntryID: Set<String>
    get() = if (kind != OutboxKind.createCustomMetricEntry) {
        emptySet()
    } else {
        setOfNotNull(tryOrNull { OutboxQueue.Payloads.decode<CustomMetricOutboxPayloads.CreateCustomMetricEntry>(payload) }?.entryID)
    }

/** By the names in the stored payload: most kinds have no type here before their page comes. */
private fun OutboxQueue.Operation.named(record: String, field: String, within: String? = null): Set<String> {
    val fields = tryOrNull { Json.parseToJsonElement(payload.utf8()).jsonObject } ?: return emptySet()
    val holder = if (within == null) fields else fields[within] as? JsonObject ?: return emptySet()
    val value = holder[field] ?: return emptySet()
    val ids = tryOrNull { value.jsonArray.map { it.jsonPrimitive } } ?: listOfNotNull(tryOrNull { value.jsonPrimitive })
    // Without an id nobody knows which record it is.
    return ids.mapNotNull { it.contentOrNull?.ifEmpty { null } }.map { "$record:$it" }.toSet()
}

/** Nothing an older change wanted is left after it. "Delete" of a medication is its archive. */
private val OutboxQueue.Operation.erases: Boolean
    get() = kind in OutboxReplayService.deleteKinds && kind != OutboxKind.deleteMedication

/** The fields a partial change sets; null when the write replaces or removes the whole record. */
private val OutboxQueue.Operation.changedFields: Set<String>?
    get() = (tryOrNull { Json.parseToJsonElement(payload.utf8()).jsonObject }?.get("patch") as? JsonObject)?.keys

/** Whether this write, sent after [newer] has landed, would take back something [newer] set. One that sets other fields does not. */
private fun OutboxQueue.Operation.wouldUndo(newer: OutboxQueue.Operation): Boolean {
    val mine = changedFields
    val theirs = newer.changedFields
    return newer.erases || mine == null || theirs == null || mine.any { it in theirs }
}

/**
 * True when an older change of the same record is being written right now. A
 * deletion waits for none: what it finds goes with the record. Without a pause,
 * so two writes at once see each other. [endTurn] has to follow.
 */
internal fun OutboxQueue.beginTurn(op: OutboxQueue.Operation, targets: Set<String>, turns: Set<String> = targets): Boolean {
    val isBehind = !op.erases && targets.any { it in liveTargets }
    liveTargets += turns
    return isBehind
}

/** The same for one that waits in the queue. One that is held until somebody sends it again keeps nobody waiting. */
internal suspend fun OutboxQueue.isBehindWaiting(op: OutboxQueue.Operation, targets: Set<String>): Boolean {
    if (targets.isEmpty() || op.erases) return false
    val waiting = snapshot().filter { !it.delivered && it.holdReason(OutboxReplayService.defaultMaxAttempts) == null && !isHeldByWipe(it) }
    return waiting.any { it.isOlder(than = op, of = targets, owner(op)) }
}

/**
 * A change of a record only this phone knows, whose own creation still waits.
 * There is no such address on the server: iOS 1.7 asks for it all the same, is
 * told 404 and loses the change. Here it follows the creation, and the replay
 * gives it the id the server chose.
 */
internal val OutboxQueue.Operation.isAboutUnsentRecord: Boolean
    get() = foreignProvisionalIDs.isNotEmpty() || (clientEntityId?.let { OutboxQueue.isProvisionalEntityID(it) } == true && targetKeys.isNotEmpty())

/** Behind the older one, and never past it. The replay sends both, and is told when this turn ends. */
internal suspend fun OutboxQueue.queueUp(op: OutboxQueue.Operation, targets: Set<String>, persisted: Boolean): HLError {
    if (!persisted) throw HLError.NotPersisted("a write that waits its turn could not be stored")
    // The creation has landed since, and the page still shows the id from before.
    for (local in op.foreignProvisionalIDs + setOfNotNull(op.clientEntityId)) {
        landedEntityIDs[local]?.let { landed -> tryOrNull { applyEntityRemap(from = local, to = landed) } }
    }
    HLLog.outbox.info("Op ${op.kind.rawValue} queued behind an older change of the same record")
    waitingTurns += targets
    broadcast()
    return HLError.Network(HLError.Underlying.Other("behind an older change of the same record"))
}

/** The write of [targets] is over, whichever way. When it was the last one, whoever queued up can go. */
internal fun OutboxQueue.endTurn(targets: Set<String>) {
    targets.forEach { liveTargets.remove(it) }
    val waited = targets.filter { it !in liveTargets && waitingTurns.remove(it) }
    if (waited.isNotEmpty()) onTurnWaiting?.invoke()
}

/**
 * [by] is on the server. An older change of the same record that was given up,
 * or rests until someone sends it again, would only write old values over it.
 * After a deletion none of them has anything left to change. One that sets
 * other fields than [by] stays: it takes nothing back.
 */
internal suspend fun OutboxQueue.dropSuperseded(by: OutboxQueue.Operation) = withContext(isolation) {
    dropGivenUpDoses(before = by)
    val targets = by.targetKeys
    if (targets.isEmpty()) return@withContext
    val rows = snapshot().filter { !it.delivered && (by.erases || it.holdReason(OutboxReplayService.defaultMaxAttempts) != null || isHeldByWipe(it)) } + deadLetteredOperations()
    val dropped = rows.filter { it.id !in liveSendIDs && it.id !in replaySendIDs && it.isOlder(than = by, of = targets, owner(by)) }
        .filter { targets.containsAll(it.targetKeys) && it.wouldUndo(by) }.count { tryOrNull { removeUnannounced(it.id) } != null }
    if (dropped == 0) return@withContext
    HLLog.outbox.info("$dropped older change(s) of a record dropped, a newer one landed")
    broadcast()
}

private fun OutboxQueue.owner(op: OutboxQueue.Operation): String? = op.ownerUserID ?: currentOwnerProvider()

/** The store keeps milliseconds. */
private fun OutboxQueue.Operation.isOlder(than: OutboxQueue.Operation, of: Set<String>, owner: String?): Boolean =
    id != than.id && ownerUserID == owner && createdAt.inMilliseconds <= than.createdAt.inMilliseconds && targetKeys.any { it in of }

private val Instant.inMilliseconds: Instant
    get() = truncatedTo(ChronoUnit.MILLIS)
