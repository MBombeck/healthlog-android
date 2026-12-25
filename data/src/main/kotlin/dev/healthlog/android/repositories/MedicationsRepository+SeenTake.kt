package dev.healthlog.android.repositories

import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.repositories.MedicationsRepository.IntakePatch
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError

// **A take changed to skipped on purpose names the take it changes.**
//
// A person who sees a take and says that it was not one means that very take,
// and says so with its version. Changed since, whatever stands there stands.
// Only so may such a skip wait in the outbox.

/**
 * `PUT /api/medications/{id}/intake/{eventId}` with the version of [seen]. The
 * list may not have said it, or a write of this phone was still on its way: then
 * the row is read, and has to hold the very take the person saw.
 */
internal suspend fun MedicationsRepository.skipSeenTake(
    patch: IntakePatch,
    medicationId: String,
    eventId: String,
    seen: SeenIntake,
    idempotencyKey: IdempotencyKey,
): MedicationIntake {
    /** The row now, while it is the one that was seen. Null when it says "skipped" already, which is what was asked for. */
    suspend fun versionNow(): Int? {
        val row = currentRow(medicationId, around = seen.scheduledFor) { it.id == eventId }
        if (row == null || (!row.skipped && row.takenAt == null)) throw HLError.WriteConflictUnresolved(IntakeUndoPrecondition.changedSinceSeenCode)
        if (row.skipped) return null
        if (!seen.says(row.takenAt, row.skipped)) throw MedicationAlreadyTaken(takenAt = row.takenAt, source = row.takenVia)
        // A server that checks versions names one on every row.
        return row.syncVersion ?: throw HLError.WriteConflictUnresolved(IntakeUndoPrecondition.changedSinceSeenCode)
    }

    suspend fun put(version: Int) =
        putIntake(medicationId, eventId, patch.copy(expectedSyncVersion = version), IdempotencyKey("${idempotencyKey.raw}.v$version"))

    val done = seen.applying(patch).asIntake(eventId, medicationId)
    val version = seen.syncVersion ?: versionNow() ?: return done
    return try {
        put(version)
    } catch (error: HLError) {
        if (!IntakeUndoPrecondition.isChangedSinceSeen(error)) throw error
        // A job of the server moves the version on and changes nothing a person saw.
        val now = versionNow() ?: return done
        if (now == version) throw error
        put(now)
    }
}

// omitted: namesSeenTake, versionToReplace, postStatus, putEdit, skipping: parts of iOS's two ways; here only the correction of a row writes one, see `MedicationsRepository.updateIntake`
