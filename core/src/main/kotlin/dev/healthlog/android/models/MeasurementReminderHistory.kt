package dev.healthlog.android.models

import dev.healthlog.android.util.WireDate
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** `GET /api/measurement-reminders/{id}/history`, the newest first. It begins with 1.37.20: an empty one is an answer and no failure. */
@Serializable
data class MeasurementReminderHistoryPage(val events: List<MeasurementReminderEvent>, val meta: Meta) {
    @Serializable
    data class Meta(val total: Int, val limit: Int, val offset: Int)

    companion object {
        const val defaultLimit = 50
        val limitRange: IntRange = 1..100
        const val minimumOffset = 0
    }
}

@Serializable
data class MeasurementReminderEvent(
    val id: String,
    val kind: MeasurementReminderEventKind,
    val occurredAt: WireDate,
    /** Against the day that was due then. The server's word. */
    val onTime: Boolean,
    val source: MeasurementReminderEventSource,
    val createdAt: WireDate,
)

/** A word this app does not know is kept, and the row with it. */
@Serializable(with = MeasurementReminderEventKind.Serializer::class)
sealed interface MeasurementReminderEventKind {
    val wireValue: String

    data object Satisfied : MeasurementReminderEventKind {
        override val wireValue = "SATISFIED"
    }

    data object Skipped : MeasurementReminderEventKind {
        override val wireValue = "SKIPPED"
    }

    data class Unknown(override val wireValue: String) : MeasurementReminderEventKind

    object Serializer : WireWordSerializer<MeasurementReminderEventKind>("MeasurementReminderEventKind", { it.wireValue }, { of(it) })

    companion object {
        fun of(wire: String): MeasurementReminderEventKind = listOf(Satisfied, Skipped).firstOrNull { it.wireValue == wire } ?: Unknown(wire)
    }
}

/** What settled it. */
@Serializable(with = MeasurementReminderEventSource.Serializer::class)
sealed interface MeasurementReminderEventSource {
    val wireValue: String

    enum class Known(override val wireValue: String) : MeasurementReminderEventSource {
        /** The person said so. */
        manual("manual"),

        /** A reading that matched. */
        autoMeasurement("auto_measurement"),
        autoLab("auto_lab"),
        telegram("telegram"),
        vaccination("vaccination"),
        encounter("encounter"),
        skip("skip"),
    }

    data class Unknown(override val wireValue: String) : MeasurementReminderEventSource

    object Serializer : WireWordSerializer<MeasurementReminderEventSource>("MeasurementReminderEventSource", { it.wireValue }, { of(it) })

    companion object {
        fun of(wire: String): MeasurementReminderEventSource = Known.entries.firstOrNull { it.wireValue == wire } ?: Unknown(wire)
    }
}

/** A word of the server that is written back as it came. */
abstract class WireWordSerializer<T>(name: String, private val word: (T) -> String, private val read: (String) -> T) : KSerializer<T> {
    override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.$name", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): T = read(decoder.decodeString())
    override fun serialize(encoder: Encoder, value: T) = encoder.encodeString(word(value))
}
