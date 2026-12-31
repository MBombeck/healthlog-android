package dev.healthlog.android.widgetshared

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.PlannedTime
import dev.healthlog.android.util.SlotDateSerializer
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlin.math.abs
import kotlinx.serialization.Serializable

/**
 * One dose that is settled: taken or skipped, here or elsewhere. An entry whose
 * [outcome] is `reopened` is the opposite, the note that its slot is open again.
 */
@Serializable
data class ResolvedDose(
    val medicationId: String,
    val slotAt: WireDate,
    val slotId: String? = null,
    val takenAt: WireDate? = null,
    val source: String? = null,
    /** To the millisecond: in whole seconds it lost against a list read a moment earlier in the same second, and a dose just taken stayed open. */
    @Serializable(with = SlotDateSerializer::class) val recordedAt: Instant = HLClock.now(),
    val intakeId: String? = null,
    /** Null reads as taken. */
    val outcome: MedicationIntakeOutcome? = null,
    /** [ownWriteOrigin] for what this device recorded, null for a push. */
    val origin: String? = null,
    /** The idempotency key of the own write, so exactly this entry is settled later. */
    val writeKey: String? = null,
    /** The write is still in the outbox: no answer of the server can know the dose. */
    val awaitsUpload: Boolean? = null,
    /** A take no slot was named for, filed under the moment it was taken. It closes no slot; a plan counted from the last dose goes on from it. */
    val extra: Boolean? = null,
    /** [asOf] in milliseconds. */
    internal val asOfMs: Long? = null,
) {
    /** The moment the server recorded it. Held against the list's own, it orders push and list on one clock. */
    val asOf: Instant?
        get() = asOfMs?.let { Instant.ofEpochMilli(it) }

    val isExtra: Boolean
        get() = extra == true

    val isAwaitingUpload: Boolean
        get() = awaitsUpload == true

    /** Whether the entry outweighs a state from [after]: it is newer, or the server has not seen it yet. */
    fun speaks(after: Instant?, listAsOf: Instant? = null): Boolean = isAwaitingUpload || isNewer(than = after, listAsOf = listAsOf)

    /**
     * On the server's clock where both carry it, so a push that arrives late
     * never outvotes a newer list. Otherwise by the times of this device.
     */
    fun isNewer(than: Instant?, listAsOf: Instant?): Boolean {
        val asOf = asOf
        if (asOf != null && listAsOf != null) {
            return asOf > if (isReopened) listAsOf else listAsOf.minusSeconds(serverOrderMargin)
        }
        if (than == null) return true
        return recordedAt > than
    }

    val wasTaken: Boolean
        get() = outcome == null || outcome == MedicationIntakeOutcome.taken

    val isReopened: Boolean
        get() = outcome == MedicationIntakeOutcome.reopened

    /** The same medication, and a slot no further away than [ResolvedReminderPlan.driftTolerance]. An extra take is on no slot, so only its own moment names it. */
    fun isSameSlot(medicationId: String, slotAt: Instant): Boolean =
        this.medicationId == medicationId && abs(this.slotAt.timeIntervalSince(slotAt)) <= (if (isExtra) 1.0 else ResolvedReminderPlan.driftTolerance)

    companion object {
        const val ownWriteOrigin = "own"

        /** Seconds a dose may be older than the list and still count: showing a taken dose as open is the costly mistake. */
        const val serverOrderMargin = 1L
    }
}

/** The push that says a dose was recorded. Flat fields and no name of a medication. */
object MedicationIntakeRecordedPush {
    const val eventType = "MEDICATION_INTAKE_RECORDED"

    /** Null for anything without a medication, a slot or a known outcome. */
    fun parse(userInfo: Map<String, Any?>, now: Instant = HLClock.now()): ResolvedDose? {
        if (userInfo["eventType"] != eventType) return null
        val medicationId = string(userInfo["medicationId"])?.takeIf { it.length <= 128 } ?: return null
        val slotAt = date(userInfo["slotInstant"])?.let { PlannedTime.read(it) } ?: return null
        val rawOutcome = userInfo["outcome"] as? String ?: return null
        val outcome = MedicationIntakeOutcome.entries.fromRawValue(rawOutcome.lowercase()) ?: return null
        return ResolvedDose(
            medicationId = medicationId,
            slotAt = slotAt,
            takenAt = if (outcome == MedicationIntakeOutcome.taken) date(userInfo["takenAt"]) else null,
            source = if (outcome == MedicationIntakeOutcome.reopened) null else string(userInfo["takenVia"]),
            recordedAt = now,
            intakeId = string(userInfo["intakeId"])?.takeIf { it.length <= 128 },
            outcome = outcome,
            asOfMs = date(userInfo["asOf"])?.toEpochMilli(),
        )
    }

    fun threadIdentifier(medicationId: String): String = "medication-$medicationId"

    private fun string(value: Any?): String? = (value as? String)?.ifEmpty { null }

    /** ISO 8601, or a number of seconds or milliseconds. */
    fun date(value: Any?): Instant? {
        if (value is Number) {
            val number = value.toDouble()
            return Instant.ofEpochMilli((if (number > 10_000_000_000) number else number * 1000).toLong())
        }
        return (value as? String)?.let { iso8601WithFractional(it) }
    }
}

/** Open once the server reported that it sends the push. */
object MedicationIntakeRecordedGate {
    fun isOpen(defaults: UserDefaults): Boolean =
        MedicationCapabilities.isOpen(MedicationCapability.intakeRecordedPush, defaults = defaults)
}

// inlined: recordedAtMs: recordedAt is written to the millisecond
