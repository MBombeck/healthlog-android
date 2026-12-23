package dev.healthlog.android.models

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.fromRawValue
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

// One new word used to take the whole day with it, and a stored one was read
// as a dose taken. It is neither: the row stays, nothing is counted.

internal object IntakeStatusSerializer : KSerializer<IntakeStatus> {
    override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.IntakeStatus", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): IntakeStatus = IntakeStatus.of(stored = decoder.decodeString(), origin = "wire")
    override fun serialize(encoder: Encoder, value: IntakeStatus) = encoder.encodeString(value.rawValue)
}

/** Swift: `init(stored:origin:)`. */
fun IntakeStatus.Companion.of(stored: String, origin: String = "stored"): IntakeStatus {
    IntakeStatus.entries.fromRawValue(stored)?.takeIf { it != IntakeStatus.unknown }?.let { return it }
    UnknownIntakeStatusLog.noteFirstSighting(of = stored, origin = origin)
    return IntakeStatus.unknown
}

/** The one rule for "this dose was taken". */
val IntakeStatus.countsAsTaken: Boolean
    get() = this == IntakeStatus.taken

/** Once per word and process. The word is a name, never a reading. */
internal object UnknownIntakeStatusLog {
    private val seen = ConcurrentHashMap.newKeySet<String>()

    fun noteFirstSighting(of: String, origin: String) {
        if (!seen.add("$origin:$of")) return
        HLLog.api.warning("Unknown medication intake status $of: row kept, counted as neither taken nor skipped")
    }
}
