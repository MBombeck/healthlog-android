package dev.healthlog.android.repositories

import dev.healthlog.android.models.MedicationDoseHistoryEnvelope
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.PlannedTime
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/** Whether the server has the route. Unknown means no. */
object ResolvedSlotsRoute {
    const val featureKey = "medication.resolved-slots"
    internal const val defaultsKey = "hl.server.resolvedSlotsRoute"

    fun record(features: List<String>, defaults: UserDefaults = UserDefaults.standard) = defaults.set(featureKey in features, forKey = defaultsKey)
    fun forget(defaults: UserDefaults = UserDefaults.standard) = defaults.removeObject(forKey = defaultsKey)
    fun isOpen(defaults: UserDefaults = UserDefaults.standard): Boolean = defaults.bool(forKey = defaultsKey)
}

/** Every planned dose of some days with what became of it, for all medications in one answer. */
@Serializable(with = ResolvedSlotsWindow.Serializer::class)
data class ResolvedSlotsWindow(val medications: List<MedicationSlots>) {
    @Serializable(with = SlotSerializer::class)
    data class Slot(
        /** Goes out again as `scheduledFor` or `forceSlotInstant`. */
        val slotInstant: Instant,
        /** `upcoming`, `due`, `overdue`, `taken`, `skipped`, `missed`, or a word that decides nothing. */
        val state: String,
        val takenAt: Instant? = null,
        val takenVia: String? = null,
        val intakeId: String? = null,
        /** The person put the dose on this slot. */
        val pinned: Boolean = false,
    ) {
        val isResolved: Boolean
            get() = state.lowercase() in setOf("taken", "skipped")
    }

    @Serializable(with = MedicationSlotsSerializer::class)
    data class MedicationSlots(val medicationId: String, val slots: List<Slot>)

    /** Empty for a medication the answer does not list. */
    fun resolvedSlots(of: String): List<Instant> =
        medications.filter { it.medicationId == of }.flatMap { it.slots }.filter { it.isResolved }.map { it.slotInstant }

    internal object SlotSerializer : HandWrittenCodable<Slot>("ResolvedSlotsWindow.Slot") {
        override fun init(c: KeyedDecodingContainer) = Slot(
            slotInstant = PlannedTime.read(c.decodeDate("slotInstant")),
            state = tryOrNull { c.decode<String>("state") }.orEmpty(),
            takenAt = tryOrNull { c.decodeDateIfPresent("takenAt") },
            takenVia = tryOrNull { c.decodeIfPresent<String>("takenVia") },
            intakeId = tryOrNull { c.decodeIfPresent<String>("intakeId") },
            pinned = tryOrNull { c.decodeIfPresent<Boolean>("pinned") } == true,
        )
    }

    /** A slot that cannot be read costs that slot and not the medication. */
    internal object MedicationSlotsSerializer : HandWrittenCodable<MedicationSlots>("ResolvedSlotsWindow.MedicationSlots") {
        override fun init(c: KeyedDecodingContainer) = MedicationSlots(
            medicationId = c.decode<String>("medicationId"),
            slots = tryOrNull { c.decodeLossyArray<Slot>("slots") }.orEmpty(),
        )
    }

    internal object Serializer : HandWrittenCodable<ResolvedSlotsWindow>("ResolvedSlotsWindow") {
        override fun init(c: KeyedDecodingContainer): ResolvedSlotsWindow {
            // Without the list the answer is none.
            if (!c.contains("medications") || c.decodeNil("medications")) throw SerializationException("No medications")
            return ResolvedSlotsWindow(c.decodeLossyArray<MedicationSlots>("medications"))
        }
    }
}

/** From two days ago to eight days ahead, the server's own window. Ten days from [from] on where it is named. */
suspend fun MedicationsRepository.resolvedSlots(from: Instant? = null): ResolvedSlotsWindow =
    api.send(APIRequest.get<ResolvedSlotsWindow>("/api/medications/resolved-slots", query = listOfNotNull(from?.let { "from" to iso8601(it) })))

/**
 * The planned doses of the next eight days that nobody has answered. The window above lacks the dose of a plan counted
 * from the last one until it is answered; beside another plan the history of the medication lists it.
 */
suspend fun MedicationsRepository.openSlotsAhead(medicationID: String, now: Instant): List<Instant> = api.send(
    APIRequest.get<MedicationDoseHistoryEnvelope>(
        "/api/medications/$medicationID/dose-history", query = listOf("from" to iso8601(now), "to" to iso8601(now.addingTimeInterval(8.0 * 24 * 60 * 60))),
    ),
).rows.filter { !it.isAdHoc && it.intake == null }.map { it.at }

// omitted: Tolerant: `decodeLossyArray` does it
// omitted: value: `decodeLossyArray` does it
