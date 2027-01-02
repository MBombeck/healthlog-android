package dev.healthlog.android.models

import dev.healthlog.android.util.PlannedDate
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.TolerantWireDateSerializer
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.swiftDescription
import java.time.Instant
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** The answer of `GET /api/medications/{id}/dose-history`. */
@Serializable
data class MedicationDoseHistoryEnvelope(
    val from: WireDate,
    val to: WireDate,
    val family: String? = null,
    val hasExpectedSlots: Boolean? = null,
    val rows: List<MedicationDoseHistoryRow>,
    /** Slots from before the medication was entered that no dose answers. None unless asked for. They never count as missed. */
    val earlierSlots: List<EarlierSlot> = emptyList(),
    /** What a take in this window can still answer, of whatever day. Some stand in [rows] too. Null on a server that does not say it. */
    val openDoses: List<EarlierSlot>? = null,
) {
    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    data class EarlierSlot(
        val at: PlannedDate,
        val timeOfDay: String? = null,
        @Serializable(with = TolerantWireDateSerializer::class) val missedAfter: Instant? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val slotDose: SlotDoseAnswer = SlotDoseAnswer.unsaid,
    )

    /** Every slot a dose entered by hand may be for. */
    val slotsToEnter: List<MedicationDoseHistoryRow>
        get() = rows + earlierSlots.map {
            MedicationDoseHistoryRow(
                kind = "slot", at = it.at, timeOfDay = it.timeOfDay, statusRaw = MedicationDoseHistoryStatus.missed.rawValue, missedAfter = it.missedAfter,
                slotDose = it.slotDose,
            )
        }
}

enum class MedicationDoseHistoryStatus(override val rawValue: String) : RawRepresentable {
    takenOnTime("taken_on_time"),
    takenLate("taken_late"),
    skipped("skipped"),
    missed("missed"),
    upcoming("upcoming"),
    adHoc("ad_hoc"),
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class MedicationDoseHistoryRow(
    val kind: String,
    val at: PlannedDate,
    val timeOfDay: String? = null,
    @SerialName("status") val statusRaw: String,
    val pinned: Boolean? = null,
    val nearestSlot: NearestSlot? = null,
    val intake: Intake? = null,
    @SerialName("state") val stateRaw: String? = null,
    val takenLate: Boolean? = null,
    /** The last moment the dose counts. Null on a server that does not say it for the history; one that cannot be read is none. */
    @Serializable(with = TolerantWireDateSerializer::class) val missedAfter: Instant? = null,
    /** How much it is, as long as it can be recorded. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val slotDose: SlotDoseAnswer = SlotDoseAnswer.unsaid,
    /** Entered here and not sent yet, see `withWaitingDoses`. */
    @Transient val waits: Boolean = false,
) {
    /** The intake's id when there is one, otherwise the slot. Two rows must never share it. */
    val id: String
        get() = intake?.id ?: "slot-${(at.toEpochMilli() / 1000.0).swiftDescription()}-${timeOfDay ?: ""}"

    /**
     * Null for a status this app does not know; the row stays. An entry on no slot without a time taken is a skipped
     * or missed dose. An older server calls it `ad_hoc` like an extra dose.
     */
    val status: MedicationDoseHistoryStatus?
        get() {
            val said = MedicationDoseHistoryStatus.entries.fromRawValue(statusRaw)
            val entry = intake
            return when {
                said != MedicationDoseHistoryStatus.adHoc || entry == null || entry.takenAt != null -> said
                entry.skipped -> MedicationDoseHistoryStatus.skipped
                else -> MedicationDoseHistoryStatus.missed
            }
        }

    val isAdHoc: Boolean
        get() = kind == "ad_hoc"

    @Serializable
    data class NearestSlot(val at: PlannedDate, val timeOfDay: String, val filled: Boolean)

    @Serializable
    data class Intake(
        val id: String? = null,
        val scheduledFor: PlannedDate,
        val takenAt: WireDate? = null,
        val skipped: Boolean,
        val autoMissed: Boolean? = null,
        val doseTaken: String? = null,
        val source: String? = null,
        val autoRecorded: Boolean? = null,
    )

    val provenance: DoseIntakeProvenance?
        get() = DoseIntakeProvenance.entries.fromRawValue(intake?.source)
}

enum class DoseIntakeProvenance(override val rawValue: String) : RawRepresentable {
    web("WEB"),
    api("API"),
    reminder("REMINDER"),
    `import`("IMPORT"),
    appleHealth("APPLE_HEALTH");

    /** A key of the string catalogue. */
    val labelResource: String
        get() = when (this) {
            web -> "med.ledger.provenance.web"
            api -> "med.ledger.provenance.api"
            reminder -> "med.ledger.provenance.reminder"
            `import` -> "med.ledger.provenance.import"
            appleHealth -> "med.ledger.provenance.apple_health"
        }

    /** A name of the symbol table. */
    val systemImage: String
        get() = when (this) {
            web -> "globe"
            api -> "chevron.left.forwardslash.chevron.right"
            reminder -> "bell"
            `import` -> "square.and.arrow.down"
            appleHealth -> "heart"
        }
}
