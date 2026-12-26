package dev.healthlog.android.repositories

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.PlannedTime
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.WireDateSerializer
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.jsonObject
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.stringValue
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonObject

/** A missed dose is the server's to say. */
val IntakeStatus.isReadOnlyTerminal: Boolean
    get() = this == IntakeStatus.missed

/** The word a write sends. A state nobody may write never reaches the network or the outbox. */
val IntakeStatus.writableRawValue: String
    get() {
        if (this == IntakeStatus.unknown) {
            throw HLError.Server(422, "medications.intake.status_unknown", "An intake status this build cannot name is never written back.")
        }
        if (isReadOnlyTerminal) throw HLError.Server(422, "medications.intake.status_read_only", "A missed intake is read-only.")
        return rawValue
    }

/** One span for "remind me later", wherever it is offered. The account sets it. */
object MedicationSnooze {
    const val serverDefaultMinutes = 30
    val allowedMinutes: IntRange = 5..240
    val choices: List<Int> = listOf(5, 10, 15, 20, 30, 45, 60, 90, 120, 180, 240)
    internal const val minutesDefaultsKey = "hl.medications.snoozeMinutes"

    /** Seconds. */
    val interval: Double
        get() = interval(UserDefaults.standard)

    val minutes: Int
        get() = minutes(UserDefaults.standard)

    fun interval(defaults: UserDefaults): Double = minutes(defaults) * 60.0

    fun minutes(defaults: UserDefaults): Int {
        if (!MedicationCapabilities.isOpen(MedicationCapability.snoozeSetting, defaults) || !defaults.contains(minutesDefaultsKey)) {
            return serverDefaultMinutes
        }
        return defaults.integer(forKey = minutesDefaultsKey).takeIf { it in allowedMinutes } ?: serverDefaultMinutes
    }

    /** Null forgets it. */
    fun record(serverMinutes: Int?, defaults: UserDefaults = UserDefaults.standard) = defaults.set(serverMinutes, forKey = minutesDefaultsKey)

    fun clamped(minutes: Int): Int = minutes.coerceIn(allowedMinutes)

    /** "Remind me later (30 min)" */
    fun actionTitle(minutes: Int = this.minutes): String = localized("med.dose.action.snooze", minutes)
}
// omitted: didChange: whoever shows the span watches the key with `UserDefaults.addObserver`

/** The row the person saw when they tapped "Undo". The server deletes it only while it still is that one. */
class IntakeUndoPrecondition private constructor(val syncVersion: Int?, val idempotencyKey: String?) {
    /** Empty while the server does not know the question. */
    internal fun queryItems(capabilities: UserDefaults): List<Pair<String, String>> {
        if (!MedicationCapabilities.isOpen(MedicationCapability.undoPrecondition, capabilities)) return emptyList()
        return listOfNotNull(
            syncVersion?.let { "expectedSyncVersion" to "$it" },
            idempotencyKey?.let { "expectedIdempotencyKey" to it },
        )
    }

    override fun equals(other: Any?): Boolean =
        other is IntakeUndoPrecondition && syncVersion == other.syncVersion && idempotencyKey == other.idempotencyKey

    override fun hashCode(): Int = listOf(syncVersion, idempotencyKey).hashCode()

    companion object {
        const val changedSinceSeenCode = "medications.intake.changedSinceSeen"
        internal const val maxKeyLength = 128
        const val invalidPreconditionCode = "medications.intake.invalidPrecondition"

        /** Null when neither is known. What the server would refuse is left out. */
        fun of(syncVersion: Int?, idempotencyKey: String?): IntakeUndoPrecondition? {
            val version = syncVersion?.takeIf { it >= 0 }
            val key = idempotencyKey?.takeIf { it.isNotEmpty() && it.length <= maxKeyLength }
            return if (version == null && key == null) null else IntakeUndoPrecondition(version, key)
        }

        fun isInvalidPrecondition(error: Throwable): Boolean =
            error is HLError.Server && error.status == 422 && error.code == invalidPreconditionCode

        val invalidPreconditionNotice: HLError
            get() = HLError.Server(422, invalidPreconditionCode, localized("med.undo.invalid_precondition"))

        fun isChangedSinceSeen(error: Throwable): Boolean =
            error is HLError.Server && error.status == 409 && error.code == changedSinceSeenCode

        val changedSinceSeenNotice: HLError
            get() = HLError.Server(409, changedSinceSeenCode, localized("med.undo.changed_since_seen"))
    }
}

/** A slot as this server names it, see [PlannedTime]. Without a word about its version it counts as an old one: a newer server takes both. */
internal fun MedicationsRepository.asNamedByServer(slot: Instant): Instant =
    if (KnownServerVersion.isAtLeast(PlannedTime.firstOfTwoMinimumServerVersion, defaults = capabilityDefaults)) slot else PlannedTime.asBefore151(slot, profileTimeZoneProvider())

/**
 * The pin of a dose taken within the hour before the first of two, when the server means the second: by its clock the
 * dose comes too early, and named alone it would be an extra one.
 */
private fun MedicationsRepository.pinOnTheSecond(slot: Instant?, takenAt: Instant?, skipped: Boolean): Instant? {
    if (slot == null || takenAt == null || skipped) return null
    return asNamedByServer(slot).takeIf { it != slot && it.timeIntervalSince(takenAt) > DoseTakeRule.dueLead }
}

internal fun MedicationsRepository.asNamedByServer(entry: MedicationsRepository.BulkIntakeEntry) = entry.copy(
    scheduledFor = entry.scheduledFor?.let { asNamedByServer(it) },
    forceSlotInstant = entry.forceSlotInstant?.let { asNamedByServer(it) } ?: pinOnTheSecond(entry.scheduledFor, entry.takenAt, entry.skipped),
)

internal fun MedicationsRepository.asNamedByServer(body: MedicationsRepository.MedicationIdIntakeBody): MedicationsRepository.MedicationIdIntakeBody {
    val early = if (body.forceSlotInstant == null) pinOnTheSecond(body.scheduledFor, body.takenAt, body.skipped) else null
    if (early != null) return body.copy(scheduledFor = null, forceSlotInstant = early)
    return body.copy(scheduledFor = body.scheduledFor?.let { asNamedByServer(it) }, forceSlotInstant = body.forceSlotInstant?.let { asNamedByServer(it) })
}

internal fun MedicationsRepository.asNamedByServer(patch: MedicationsRepository.IntakePatch) = patch.copy(
    scheduledFor = patch.scheduledFor?.let { asNamedByServer(it) },
    forceSlotInstant = when (val pin = patch.forceSlotInstant) {
        is MedicationsRepository.PatchField.Value -> MedicationsRepository.PatchField.Value(asNamedByServer(pin.value))
        else -> pin
    },
)

/**
 * The time of a dose exactly as the server named it. A dose outside the plan
 * lies on the part of a second it was recorded in, and the server finds its row
 * by nothing less. A planned one is a whole minute and goes out as on iOS.
 */
typealias SlotDate = @Serializable(with = SlotDateSerializer::class) Instant

object SlotDateSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.SlotDate", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): Instant = WireDateSerializer.deserialize(decoder)
    override fun serialize(encoder: Encoder, value: Instant) =
        encoder.encodeString(if (value.nano == 0) iso8601(value) else value.truncatedTo(ChronoUnit.MILLIS).toString())
}

/** Refusals of an intake in plain words. */
object IntakeWriteRefusal {
    /** Taken and skipped never name the row, see [MedicationsRepository.record]. Said by the app itself; nothing was sent. */
    internal val byRowID: HLError
        get() = HLError.Server(422, "medications.intake.by_row_id", "A dose is answered by its slot, not by its row.")

    /**
     * The write came to lie on another dose than the one it named and was taken
     * back, or it would have, see `refuseStraySkip` and `lookBeforeWriting`. The
     * catalogue has no sentence about a plan that changed; this one is true, and
     * the dose shows as open.
     */
    internal val onAnotherDose: HLError
        get() = HLError.Server(422, onAnotherDoseCode, localized("That couldn’t be saved just now — nothing was changed."))
    const val onAnotherDoseCode = "medications.intake.on_another_dose"

    const val forceSlotOccupiedCode = "medications.intake.force_slot.occupied"
    const val forceSlotInvalidCode = "medications.intake.force_slot.invalid"
    const val forceSlotHeldByTakeCode = "medications.intake.force_slot.occupied.held_by_take"

    /** With the time of the dose that holds the slot. Null when a skipped one does, or for any other answer. */
    fun occupiedPin(status: Int, code: String?, body: ByteArray): HLError? {
        if (status != 422 || code != forceSlotOccupiedCode) return null
        val meta = jsonObject(with = body)?.get("meta") as? JsonObject ?: return null
        val takenAt = meta["takenAt"].stringValue?.let { IntakeAnsweredSlot.parse(it) } ?: return null
        return HLError.Server(422, forceSlotHeldByTakeCode, MedicationAlreadyTaken(takenAt, source = meta["takenVia"].stringValue).message)
    }

    fun throwIfPinHeldByTake(status: Int, code: String?, body: ByteArray) {
        occupiedPin(status, code, body)?.let { throw it }
    }

    fun explained(error: HLError): HLError {
        if (error !is HLError.Server || !error.refuses(422)) return error
        return when (error.code) {
            forceSlotOccupiedCode -> HLError.Server(422, forceSlotOccupiedCode, localized("med.intake.force_slot_occupied"))
            forceSlotInvalidCode -> HLError.Server(422, forceSlotInvalidCode, localized("med.intake.force_slot_invalid"))
            else -> error
        }
    }
}

// omitted: replacesTake: this app writes over a dose by its slot alone, and only from the row the person marks; the server refuses the rest
