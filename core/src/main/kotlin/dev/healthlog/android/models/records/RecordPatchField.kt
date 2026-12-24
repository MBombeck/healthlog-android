package dev.healthlog.android.models.records

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

/** A field of a PATCH: leave the key out, send null to clear it, or send a value. */
sealed interface RecordPatchField<out Value> {
    data object Unchanged : RecordPatchField<Nothing>

    data object Clear : RecordPatchField<Nothing>

    data class Set<out Value>(val newValue: Value) : RecordPatchField<Value>

    val isSet: Boolean
        get() = this is Set

    /** Null for both of the others. */
    val value: Value?
        get() = when (this) {
            is Set -> newValue
            is Unchanged, is Clear -> null
        }

    companion object {
        inline fun <reified Value : Any> decode(from: KeyedDecodingContainer, forKey: String): RecordPatchField<Value> {
            if (!from.contains(forKey)) return Unchanged
            if (from.decodeNil(forKey)) return Clear
            return Set(from.decode<Value>(forKey))
        }
    }
}

inline fun <reified Value : Any> RecordPatchField<Value>.encode(into: KeyedEncodingContainer, forKey: String) = when (this) {
    is RecordPatchField.Unchanged -> Unit
    is RecordPatchField.Clear -> into.encodeNil(forKey)
    is RecordPatchField.Set -> into.encode(newValue, forKey)
}

/** The same for a date, in the form of the wire. */
fun RecordPatchField<Instant>.encodeDate(into: KeyedEncodingContainer, forKey: String) = when (this) {
    is RecordPatchField.Unchanged -> Unit
    is RecordPatchField.Clear -> into.encodeNil(forKey)
    is RecordPatchField.Set -> into.encodeDate(newValue, forKey)
}

/** The same for a word of a list. */
fun RecordPatchField<RawRepresentable>.encodeRaw(into: KeyedEncodingContainer, forKey: String) = when (this) {
    is RecordPatchField.Unchanged -> Unit
    is RecordPatchField.Clear -> into.encodeNil(forKey)
    is RecordPatchField.Set -> into.encode(newValue.rawValue, forKey)
}

/** The answer of a delete. An empty one reads as "not said". */
@Serializable(with = DeleteRecordResult.Serializer::class)
data class DeleteRecordResult(val deleted: Boolean) {
    internal object Serializer : HandWrittenCodable<DeleteRecordResult>("DeleteRecordResult") {
        override fun init(c: KeyedDecodingContainer) =
            DeleteRecordResult(deleted = tryOrNull { c.decodeIfPresent<Boolean>("deleted") } ?: false)
    }
}

/** What a record shows once this patch has reached the server. */
fun <Value : Any> RecordPatchField<Value>.over(current: Value?): Value? = when (this) {
    is RecordPatchField.Unchanged -> current
    is RecordPatchField.Clear -> null
    is RecordPatchField.Set -> newValue
}
