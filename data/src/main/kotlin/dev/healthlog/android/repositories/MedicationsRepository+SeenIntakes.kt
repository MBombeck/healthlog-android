package dev.healthlog.android.repositories

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationDoseHistoryRow
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationIntakeWireDTO
import dev.healthlog.android.models.PaginatedIntakeEnvelope
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.repositories.MedicationsRepository.IntakePatch
import dev.healthlog.android.repositories.MedicationsRepository.PatchField
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlin.math.abs
import kotlinx.serialization.Serializable

/**
 * A row of the history as the page shows it. A correction and a delete name a
 * row by its id, and the server then changes whatever the row holds by that
 * time: a dose taken on another phone meanwhile would go without a word. So the
 * page says what it shows, and a write that comes late goes out only while the
 * row still says the same. iOS sends it either way.
 */
@Serializable
data class SeenIntake(
    val scheduledFor: WireDate,
    val takenAt: WireDate? = null,
    val skipped: Boolean = false,
    val autoRecorded: Boolean? = null,
    /** Null from the ledger, which does not name it, and once a change of this device is on its way. */
    val syncVersion: Int? = null,
    val readAt: WireDate = HLClock.now(),
) {
    /** Somebody took this dose. One the server recorded by itself gives way to the person and does not count. */
    val holdsTake: Boolean
        get() = takenAt != null && !skipped && autoRecorded != true

    /** Seconds a page may be old and still count as what the server has, as for the doses of today. */
    internal fun isRecent(now: Instant = HLClock.now()): Boolean = abs(now.timeIntervalSince(readAt)) <= recent

    internal fun says(takenAt: Instant?, skipped: Boolean): Boolean = this.skipped == skipped && isSameMoment(this.takenAt, takenAt)

    /** The row after [patch], as this device shows it before the server has it. */
    internal fun applying(patch: IntakePatch): SeenIntake = copy(
        takenAt = when (val field = patch.takenAt) {
            is PatchField.Absent -> takenAt
            is PatchField.Null -> null
            is PatchField.Value -> field.value
        },
        skipped = patch.skipped ?: skipped,
        autoRecorded = null,
        syncVersion = null,
    )

    companion object {
        internal const val recent = 120.0

        /** The wire carries whole seconds, the server's rows also parts of one. */
        internal fun isSameMoment(lhs: Instant?, rhs: Instant?): Boolean =
            if (lhs == null || rhs == null) lhs == rhs else abs(lhs.timeIntervalSince(rhs)) < 1

        /** What a page shows. It does not know when that was read, so it counts as old until a reading says the same, see [standing]. */
        fun shown(event: PaginatedIntakeEvent): SeenIntake =
            SeenIntake(event.scheduledFor, event.takenAt, event.skipped, event.autoRecorded, event.syncVersion, readAt = Instant.EPOCH)

        fun shown(intake: MedicationDoseHistoryRow.Intake): SeenIntake =
            SeenIntake(intake.scheduledFor, intake.takenAt, intake.skipped, intake.autoRecorded, readAt = Instant.EPOCH)

        /** A dose of today's list. */
        fun shown(intake: MedicationIntake): SeenIntake = SeenIntake(
            intake.scheduledAt, intake.takenAt, skipped = intake.status == IntakeStatus.skipped, syncVersion = intake.syncVersion, readAt = Instant.EPOCH,
        )
    }
}

internal fun MedicationsRepository.remember(id: String, row: SeenIntake) {
    val before = seenIntakes[id]
    val version = row.syncVersion ?: before?.takeIf { it.says(row.takenAt, row.skipped) }?.syncVersion
    seenIntakes[id] = row.copy(syncVersion = version)
}

internal fun MedicationsRepository.remember(event: PaginatedIntakeEvent) =
    remember(event.id, SeenIntake(event.scheduledFor, event.takenAt, event.skipped, event.autoRecorded, event.syncVersion))

internal fun MedicationsRepository.remember(row: MedicationDoseHistoryRow) {
    val intake = row.intake ?: return
    remember(intake.id ?: return, SeenIntake(intake.scheduledFor, intake.takenAt, intake.skipped, intake.autoRecorded))
}

/** What a write answered is what the page shows from then on. A dose that moved to another slot has another row. */
internal fun MedicationsRepository.remember(written: MedicationIntakeWireDTO, insteadOf: String) {
    if (written.id != insteadOf) seenIntakes.remove(insteadOf)
    remember(written.id, SeenIntake(written.scheduledFor, written.takenAt, written.skipped, syncVersion = written.syncVersion))
}

/**
 * The row a write stands on: what its page shows, with the moment and the
 * version of the last reading that said the same. The form, another page and a
 * reload read the same rows. What they found counts for a page only when the
 * page shows it as well; one that is behind them stays as old as it is.
 */
internal fun MedicationsRepository.standing(eventId: String, shown: SeenIntake): SeenIntake =
    seenIntakes[eventId]?.takeIf { it.says(shown.takenAt, shown.skipped) } ?: shown

/** A page of the history for the app itself. What a page of the app shows goes through `intakeHistory`, which remembers it. */
internal suspend fun MedicationsRepository.historyPage(medicationID: String, limit: Int, offset: Int = 0): PaginatedIntakeEnvelope = api.send(
    APIRequest.get<PaginatedIntakeEnvelope>(
        "/api/medications/$medicationID/intake",
        query = listOf("limit" to "$limit", "offset" to "$offset", "sortBy" to "scheduledFor", "sortDir" to "desc"),
    ),
)

/**
 * The row as the server has it now, or null when it is gone. The newest come
 * first, so once a page ends a day before [around] it cannot follow any more:
 * the server may have put a dose on a slot before the one it was sent for.
 */
internal suspend fun MedicationsRepository.currentRow(
    medicationId: String,
    around: Instant,
    matches: (PaginatedIntakeEvent) -> Boolean,
): PaginatedIntakeEvent? {
    var offset = 0
    while (true) {
        val events = historyPage(medicationId, limit = historyPageLimit, offset = offset).events
        events.firstOrNull(matches)?.let { return it }
        if (events.size < historyPageLimit || events.last().scheduledFor < around.minusSeconds(86_400)) return null
        offset += events.size
    }
}

private const val historyPageLimit = 200

/**
 * Whether a correction still means the row it was made for. False when the row
 * says already what the correction wanted: it landed, and only the answer was
 * lost. Throws when the row says something else.
 */
internal suspend fun MedicationsRepository.stillNeeds(patch: IntakePatch, medicationId: String, eventId: String, seen: SeenIntake): Boolean {
    val row = currentRow(medicationId, around = seen.scheduledFor) { it.id == eventId }
    if (row != null && seen.says(row.takenAt, row.skipped)) return true
    val wanted = seen.applying(patch)
    if (row != null && wanted.says(row.takenAt, row.skipped) && !wanted.says(seen.takenAt, seen.skipped)) return false
    throw HLError.WriteConflictUnresolved(IntakeUndoPrecondition.changedSinceSeenCode)
}

/** The row a correction found done, in the form a write answers with. */
internal fun SeenIntake.asIntake(id: String, medicationId: String): MedicationIntake = MedicationIntake(
    id = id,
    medicationId = medicationId,
    scheduledAt = scheduledFor,
    takenAt = takenAt,
    status = when {
        skipped -> IntakeStatus.skipped
        takenAt != null -> IntakeStatus.taken
        else -> IntakeStatus.pending
    },
)

/**
 * Deletes a row only while it is what the person saw, or what their own tap put
 * there. [expected] goes to the server, which checks it in one step. A server
 * that cannot is read first, whatever the page knows, and the row has to be
 * exactly that one. When the server says that the row moved on, it is read as
 * well: gone, an earlier send of this delete landed and only its answer was
 * lost; the same but for its version, a job touched it. Anything else stands,
 * and the person is told.
 */
internal suspend fun MedicationsRepository.deleteAsSeen(
    medicationId: String,
    eventId: String,
    expected: IntakeUndoPrecondition?,
    seen: SeenIntake,
    idempotencyKey: IdempotencyKey,
) {
    val writeKey = expected?.idempotencyKey

    suspend fun delete(condition: IntakeUndoPrecondition?) = deleteIntakeRequest(medicationId, eventId, condition, idempotencyKey)

    suspend fun readAndDelete() {
        // Gone is what the person asked for.
        val row = currentRow(medicationId, around = seen.scheduledFor) { it.id == eventId } ?: return
        val isTheirs = writeKey == null || row.idempotencyKey == writeKey
        if (!isTheirs || !seen.says(row.takenAt, row.skipped)) throw IntakeUndoPrecondition.changedSinceSeenNotice
        delete(IntakeUndoPrecondition.of(row.syncVersion, writeKey))
    }

    try {
        if (expected?.queryItems(capabilities = capabilityDefaults).orEmpty().isEmpty()) return readAndDelete()
        try {
            delete(expected)
        } catch (error: HLError) {
            if (!IntakeUndoPrecondition.isChangedSinceSeen(error)) throw error
            readAndDelete()
        }
    } catch (error: HLError.Server) {
        // The row is gone already, or the medication and its intakes with it.
        if (!error.refuses(404)) throw error
    }
}

// inlined: IntakeDeleteProof, ownWrite: every delete names what was seen, that of an own write its key and version as well
// inlined: deleteRead: deleteAsSeen
// inlined: intakeEvent: currentRow
// inlined: serverChecksDeletes: IntakeUndoPrecondition.queryItems, empty where the server checks nothing
