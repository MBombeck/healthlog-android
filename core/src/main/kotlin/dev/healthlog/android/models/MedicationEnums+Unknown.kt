package dev.healthlog.android.models

import dev.healthlog.android.util.fromRawValue
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** Every tag the server can send. */
val ScheduleType.Companion.serverCases: List<ScheduleType>
    get() = listOf(ScheduleType.scheduled, ScheduleType.prn, ScheduleType.cyclic)

/** A tag it does not know becomes [ScheduleType.unknown] instead of a claim to be a calendar row. */
internal object ScheduleTypeSerializer : KSerializer<ScheduleType> {
    override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.ScheduleType", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): ScheduleType {
        val raw = decoder.decodeString()
        ScheduleType.entries.fromRawValue(raw)?.takeIf { it != ScheduleType.unknown }?.let { return it }
        UnknownServerEnumLog.noteFirstSighting(
            of = raw, vocabulary = "schedule type", consequence = "row kept, dispatched on the fields it carries",
        )
        return ScheduleType.unknown
    }

    override fun serialize(encoder: Encoder, value: ScheduleType) {
        if (value == ScheduleType.unknown) throw SerializationException("ScheduleType.unknown is only read and must never be sent.")
        encoder.encodeString(value.rawValue)
    }
}
