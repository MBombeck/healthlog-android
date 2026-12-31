package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.MutationKind
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.ComplianceDay
import dev.healthlog.android.models.DeclaredNewNames
import dev.healthlog.android.models.Glp1DetailsDTO
import dev.healthlog.android.models.HeroItemKind
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationDoseHistoryEnvelope
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationIntakeWireDTO
import dev.healthlog.android.models.MedicationListLayout
import dev.healthlog.android.models.MedicationScheduleDTO
import dev.healthlog.android.models.MedicationWireDTO
import dev.healthlog.android.models.PaginatedIntakeEnvelope
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.toDomain
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.EmptyResponse
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.SlotDateSerializer
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import dev.healthlog.android.widgetshared.ResolvedDoseLedger
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.Serializable

/** Everything about medications and doses on the server. Writes go through the outbox. An actor in Swift. */
class MedicationsRepository(
    internal val api: APIClientProtocol,
    internal val outbox: OutboxQueue,
    /** Told when a write that waited has landed. */
    internal val swr: SWRCoordinator? = null,
    /** Every dose recorded here is noted in it, so each surface sees it at once. */
    internal val ownDoseLedger: ResolvedDoseLedger = ResolvedDoseLedger(url = null),
    /** What the server said it can do. */
    internal val capabilityDefaults: UserDefaults = UserDefaults.standard,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    internal val isolation = dispatcher.limitedParallelism(1)

    /** The last list of today with its `ETag`. */
    internal var todayRead = TodayReadMemory()

    /** What the pages last showed of the rows of a history, by their ids. */
    internal val seenIntakes = ConcurrentHashMap<String, SeenIntake>()

    /** The zone the times of a plan are meant in, for [lookBeforeWriting]. */
    var profileTimeZoneProvider: () -> ZoneId = { HLClock.zone() }

    /** `updatedAt` of the order last read or written. */
    @Volatile
    internal var listLayoutToken: String? = null

    /** The order that last came, and when. */
    @Volatile
    internal var listLayoutHeld: HeldListLayout? = null

    /** The read of it that is on its way. */
    internal var listLayoutInFlight: Deferred<MedicationListLayout>? = null

    /** When [refreshReminderThresholds] last asked. */
    internal var reminderThresholdsAskedAt: Instant? = null

    /** Alone among the keys of a dose it has rows with ids. The others only count. */
    private val storedTodayIntakes: List<CacheKey>
        get() = MutationKind.MedicationIntakeChange.affectedKeys.filterIsInstance<CacheKey.MedicationsTodayIntakes>()

    private suspend fun invalidateAfterIntakeReplay() {
        swr?.invalidate(MutationKind.MedicationIntakeChange.affectedKeys)
    }

    private suspend fun invalidateAfterMedicationReplay() {
        swr?.invalidate(MutationKind.MedicationChange.affectedKeys)
    }

    suspend fun list(): List<Medication> =
        api.send(APIRequest.get<List<MedicationWireDTO>>("/api/medications")).map { it.toDomain() }

    suspend fun todayIntakes(): List<MedicationIntake> = readTodayIntakes()

    suspend fun compliance(days: Int = 28): List<ComplianceDay> =
        api.send(APIRequest.get<List<ComplianceDay>>("/api/medications/intake", query = listOf("scope" to "compliance", "days" to "$days")))

    suspend fun glp1Details(medicationID: String): Glp1DetailsDTO =
        api.send(APIRequest.get<Glp1DetailsDTO>("/api/medications/$medicationID/glp1"))

    /** One page of the history, the newest first. */
    suspend fun intakeHistory(medicationID: String, limit: Int = 20, offset: Int = 0): PaginatedIntakeEnvelope =
        historyPage(medicationID, limit, offset).also { page -> page.events.forEach { remember(it) } }

    /** Every planned dose and what became of it. The percentage of the server is counted from the same rows. */
    suspend fun doseHistory(
        medicationID: String,
        from: Instant? = null,
        to: Instant? = null,
        now: Instant = HLClock.now(),
        /** For a dose entered by hand. A server that does not know them is not asked. */
        withEarlierSlots: Boolean = false,
    ): MedicationDoseHistoryEnvelope {
        val asksForEarlier = withEarlierSlots && MedicationCapabilities.isOpen(MedicationCapability.doseHistoryEarlierSlots, capabilityDefaults)
        val resolvedTo = to ?: now
        val resolvedFrom = from ?: resolvedTo.addingTimeInterval(-doseHistoryMaxWindowDays.toDouble() * 24 * 60 * 60)
        return api.send(
            APIRequest.get<MedicationDoseHistoryEnvelope>(
                "/api/medications/$medicationID/dose-history",
                query = listOfNotNull(
                    "from" to iso8601(resolvedFrom), "to" to iso8601(resolvedTo), if (asksForEarlier) "earlierSlots" to "true" else null,
                ),
            ),
        ).also { ledger -> ledger.rows.forEach { remember(it) } }
    }

    /**
     * "Remind me later", the one answer to a dose that names its row. One key
     * for the write, whether it goes out now, again, or from the outbox.
     *
     * iOS sends taken and skipped this way too. The server then writes over
     * whatever the row holds: a skip erases a dose somebody took elsewhere, a
     * second "taken" moves its time, and neither is told. By the slot,
     * [recordFromReminder], it refuses both with `alreadyTaken`. So this way is
     * closed for them, here and in the replay.
     */
    suspend fun record(
        intake: String,
        status: IntakeStatus,
        takenAt: Instant = HLClock.now(),
        idempotencyKey: IdempotencyKey = IdempotencyKey(),
    ): MedicationIntake {
        if (status == IntakeStatus.taken || status == IntakeStatus.skipped) throw IntakeWriteRefusal.byRowID
        val body = IntakeUpdate(
            intakeId = intake,
            status = status.writableRawValue,
            takenAt = takenAt,
            snoozedUntil = if (status == IntakeStatus.snoozed) takenAt.addingTimeInterval(MedicationSnooze.interval) else null,
        )
        val op = OutboxQueue.Operation(
            kind = OutboxKind.takeMedication, payload = OutboxQueue.Payloads.encode(body), idempotencyKey = idempotencyKey.raw,
        )
        return outbox.writeAhead(op) { postIntake(body, idempotencyKey) }
    }

    suspend fun replay(body: IntakeUpdate, idempotencyKey: String): MedicationIntake =
        postIntake(body, IdempotencyKey(idempotencyKey)).also { invalidateAfterIntakeReplay() }

    internal suspend fun postIntake(body: IntakeUpdate, idempotencyKey: IdempotencyKey): MedicationIntake {
        val wire = api.send(
            APIRequest.post<MedicationIntakeWireDTO, _>("/api/medications/intake", body, idempotencyKey = idempotencyKey),
        )
        wire.alreadyTakenError?.let { throw it }
        return wire.toDomain()
    }

    // MARK: - Medication CRUD

    suspend fun create(body: MedicationCreate): Medication {
        val idempotencyKey = IdempotencyKey()
        val payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.CreateMedication(body))
        val op = OutboxQueue.Operation(kind = OutboxKind.createMedication, payload = payload, idempotencyKey = idempotencyKey.raw)
        return outbox.writeAhead(op) { postMedication(body, idempotencyKey) }
    }

    suspend fun replayCreate(body: MedicationCreate, idempotencyKey: String): Medication =
        postMedication(body, IdempotencyKey(idempotencyKey)).also { invalidateAfterMedicationReplay() }

    suspend fun update(id: String, patch: MedicationPatch): Medication {
        val idempotencyKey = IdempotencyKey()
        val payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.UpdateMedication(id, patch))
        val op = OutboxQueue.Operation(kind = OutboxKind.updateMedication, payload = payload, idempotencyKey = idempotencyKey.raw)
        return outbox.writeAhead(op) { putMedication(id, patch, idempotencyKey) }
    }

    suspend fun replayUpdate(id: String, patch: MedicationPatch, idempotencyKey: String): Medication =
        putMedication(id, patch, IdempotencyKey(idempotencyKey)).also { invalidateAfterMedicationReplay() }

    /** Switches the medication off and keeps its history. `DELETE` would erase it with every dose ever recorded for it. */
    suspend fun archive(id: String): Medication = update(id, archivePatch)

    /**
     * Takes back an archiving still in the queue. True when it never left the
     * device. One without an answer is taken back too, or it would go out again
     * after the restore; the answer is then false, because the server may have it
     * and needs the restore.
     */
    suspend fun withdrawQueuedArchive(id: String): Boolean {
        val outcome = outbox.withdrawPending { op ->
            when (op.kind) {
                OutboxKind.updateMedication ->
                    tryOrNull { OutboxQueue.Payloads.decode<OutboxQueue.Payloads.UpdateMedication>(op.payload) }?.let { it.id == id && it.patch.isArchive } ?: false
                OutboxKind.deleteMedication -> tryOrNull { OutboxQueue.Payloads.decode<OutboxQueue.Payloads.DeleteMedication>(op.payload) }?.id == id
                else -> false
            }
        }
        return outcome == PendingWithdrawal.Withdrawn(mayHaveLanded = false)
    }

    /** A deletion an earlier build left in the queue meant the archive as well. */
    suspend fun replayArchive(id: String, idempotencyKey: String) {
        replayUpdate(id, archivePatch, idempotencyKey)
    }

    // MARK: - Intake retro-mutate

    /**
     * Puts a recorded dose right: its time, taken or skipped, its slot, its site.
     * The row has to be the one the page [shown] shows, see [SeenIntake].
     */
    suspend fun updateIntake(
        medicationId: String,
        eventId: String,
        patch: IntakePatch,
        shown: SeenIntake,
        idempotencyKey: IdempotencyKey = IdempotencyKey(),
    ): MedicationIntake {
        val seen = standing(eventId, shown)
        suspend fun send(): MedicationIntake {
            // A skip takes a dose out of the record, so for it no reading is recent enough.
            if (patch.skipped == true && serverChecksEdits) return skipSeenTake(patch, medicationId, eventId, seen, idempotencyKey)
            val looksFirst = patch.skipped == true || !seen.isRecent()
            if (looksFirst && !stillNeeds(patch, medicationId, eventId, seen)) {
                return seen.applying(patch).asIntake(eventId, medicationId)
            }
            return putIntake(medicationId, eventId, patch, idempotencyKey)
        }
        // A skip by the id of a row takes a dose out of the record. Where the server cannot check which one, the person says so now or not at all: it never waits.
        if (patch.skipped == true && !serverChecksEdits) {
            return try {
                send()
            } catch (error: HLError) {
                throw if (error.shouldPersistToOutbox) HLError.NotPersisted(error.toString()) else error
            }
        }
        val payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.UpdateIntake(medicationId, eventId, patch, seen))
        val op = OutboxQueue.Operation(kind = OutboxKind.updateIntake, payload = payload, idempotencyKey = idempotencyKey.raw)
        return try {
            outbox.writeAhead(op) { send() }
        } catch (error: HLError) {
            // It waits, and the page shows it. The next correction starts from there.
            if (error.shouldPersistToOutbox) seenIntakes[eventId] = seen.applying(patch)
            throw error
        }
    }

    suspend fun replayUpdateIntake(
        medicationId: String,
        eventId: String,
        patch: IntakePatch,
        seen: SeenIntake? = null,
        idempotencyKey: String,
    ): MedicationIntake {
        if (patch.skipped == true && (seen == null || !serverChecksEdits)) throw IntakeWriteRefusal.byRowID
        // Queued without what the page showed, nobody can say whether the row is still that one.
        if (seen == null && (patch.skipped != null || patch.takenAt !is PatchField.Absent)) {
            throw HLError.WriteConflictUnresolved(IntakeUndoPrecondition.changedSinceSeenCode)
        }
        val intake = if (seen != null && patch.skipped == true) {
            try {
                skipSeenTake(patch, medicationId, eventId, seen, IdempotencyKey(idempotencyKey))
            } catch (already: MedicationAlreadyTaken) {
                noteTakenElsewhere(medicationId, seen.scheduledFor, already, writeKey = idempotencyKey)
                OwnDoseWrite.announce(OwnDoseWrite.dose(medicationId, sent = seen.scheduledFor, pin = null, answered = already.slot, skipped = false))
                invalidateAfterIntakeReplay()
                throw already
            }
        } else if (seen != null && !stillNeeds(patch, medicationId, eventId, seen)) {
            seen.applying(patch).asIntake(eventId, medicationId)
        } else {
            putIntake(medicationId, eventId, patch, IdempotencyKey(idempotencyKey))
        }
        invalidateAfterIntakeReplay()
        // An edit that marks nothing can have moved the take to another dose.
        if (patch.skipped == null) OwnDoseWrite.onEdited?.invoke(eventId, intake, seen?.scheduledFor)
        return intake
    }

    /**
     * [shown] is the row the person saw, or what their own tap had put there.
     * No other one is deleted. An undo names the version and the key of the
     * answer as [expected]; without them it is the version of the page.
     */
    suspend fun deleteIntake(medicationId: String, eventId: String, shown: SeenIntake, expected: IntakeUndoPrecondition? = null) {
        val idempotencyKey = IdempotencyKey()
        val seen = standing(eventId, shown)
        val condition = expected ?: IntakeUndoPrecondition.of(syncVersion = seen.syncVersion, idempotencyKey = null)
        val payload = OutboxQueue.Payloads.encode(
            OutboxQueue.Payloads.DeleteIntake(medicationId, eventId, condition?.syncVersion, condition?.idempotencyKey, seen),
        )
        val op = OutboxQueue.Operation(kind = OutboxKind.deleteIntake, payload = payload, idempotencyKey = idempotencyKey.raw)
        outbox.writeAhead(op) {
            deleteAsSeen(medicationId, eventId, condition, seen, idempotencyKey)
            swr?.dropEntries(listOf(eventId), from = storedTodayIntakes)
        }
    }

    /** A delete that waited. The row is read first, unless the server checks which one it is. */
    suspend fun replayDeleteIntake(
        medicationId: String,
        eventId: String,
        expected: IntakeUndoPrecondition? = null,
        seen: SeenIntake? = null,
        idempotencyKey: String,
    ) {
        // Queued without what it deletes, nobody can say whether the row is still that one.
        if (seen == null) throw IntakeUndoPrecondition.changedSinceSeenNotice
        deleteAsSeen(medicationId, eventId, expected, seen, IdempotencyKey(idempotencyKey))
        swr?.dropEntries(listOf(eventId), from = storedTodayIntakes)
        invalidateAfterIntakeReplay()
    }

    // MARK: - Private network primitives

    private suspend fun postMedication(body: MedicationCreate, idempotencyKey: IdempotencyKey): Medication =
        api.send(writing(HTTPMethod.post, "/api/medications", encodeJSON(body), idempotencyKey)).toDomain()

    private suspend fun putMedication(id: String, patch: MedicationPatch, idempotencyKey: IdempotencyKey): Medication =
        api.send(writing(HTTPMethod.put, "/api/medications/$id", encodeJSON(patch), idempotencyKey)).toDomain()

    /**
     * Names what this app can show, as every read does. Without it the server
     * takes the form for that of an older app: it would keep "on the skin" where
     * another one was chosen, and answer with other words than the list.
     */
    private fun writing(method: HTTPMethod, path: String, body: ByteArray, idempotencyKey: IdempotencyKey) = APIRequest<MedicationWireDTO>(
        method = method,
        path = path,
        body = body,
        extraHeaders = DeclaredNewNames.readValue(ServerFeatureKeys.storedValue(capabilityDefaults))
            .takeIf { ServerFeatureKeys.isOpen(ServerFeatureKey.topical, capabilityDefaults) }
            ?.let { mapOf(HeroItemKind.declaredHeader to it) }.orEmpty(),
        idempotencyKey = idempotencyKey,
    )

    internal suspend fun putIntake(medicationId: String, eventId: String, patch: IntakePatch, idempotencyKey: IdempotencyKey): MedicationIntake =
        api.send(
            APIRequest.put<MedicationIntakeWireDTO, _>("/api/medications/$medicationId/intake/$eventId", asNamedByServer(patch), idempotencyKey = idempotencyKey),
        ).also { remember(it, insteadOf = eventId) }.toDomain()

    internal suspend fun deleteIntakeRequest(
        medicationId: String,
        eventId: String,
        expected: IntakeUndoPrecondition?,
        idempotencyKey: IdempotencyKey,
    ) {
        api.send(
            APIRequest<EmptyResponse>(
                method = HTTPMethod.delete,
                path = "/api/medications/$medicationId/intake/$eventId",
                query = expected?.queryItems(capabilities = capabilityDefaults).orEmpty(),
                idempotencyKey = idempotencyKey,
            ),
        )
    }

    // MARK: - Wire bodies. Swift declares them in `MedicationsRepository+WireBodies.swift` and `+ReminderIntake.swift`.

    /** `POST /api/medications/intake`. */
    @Serializable
    data class IntakeUpdate(
        val intakeId: String,
        val status: String,
        val takenAt: WireDate,
        /** Only with `snoozed`. */
        val snoozedUntil: WireDate? = null,
    )

    /** `POST /api/medications/{id}/intake`: a dose at any time, planned or not. */
    @Serializable
    data class MedicationIdIntakeBody(
        val scheduledFor: WireDate? = null,
        val takenAt: WireDate? = null,
        val skipped: Boolean,
        val idempotencyKey: String? = null,
        val injectionSite: String? = null,
        val doseTaken: String? = null,
        /** Puts the dose on this slot. It has to be one of the medication. */
        val forceSlotInstant: WireDate? = null,
        /** On no slot. Never together with one. */
        val extraDose: Boolean? = null,
    )

    /** `POST /api/medications`. */
    @Serializable
    data class MedicationCreate(
        val name: String,
        val dose: String,
        val treatmentClass: String? = null,
        val dosesPerUnit: Int? = null,
        /** 1 to 100, or the part of a split pill. */
        val unitsPerDose: Double? = null,
        val category: String? = null,
        val active: Boolean? = true,
        val notificationsEnabled: Boolean? = null,
        val schedules: List<MedicationScheduleDTO>? = null,
        val oneShot: Boolean? = null,
        /** `YYYY-MM-DD`. */
        val startsOn: String? = null,
        val endsOn: String? = null,
        val deliveryForm: String? = null,
        val liveActivityEnabled: Boolean? = null,
        val criticalAlarmEnabled: Boolean? = null,
        val trackInjectionSites: Boolean? = null,
        /** An empty list allows all of them again. */
        val allowedInjectionSites: List<String>? = null,
        /** Together with [externalId], or neither. */
        val externalSource: String? = null,
        val externalId: String? = null,
        val rxNormCode: String? = null,
        val asNeeded: Boolean? = null,
        /** Null is the default of the server: doses are tracked. */
        val trackIntake: Boolean? = null,
    )

    /**
     * `PUT /api/medications/{id}`. Only what is named changes. `schedules`
     * replaces the whole plan, so it has to be complete.
     */
    @Serializable(with = MedicationPatch.Serializer::class)
    data class MedicationPatch(
        val name: String? = null,
        val dose: String? = null,
        val treatmentClass: String? = null,
        val dosesPerUnit: Int? = null,
        val unitsPerDose: Double? = null,
        val category: String? = null,
        val active: Boolean? = null,
        val notificationsEnabled: Boolean? = null,
        val schedules: List<MedicationScheduleDTO>? = null,
        val oneShot: Boolean? = null,
        val startsOn: String? = null,
        val endsOn: String? = null,
        val deliveryForm: String? = null,
        val liveActivityEnabled: Boolean? = null,
        val criticalAlarmEnabled: Boolean? = null,
        val trackInjectionSites: Boolean? = null,
        val allowedInjectionSites: List<String>? = null,
        val asNeeded: Boolean? = null,
        val trackIntake: Boolean? = null,
        val autoMarkTaken: Boolean? = null,
        /** An empty text removes it. */
        val note: String? = null,
        val minimumStockDoses: Int? = null,
        /** Null above keeps the stored value. These send the null that clears it. */
        val clearsEndsOn: Boolean = false,
        val clearsDosesPerUnit: Boolean = false,
        val clearsMinimumStock: Boolean = false,
    ) {
        /** Whether this only switches the medication off, see [archive]. */
        internal val isArchive: Boolean
            get() = this == archivePatch

        internal object Serializer : HandWrittenCodable<MedicationPatch>("MedicationPatch") {
            override fun init(c: KeyedDecodingContainer) = MedicationPatch(
                name = c.decodeIfPresent<String>("name"),
                dose = c.decodeIfPresent<String>("dose"),
                treatmentClass = c.decodeIfPresent<String>("treatmentClass"),
                dosesPerUnit = c.decodeIfPresent<Int>("dosesPerUnit"),
                unitsPerDose = c.decodeIfPresent<Double>("unitsPerDose"),
                category = c.decodeIfPresent<String>("category"),
                active = c.decodeIfPresent<Boolean>("active"),
                notificationsEnabled = c.decodeIfPresent<Boolean>("notificationsEnabled"),
                schedules = c.decodeIfPresent<List<MedicationScheduleDTO>>("schedules"),
                oneShot = c.decodeIfPresent<Boolean>("oneShot"),
                startsOn = c.decodeIfPresent<String>("startsOn"),
                endsOn = c.decodeIfPresent<String>("endsOn"),
                deliveryForm = c.decodeIfPresent<String>("deliveryForm"),
                liveActivityEnabled = c.decodeIfPresent<Boolean>("liveActivityEnabled"),
                criticalAlarmEnabled = c.decodeIfPresent<Boolean>("criticalAlarmEnabled"),
                trackInjectionSites = c.decodeIfPresent<Boolean>("trackInjectionSites"),
                allowedInjectionSites = c.decodeIfPresent<List<String>>("allowedInjectionSites"),
                asNeeded = c.decodeIfPresent<Boolean>("asNeeded"),
                trackIntake = c.decodeIfPresent<Boolean>("trackIntake"),
                autoMarkTaken = c.decodeIfPresent<Boolean>("autoMarkTaken"),
                note = c.decodeIfPresent<String>("note"),
                minimumStockDoses = c.decodeIfPresent<Int>("minimumStockDoses"),
                clearsMinimumStock = c.contains("minimumStockDoses") && c.decodeNil("minimumStockDoses"),
                clearsEndsOn = c.contains("endsOn") && c.decodeNil("endsOn"),
                clearsDosesPerUnit = c.contains("dosesPerUnit") && c.decodeNil("dosesPerUnit"),
            )

            override fun encode(value: MedicationPatch, c: KeyedEncodingContainer) {
                c.encodeIfPresent(value.name, "name")
                c.encodeIfPresent(value.dose, "dose")
                c.encodeIfPresent(value.treatmentClass, "treatmentClass")
                if (value.clearsDosesPerUnit && value.dosesPerUnit == null) {
                    c.encodeNil("dosesPerUnit")
                } else {
                    c.encodeIfPresent(value.dosesPerUnit, "dosesPerUnit")
                }
                c.encodeIfPresent(value.unitsPerDose, "unitsPerDose")
                c.encodeIfPresent(value.category, "category")
                c.encodeIfPresent(value.active, "active")
                c.encodeIfPresent(value.notificationsEnabled, "notificationsEnabled")
                c.encodeIfPresent(value.schedules, "schedules")
                c.encodeIfPresent(value.oneShot, "oneShot")
                c.encodeIfPresent(value.startsOn, "startsOn")
                if (value.clearsEndsOn && value.endsOn == null) c.encodeNil("endsOn") else c.encodeIfPresent(value.endsOn, "endsOn")
                c.encodeIfPresent(value.deliveryForm, "deliveryForm")
                c.encodeIfPresent(value.liveActivityEnabled, "liveActivityEnabled")
                c.encodeIfPresent(value.criticalAlarmEnabled, "criticalAlarmEnabled")
                c.encodeIfPresent(value.trackInjectionSites, "trackInjectionSites")
                c.encodeIfPresent(value.allowedInjectionSites, "allowedInjectionSites")
                c.encodeIfPresent(value.asNeeded, "asNeeded")
                c.encodeIfPresent(value.trackIntake, "trackIntake")
                c.encodeIfPresent(value.autoMarkTaken, "autoMarkTaken")
                c.encodeIfPresent(value.note, "note")
                if (value.clearsMinimumStock && value.minimumStockDoses == null) {
                    c.encodeNil("minimumStockDoses")
                } else {
                    c.encodeIfPresent(value.minimumStockDoses, "minimumStockDoses")
                }
            }
        }
    }

    /** Leave it out, send null, send a value: three different wishes. */
    sealed interface PatchField<out Value> {
        data object Absent : PatchField<Nothing>
        data object Null : PatchField<Nothing>
        data class Value<out T>(val value: T) : PatchField<T>
    }

    /** `PUT /api/medications/{id}/intake/{eventId}`. */
    @Serializable(with = IntakePatch.Serializer::class)
    data class IntakePatch(
        val status: String? = null,
        val takenAt: PatchField<Instant> = PatchField.Absent,
        val skipped: Boolean? = null,
        /** A value pins the dose to this slot, null takes the pin away. */
        val forceSlotInstant: PatchField<Instant> = PatchField.Absent,
        val injectionSite: PatchField<String> = PatchField.Absent,
        /**
         * The slot the row stood on: named by an undo that puts a row back (so the server keeps it there), or for a
         * dose taken in its very minute, see [DoseTakeRule.isOnTheMinute].
         */
        val scheduledFor: Instant? = null,
        /** The version of the row this edit is about. Sent only where the server checks it, see [serverChecksEdits]. */
        val expectedSyncVersion: Int? = null,
    ) {
        /** `init(takenAt:)` with a time or none. */
        constructor(status: String? = null, takenAt: Instant?, skipped: Boolean? = null) :
            this(status, if (takenAt == null) PatchField.Absent else PatchField.Value(takenAt), skipped)

        internal object Serializer : HandWrittenCodable<IntakePatch>("IntakePatch") {
            override fun init(c: KeyedDecodingContainer) = IntakePatch(
                status = c.decodeIfPresent<String>("status"),
                takenAt = decodeField(c, "takenAt") { c.decodeDate(it) },
                skipped = c.decodeIfPresent<Boolean>("skipped"),
                forceSlotInstant = decodeField(c, "forceSlotInstant") { c.decodeDate(it) },
                injectionSite = decodeField(c, "injectionSite") { c.decode<String>(it) },
                scheduledFor = c.decodeDateIfPresent("scheduledFor"),
                expectedSyncVersion = c.decodeIfPresent<Int>("expectedSyncVersion"),
            )

            override fun encode(value: IntakePatch, c: KeyedEncodingContainer) {
                c.encodeIfPresent(value.status, "status")
                c.encodeIfPresent(value.skipped, "skipped")
                c.encodeIfPresent(value.expectedSyncVersion, "expectedSyncVersion")
                if (value.scheduledFor != null) {
                    // To the millisecond, or the row would count as moved.
                    c.encode(SlotDateSerializer.text(value.scheduledFor), "scheduledFor")
                    encodeField(value.takenAt, c, "takenAt") { c.encode(SlotDateSerializer.text(it), "takenAt") }
                } else {
                    encodeField(value.takenAt, c, "takenAt") { c.encodeDate(it, "takenAt") }
                }
                encodeField(value.forceSlotInstant, c, "forceSlotInstant") { c.encodeDate(it, "forceSlotInstant") }
                encodeField(value.injectionSite, c, "injectionSite") { c.encode(it, "injectionSite") }
            }

            private fun <T> decodeField(c: KeyedDecodingContainer, key: String, decode: (String) -> T): PatchField<T> = when {
                !c.contains(key) -> PatchField.Absent
                c.decodeNil(key) -> PatchField.Null
                else -> PatchField.Value(decode(key))
            }

            private fun <T> encodeField(field: PatchField<T>, c: KeyedEncodingContainer, key: String, encode: (T) -> Unit) = when (field) {
                is PatchField.Absent -> Unit
                is PatchField.Null -> c.encodeNil(key)
                is PatchField.Value -> encode(field.value)
            }
        }
    }

    /** One entry of `POST /api/medications/intake/bulk`. */
    @Serializable
    data class BulkIntakeEntry(
        val medicationId: String,
        val scheduledFor: SlotDate? = null,
        val takenAt: WireDate? = null,
        val skipped: Boolean,
        /** The row itself is unique by it, so a second attempt finds the first. */
        val idempotencyKey: String? = null,
        val injectionSite: String? = null,
        /** What was really taken, when it was not the planned dose. */
        val doseTaken: String? = null,
        val source: String? = null,
        val externalId: String? = null,
        val forceSlotInstant: WireDate? = null,
    )

    companion object {
        /** The longest span the server answers. */
        const val doseHistoryMaxWindowDays = 366

        /** What archiving writes. */
        internal val archivePatch = MedicationPatch(active = false)
    }
}

// omitted: encoder: is hlJson
// inlined: injectionSite: goes out with the dose by its slot, see BulkIntakeEntry
// omitted: deleteMedication: `DELETE` erases the doses with the medication; the archive is a change, see delete
// omitted: useCapabilitySuite: a test hands in its own UserDefaults
