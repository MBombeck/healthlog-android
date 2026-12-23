package dev.healthlog.android.models

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

// A type or a source the server adds after this app keeps its row: it is shown,
// and nothing is computed from it. It used to vanish without a word.

/** Every word becomes a case, [unknown] never goes out. */
internal abstract class KeptWireEnum<T>(name: String, private val cases: List<T>, private val unknown: T, private val kind: String) :
    KSerializer<T> where T : Enum<T>, T : RawRepresentable {
    override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.$name", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): T {
        val raw = decoder.decodeString()
        cases.fromRawValue(raw)?.takeIf { it != unknown }?.let { return it }
        UnknownMeasurementTypeLog.noteFirstSighting(of = raw, kind = kind)
        return unknown
    }

    override fun serialize(encoder: Encoder, value: T) {
        if (value == unknown) throw SerializationException("${descriptor.serialName}.unknown is only read and must never be sent.")
        encoder.encodeString(value.rawValue)
    }
}

internal object ServerMeasurementTypeSerializer : KeptWireEnum<ServerMeasurementType>(
    "ServerMeasurementType", ServerMeasurementType.entries, ServerMeasurementType.unknown, kind = "type",
)

internal object ServerMeasurementSourceSerializer : KeptWireEnum<ServerMeasurementSource>(
    "ServerMeasurementSource", ServerMeasurementSource.entries, ServerMeasurementSource.unknown, kind = "source",
)

/** Every type the server can send. */
val ServerMeasurementType.Companion.serverCases: List<ServerMeasurementType>
    get() = ServerMeasurementType.entries.filter { it != ServerMeasurementType.unknown }

/** Every source the server can send. */
val ServerMeasurementSource.Companion.serverCases: List<ServerMeasurementSource>
    get() = ServerMeasurementSource.entries.filter { it != ServerMeasurementSource.unknown }

/** Once per word and process: the name of an enum case, never a reading. */
internal object UnknownMeasurementTypeLog {
    private val seen = ConcurrentHashMap.newKeySet<String>()

    fun noteFirstSighting(of: String, kind: String = "type") {
        if (!seen.add("$kind:$of")) return
        HLLog.api.warning("Unknown measurement wire value $of: row kept, nothing computed from it")
    }
}
