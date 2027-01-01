package dev.healthlog.android.repositories

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Sends the waiting writes, one after the other, oldest first. An actor in
 * Swift. Here it knows the writes of the medication pages; the others come with
 * their pages.
 */
class OutboxReplayService(
    internal val outbox: OutboxQueue,
    internal val medicationsRepo: MedicationsRepository,
    /** The account that is signed in now. Rows of another one stay where they are. */
    internal val currentUserProvider: () -> String?,
    internal val allergiesRepo: AllergiesRepository? = null,
    internal val familyHistoryRepo: FamilyHistoryRepository? = null,
    internal val illnessRepo: IllnessRepository? = null,
    internal val maxAttempts: Int = defaultMaxAttempts,
    /** Seconds. A write is given up only when it was stuck for a week. */
    internal val deadLetterMinAge: Double = 7.0 * 24 * 60 * 60,
    /** Seconds between two attempts of a row. */
    internal val attemptBackoff: Double = 60.0,
    /** The same for a row that used up its attempts. */
    internal val heldBackoff: Double = 15.0 * 60,
    internal val clock: () -> Instant = { HLClock.now() },
    /** The server answers but is unwell. A failure then is not the write's. */
    internal val serverHealthDegraded: (suspend () -> Boolean)? = null,
    internal val runWatchdogTimeout: Double = defaultRunWatchdogTimeout,
    /** How it waits before a pass of its own. Null: only others start one. */
    internal val rerunSleep: (suspend (seconds: Double) -> Unit)? = null,
    internal val sessionGate: OutboxReplaySessionGate? = null,
    internal val pause: suspend (seconds: Double) -> Unit = { kotlinx.coroutines.delay((it * 1000).toLong()) },
    internal val moodRepo: MoodRepository? = null,
    internal val mentalHealthRepo: MentalHealthRepository? = null,
    internal val cycleRepo: CycleRepository? = null,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    internal val measurementsRepo: MeasurementsRepository? = null,
    internal val userThresholdsRepo: UserThresholdsRepository? = null,
    internal val therapyLogRepo: MedicationTherapyLogRepository? = null,
    internal val labsRepo: LabsRepository? = null,
    internal val customMetricsRepo: CustomMetricsRepository? = null,
    internal val nutrientReadRepo: NutrientReadRepository? = null,
    internal val visitsRepo: VisitsRepository? = null,
    /** Whether the server lists a feature now, see [isOnHoldThisPass]. */
    internal val isFeatureOpen: (ServerFeatureKey) -> Boolean = { ServerFeatureKeys.isOpen(it) },
) {
    /** The repositories of the areas whose writes wait here. `AppContainer` hands them in. */
    internal var insightsLayoutRepo: InsightsLayoutRepository? = null
    internal var coachAboutMeRepo: CoachAboutMeRepository? = null

    internal val isolation = dispatcher.limitedParallelism(1)
    internal val tasks = CoroutineScope(SupervisorJob() + isolation)

    /** Told how many rows were given up in a pass. */
    internal var onDeadLettered: (suspend (Int) -> Unit)? = null
    internal var onDiscarded: (suspend (List<OutboxDiscardNotice>) -> Unit)? = null

    /** What happened before someone listened. */
    internal val discardedBeforeSink = mutableListOf<OutboxDiscardNotice>()
    internal var deadLetteredBeforeSink = 0

    @Volatile
    internal var alreadyTakenNotifier: (suspend (MedicationAlreadyTaken) -> Unit)? = null

    /** Told once after a pass in which a write that changes a dose has left the queue, however it ended. */
    @Volatile
    internal var dosesSettledNotifier: (suspend () -> Unit)? = null
    internal var hasSettledDoses = false

    /** What the server took in this process, should the mark in the store have failed. */
    internal val deliveredIDs = mutableSetOf<UUID>()
    internal val rateLimit = OutboxRateLimitState()

    /** Ids the server gave in this pass, by the ones the app had made up. */
    internal val idRemap = mutableMapOf<String, String>()
    internal var isRunning = false
    internal var runGeneration = 0L
    internal var runStartedAt: Instant? = null

    /** Names the step in the lines of the watchdog. */
    internal var runPhase = "idle"
    internal val rerun = OutboxRerunState()

    init {
        // A change that queued up behind an older one goes out as soon as that one has.
        outbox.onTurnWaiting = { tasks.launch { runOnce() } }
    }

    /**
     * Only an id the app made up is ever replaced. The column of a row names
     * the record it is about, and for the reading of a custom metric that is
     * the reading and not the metric: iOS 1.7 puts the one in the place of the
     * other, and the server knows no such address.
     */
    internal fun resolveEntityId(payloadId: String, op: OutboxQueue.Operation): String {
        idRemap[payloadId]?.let { return it }
        if (!OutboxQueue.isProvisionalEntityID(payloadId)) return payloadId
        return op.clientEntityId?.takeUnless { OutboxQueue.isProvisionalEntityID(it) } ?: payloadId
    }

    /** The id the server gave a created record, for the kinds others can wait for. */
    internal suspend fun dispatch(op: OutboxQueue.Operation): String? {
        when (op.kind) {
            OutboxKind.takeMedication -> dispatchCreatePath(op)
            OutboxKind.createMedication, OutboxKind.updateMedication, OutboxKind.deleteMedication, OutboxKind.updateIntake,
            OutboxKind.deleteIntake, OutboxKind.logMedicationIntake, OutboxKind.undoUnansweredIntake,
            -> dispatchMedications(op)
            OutboxKind.createMeasurement, OutboxKind.updateMeasurement, OutboxKind.deleteMeasurement, OutboxKind.bulkDeleteMeasurements,
            -> return dispatchMeasurements(op)
            OutboxKind.updateThresholds -> dispatchThresholds(op)
            OutboxKind.createMedicationSideEffect, OutboxKind.deleteMedicationSideEffect, OutboxKind.createMedicationInventory,
            OutboxKind.updateMedicationInventory, OutboxKind.deleteMedicationInventory,
            -> dispatchTherapyLog(op)
            OutboxKind.createLab, OutboxKind.updateLab, OutboxKind.deleteLab, OutboxKind.restoreLabs, OutboxKind.createBiomarker,
            OutboxKind.updateBiomarker, OutboxKind.deleteBiomarker,
            -> return dispatchLabs(op)
            OutboxKind.createCustomMetric, OutboxKind.updateCustomMetric, OutboxKind.deleteCustomMetric, OutboxKind.createCustomMetricEntry,
            OutboxKind.updateCustomMetricEntry, OutboxKind.deleteCustomMetricEntry,
            -> return dispatchCustomMetrics(op)
            OutboxKind.logNutrientWater -> dispatchNutrients(op)
            OutboxKind.updateInsightsLayout, OutboxKind.coachAboutMeAdopt, OutboxKind.coachAboutMeDismissQuestion -> dispatchOverview(op)
            OutboxKind.createAllergy, OutboxKind.updateAllergy, OutboxKind.deleteAllergy,
            OutboxKind.createFamilyHistory, OutboxKind.updateFamilyHistory, OutboxKind.deleteFamilyHistory,
            -> return dispatchRecords(op)
            OutboxKind.createIllnessEpisode, OutboxKind.updateIllnessEpisode, OutboxKind.deleteIllnessEpisode, OutboxKind.restoreIllnessEpisode,
            OutboxKind.resolveIllnessEpisode, OutboxKind.upsertIllnessDayLog, OutboxKind.createSymptomEvent,
            -> return dispatchIllness(op)
            OutboxKind.logMood, OutboxKind.updateMood, OutboxKind.deleteMood -> return dispatchMood(op)
            OutboxKind.logCycleDayLog, OutboxKind.updateCycleDayLog, OutboxKind.deleteCycleDayLog, OutboxKind.cyclePeriod -> dispatchCycle(op)
            OutboxKind.createMentalHealthAssessment -> dispatchMentalHealth(op)
            OutboxKind.addVisitQuestion, OutboxKind.tickVisitQuestion -> dispatchVisitQuestion(op)
            else -> throw HLError.Unknown("Op-Kind ${op.kind.rawValue} is not replayed by this version")
        }
        return null
    }

    /**
     * The kind has two shapes: "later" names the row of a dose, taken and skipped
     * its slot. By the row they would write over a dose recorded since, so such a
     * one is not sent, wherever it came from; the person is told.
     */
    private suspend fun dispatchCreatePath(op: OutboxQueue.Operation) {
        val body = tryOrNull { OutboxQueue.Payloads.decode<MedicationsRepository.IntakeUpdate>(op.payload) }
        if (body != null) {
            if (body.status != IntakeStatus.snoozed.rawValue) throw IntakeWriteRefusal.byRowID
            // "Later" is over by now. Sent, it would only move the reminder of the next dose.
            if (body.snoozedUntil != null && body.snoozedUntil <= clock()) return
            medicationsRepo.replay(body, idempotencyKey = op.idempotencyKey)
            return
        }
        val envelope = decode<OutboxQueue.Payloads.ReminderIntake>(op)
        medicationsRepo.replayReminderIntake(envelope.entry, idempotencyKey = op.idempotencyKey, looksFirst = waitedLong(op), resent = envelope.resent)
    }

    private fun provisionalCreateLanded(localID: String, `as`: String): String? {
        if (!OutboxQueue.isProvisionalEntityID(localID) || localID == `as`) return null
        idRemap[localID] = `as`
        return `as`
    }

    /** From `dispatchMeasurementsAndMood`. Whoever waits for a new entry learns the id it got. */
    private suspend fun dispatchMood(op: OutboxQueue.Operation): String? {
        val repo = moodRepo ?: throw HLError.Unknown("Op-Kind ${op.kind.rawValue}: moodRepo unwired")
        when (op.kind) {
            OutboxKind.logMood -> {
                val entry = decode<MoodEntry>(op)
                return provisionalCreateLanded(entry.id, `as` = repo.replay(entry, idempotencyKey = op.idempotencyKey).id)
            }
            OutboxKind.updateMood -> {
                val p = decode<OutboxQueue.Payloads.UpdateMood>(op)
                repo.replayUpdate(id = resolveEntityId(p.id, op), patch = p.patch, idempotencyKey = op.idempotencyKey)
            }
            OutboxKind.deleteMood -> {
                val p = decode<OutboxQueue.Payloads.DeleteMood>(op)
                repo.replayDelete(id = resolveEntityId(p.id, op), idempotencyKey = op.idempotencyKey)
            }
            else -> throw HLError.Unknown("dispatchMood received unexpected kind ${op.kind.rawValue}")
        }
        return null
    }

    private suspend fun dispatchMedications(op: OutboxQueue.Operation) {
        when (op.kind) {
            OutboxKind.createMedication -> {
                val p = decode<OutboxQueue.Payloads.CreateMedication>(op)
                medicationsRepo.replayCreate(p.body, idempotencyKey = op.idempotencyKey)
            }
            OutboxKind.updateMedication -> {
                val p = decode<OutboxQueue.Payloads.UpdateMedication>(op)
                medicationsRepo.replayUpdate(id = p.id, patch = p.patch, idempotencyKey = op.idempotencyKey)
            }
            OutboxKind.deleteMedication -> {
                val p = decode<OutboxQueue.Payloads.DeleteMedication>(op)
                medicationsRepo.replayArchive(id = p.id, idempotencyKey = op.idempotencyKey)
            }
            OutboxKind.updateIntake -> {
                val p = decode<OutboxQueue.Payloads.UpdateIntake>(op)
                medicationsRepo.replayUpdateIntake(p.medicationId, p.eventId, p.patch, p.seen, idempotencyKey = op.idempotencyKey)
            }
            OutboxKind.deleteIntake -> {
                val p = decode<OutboxQueue.Payloads.DeleteIntake>(op)
                medicationsRepo.replayDeleteIntake(p.medicationId, p.eventId, p.expected, p.seen, idempotencyKey = op.idempotencyKey)
            }
            OutboxKind.logMedicationIntake -> {
                val p = decode<OutboxQueue.Payloads.LogMedicationIntake>(op)
                medicationsRepo.replayLogIntake(p.medicationId, p.body, idempotencyKey = op.idempotencyKey, looksFirst = waitedLong(op), resent = p.resent)
            }
            OutboxKind.undoUnansweredIntake ->
                medicationsRepo.replayTakeBack(decode<UnansweredIntake>(op), queuedAt = op.createdAt, idempotencyKey = op.idempotencyKey, now = clock())
            else -> throw HLError.Unknown("dispatchMedications received unexpected kind ${op.kind.rawValue}")
        }
    }

    internal inline fun <reified T> decode(op: OutboxQueue.Operation): T = try {
        OutboxQueue.Payloads.decode(op.payload)
    } catch (error: IllegalArgumentException) {
        // SerializationException is one. Tells our own payload from an answer of the server.
        throw UndecodablePayload(error.toString())
    }

    /** `DecodingError` of a stored payload. */
    internal class UndecodablePayload(message: String) : Exception(message)

    companion object
}

/** For the pages whose repository has its own way out. */
internal val MedicationsRepository.client: APIClientProtocol
    get() = api

// omitted: workoutsRepo, MoodMirror, MoodMirrorDelete: each comes with its page
// omitted: healthKitDeliverySlot, syncTriggerGate, updatePathDefaults: Apple Health, and the way up from iOS 1.2
// omitted: decoder, alreadyTakenSlot: hlJson, and `alreadyTakenNotifier`
// inlined: peerRemap: landedDiastolicID
// inlined: dosesSettledSlot: dosesSettledNotifier
