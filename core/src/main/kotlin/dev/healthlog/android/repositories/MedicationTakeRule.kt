package dev.healthlog.android.repositories

import dev.healthlog.android.models.IntakeSlotAttribution
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.PlannedTime
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlin.math.abs

/** The slot an intake answer names in `slotInstant`. Missing, null and a moment are three different answers. */
sealed interface IntakeAnsweredSlot {
    /** Nothing said: an older server. */
    data object Unstated : IntakeAnsweredSlot

    /** The row is on no slot: a dose outside the plan. */
    data object NoSlot : IntakeAnsweredSlot

    data class Slot(val instant: Instant) : IntakeAnsweredSlot

    /** Without a word the slot the write named counts, with "none" no slot does. */
    fun resolved(sent: Instant?): Instant? = when (this) {
        is Unstated -> sent
        is NoSlot -> null
        is Slot -> instant
    }

    val isExtraDose: Boolean
        get() = this == NoSlot

    companion object {
        fun decode(from: KeyedDecodingContainer, forKey: String): IntakeAnsweredSlot {
            if (!from.contains(forKey)) return Unstated
            if (from.decodeNil(forKey)) return NoSlot
            tryOrNull { from.decodeDate(forKey) }?.let { return Slot(PlannedTime.read(it)) }
            tryOrNull { from.decode<String>(forKey) }?.let { parse(it) }?.let { return Slot(PlannedTime.read(it)) }
            return Unstated
        }

        fun parse(raw: String): Instant? = iso8601WithFractional(raw)
    }
}

/**
 * How a dose names its slot. One that is due, overdue or missed goes out with
 * `scheduledFor`. One still ahead, by six hours at most, is pinned with
 * `forceSlotInstant`. Further ahead it is an extra dose and the slot stays open.
 */
object DoseTakeRule {
    /** How far ahead of a take a pin reaches, in seconds. */
    const val pinReach = IntakeSlotAttribution.nearSlotCeilingMinutes * 60

    /** How long before its time a dose is due by default, in seconds. */
    const val dueLead = 60.0 * 60

    enum class Binding { scheduledFor, pinned, extraDose }

    fun binding(slot: Instant, takenAt: Instant): Binding {
        val ahead = slot.timeIntervalSince(takenAt)
        if (ahead <= dueLead) return Binding.scheduledFor
        return if (ahead <= pinReach) Binding.pinned else Binding.extraDose
    }

    /**
     * A dose taken in the very minute of its slot is named and never pinned: up to 1.50 the history of the
     * server shows the slot of such a pin as missed. The name reaches it as well, on every server.
     */
    fun isOnTheMinute(slot: Instant, takenAt: Instant?): Boolean = takenAt != null && abs(takenAt.timeIntervalSince(slot)) < 60

    /**
     * The pin of a dose taken before its own window [opens]. The plan may open it later than an hour ahead, and a
     * dose before that would count as extra and leave the slot open. Null when it is open, unknown or too far ahead.
     */
    fun pinBeforeTheWindow(slot: Instant, takenAt: Instant, opens: Instant?): Instant? =
        slot.takeIf { opens != null && takenAt < opens && slot.timeIntervalSince(takenAt) <= pinReach }

    data class SingleRouteFields(val scheduledFor: Instant?, val forceSlotInstant: Instant?, val extraDose: Boolean)

    /** What the single route is sent. A skip and a pin go out as they are; "extra" never travels with a slot. [byNameAlone]: never turned into a pin, however far ahead. */
    fun singleRouteFields(
        scheduledFor: Instant?,
        forceSlotInstant: Instant?,
        takenAt: Instant?,
        skipped: Boolean,
        extraDose: Boolean,
        byNameAlone: Boolean = false,
    ): SingleRouteFields {
        if (skipped) return SingleRouteFields(scheduledFor = scheduledFor, forceSlotInstant = null, extraDose = false)
        if (forceSlotInstant != null && isOnTheMinute(forceSlotInstant, takenAt)) {
            return SingleRouteFields(scheduledFor = forceSlotInstant, forceSlotInstant = null, extraDose = false)
        }
        if (forceSlotInstant != null) {
            return SingleRouteFields(scheduledFor = scheduledFor, forceSlotInstant = forceSlotInstant, extraDose = false)
        }
        if (scheduledFor == null) return SingleRouteFields(scheduledFor = null, forceSlotInstant = null, extraDose = extraDose)
        // The server stamps the time itself, the slot goes out as named.
        if (takenAt == null || byNameAlone) return SingleRouteFields(scheduledFor = scheduledFor, forceSlotInstant = null, extraDose = false)
        return when (binding(slot = scheduledFor, takenAt = takenAt)) {
            Binding.scheduledFor -> SingleRouteFields(scheduledFor = scheduledFor, forceSlotInstant = null, extraDose = false)
            Binding.pinned -> SingleRouteFields(scheduledFor = null, forceSlotInstant = scheduledFor, extraDose = false)
            Binding.extraDose -> SingleRouteFields(scheduledFor = null, forceSlotInstant = null, extraDose = true)
        }
    }
}

/** How a dose taken with one tap goes out when its slot lies ahead. */
enum class BulkAheadSlotPolicy {
    /** As before 1.49.0: always `scheduledFor`. The way back, and for entries queued by an older build. */
    scheduledForAsSent,

    /** By [DoseTakeRule]. */
    takeRule,
    ;

    sealed interface Route {
        /** The bulk route, with the pin the entry carries. */
        data class Bulk(val pin: Instant?) : Route

        /** Only the single route can say "extra dose". */
        data object SingleRouteExtraDose : Route
    }

    /** A pin the caller chose stands, but for [DoseTakeRule.isOnTheMinute]. */
    fun route(slot: Instant, takenAt: Instant, callerPin: Instant?): Route {
        if (callerPin != null) return Route.Bulk(pin = callerPin.takeUnless { DoseTakeRule.isOnTheMinute(slot, takenAt) })
        if (this != takeRule) return Route.Bulk(pin = null)
        return when (DoseTakeRule.binding(slot = slot, takenAt = takenAt)) {
            DoseTakeRule.Binding.scheduledFor -> Route.Bulk(pin = null)
            DoseTakeRule.Binding.pinned -> Route.Bulk(pin = slot)
            DoseTakeRule.Binding.extraDose -> Route.SingleRouteExtraDose
        }
    }

    companion object {
        /** The one place to switch. */
        val current: BulkAheadSlotPolicy = takeRule
    }
}

/** A dose this device recorded. The server tells the recording device nothing, so its own surfaces learn it here. */
object OwnDoseWrite {
    data class Dose(
        val medicationId: String,
        /** Every moment that names the dose: the answered slot, the pin, the planned time. None for an extra take: the planned one is still open. */
        val slots: List<Instant>,
        /** False for a skip. */
        val taken: Boolean,
    )

    /** Set by the app. Called on the main thread. */
    @Volatile
    var onRecorded: (suspend (Dose) -> Unit)? = null

    /**
     * A dose announced as recorded was given up by the outbox: it was never
     * saved and is open again. The second says which take stands there as before
     * when the write was to change that one into a skip.
     */
    @Volatile
    var onGivenUp: (suspend (Dose, MedicationAlreadyTaken?) -> Unit)? = null

    /** A corrected time or a released pin that had waited has landed: the row, what it says now, and the dose it was on. */
    @Volatile
    var onEdited: (suspend (String, MedicationIntake, Instant?) -> Unit)? = null

    /** Null for a skip without a slot: it changes nothing. */
    fun dose(medicationId: String, sent: Instant?, pin: Instant?, answered: IntakeAnsweredSlot, skipped: Boolean): Dose? {
        val slots = if (answered == IntakeAnsweredSlot.NoSlot) emptyList() else listOfNotNull(answered.resolved(sent = null), pin, sent).distinct()
        if (slots.isEmpty() && skipped) return null
        return Dose(medicationId = medicationId, slots = slots, taken = !skipped)
    }

    suspend fun announce(dose: Dose?) {
        if (dose != null) onRecorded?.invoke(dose)
    }
}
