package dev.healthlog.android.porting

import dev.healthlog.android.models.TolerantServerEnum
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

// region tolerant-enum
@Serializable(with = LabRangeStatus.Serializer::class)
enum class LabRangeStatus(override val rawValue: String) : RawRepresentable {
    inRange("in-range"),
    below("below"),
    above("above"),
    unknown("unknown"),
    ;

    object Serializer : TolerantServerEnum<LabRangeStatus>(LabRangeStatus.entries, unknownFallback = unknown)
}
// endregion

// region hand-written
/** Missing key, explicit null and a date are three different answers. */
sealed interface IntakeAnsweredSlot {
    data object Unstated : IntakeAnsweredSlot
    data object NoSlot : IntakeAnsweredSlot
    data class Slot(val instant: Instant) : IntakeAnsweredSlot

    companion object {
        fun decode(c: KeyedDecodingContainer, forKey: String): IntakeAnsweredSlot {
            if (!c.contains(forKey)) return Unstated
            if (c.decodeNil(forKey)) return NoSlot
            return tryOrNull { c.decodeDate(forKey) }?.let(::Slot) ?: Unstated
        }
    }
}

@Serializable(with = MedicationIntakeWireDTO.Serializer::class)
data class MedicationIntakeWireDTO(
    val id: String,
    val scheduledFor: WireDate,
    val takenAt: WireDate? = null,
    val skipped: Boolean = false,
    val syncVersion: Int? = null,
    val alreadyTaken: Boolean = false,
    val slot: IntakeAnsweredSlot = IntakeAnsweredSlot.Unstated,
) {
    internal object Serializer : HandWrittenCodable<MedicationIntakeWireDTO>("MedicationIntakeWireDTO") {
        override fun init(c: KeyedDecodingContainer) = MedicationIntakeWireDTO(
            id = c.decode<String>("id"),
            scheduledFor = c.decodeDate("scheduledFor"),
            takenAt = c.decodeDateIfPresent("takenAt"),
            skipped = c.decodeIfPresent<Boolean>("skipped") ?: false,
            syncVersion = tryOrNull { c.decodeIfPresent<Int>("syncVersion") },
            alreadyTaken = tryOrNull { c.decodeIfPresent<Boolean>("alreadyTaken") } == true,
            slot = IntakeAnsweredSlot.decode(c, "slotInstant"),
        )

        override fun encode(value: MedicationIntakeWireDTO, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encodeDate(value.scheduledFor, "scheduledFor")
            value.takenAt?.let { c.encodeDate(it, "takenAt") }
            c.encode(value.skipped, "skipped")
            c.encodeIfPresent(value.syncVersion, "syncVersion")
            if (value.alreadyTaken) c.encode(true, "alreadyTaken")
            when (value.slot) {
                is IntakeAnsweredSlot.Unstated -> Unit
                is IntakeAnsweredSlot.NoSlot -> c.encodeNil("slotInstant")
                is IntakeAnsweredSlot.Slot -> c.encodeDate(value.slot.instant, "slotInstant")
            }
        }
    }
}
// endregion
