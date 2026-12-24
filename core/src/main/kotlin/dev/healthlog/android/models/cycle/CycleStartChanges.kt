package dev.healthlog.android.models.cycle

import dev.healthlog.android.models.APIEnvelope
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import java.time.ZoneOffset
import java.util.Locale
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** The start of a cycle the server folded into another one, or gave back. */
@Serializable
data class CycleRestoredStart(val cycleId: String, val startDate: String) {
    companion object {
        /** A row without both fields is left out. */
        internal fun decodeList(from: KeyedDecodingContainer, forKey: String): List<CycleRestoredStart> =
            tryOrNull { from.decodeLossyArray<CycleRestoredStart>(forKey) }.orEmpty()
    }
}

/** What a noted start did beside being noted. */
@Serializable(with = CyclePeriodOutcome.Serializer::class)
data class CyclePeriodOutcome(val absorbed: CycleRestoredStart? = null, val startDate: String? = null) {
    /** Any other answer than an object says that nothing else happened. */
    internal object Serializer : LenientAnswer<CyclePeriodOutcome>("CyclePeriodOutcome", CyclePeriodOutcome()) {
        override fun init(c: KeyedDecodingContainer) = CyclePeriodOutcome(
            absorbed = tryOrNull { c.decodeIfPresent<CycleRestoredStart>("absorbed") },
            startDate = tryOrNull { c.nestedContainer("cycle").decodeIfPresent<String>("startDate") },
        )
    }
}

/** An edited day, and the starts that came back with it. */
@Serializable(with = CycleDayLogPatchResult.Serializer::class)
data class CycleDayLogPatchResult(val dayLog: CycleDayLogDTO, val restored: List<CycleRestoredStart> = emptyList()) {
    internal object Serializer : HandWrittenCodable<CycleDayLogPatchResult>("CycleDayLogPatchResult") {
        override fun init(c: KeyedDecodingContainer) =
            CycleDayLogPatchResult(dayLog = CycleDayLogDTO.Serializer.init(c), restored = CycleRestoredStart.decodeList(from = c, forKey = "restored"))
    }
}

/** What a delete changed. */
@Serializable(with = CycleDeleteOutcome.Serializer::class)
data class CycleDeleteOutcome(val removedCycleId: String?, val restored: List<CycleRestoredStart>) {
    internal object Serializer : LenientAnswer<CycleDeleteOutcome>("CycleDeleteOutcome", unchanged) {
        override fun init(c: KeyedDecodingContainer) = CycleDeleteOutcome(
            removedCycleId = tryOrNull { c.decodeIfPresent<String>("removedCycleId") },
            restored = CycleRestoredStart.decodeList(from = c, forKey = "restored"),
        )
    }

    companion object {
        val unchanged = CycleDeleteOutcome(removedCycleId = null, restored = emptyList())

        /** An older server answers with nothing at all. */
        fun decode(data: ByteArray): CycleDeleteOutcome {
            if (data.isEmpty()) return unchanged
            return tryOrNull { hlJson.decodeFromString(APIEnvelope.Serializer(serializer()), data.decodeToString()) }?.data ?: unchanged
        }
    }
}

/** Reads an object field by field and everything else as [nothing]. */
internal abstract class LenientAnswer<T : Any>(name: String, private val nothing: T) : KSerializer<T> {
    override val descriptor = kotlinx.serialization.descriptors.buildClassSerialDescriptor(name)
    protected abstract fun init(c: KeyedDecodingContainer): T

    override fun deserialize(decoder: Decoder): T {
        val input = decoder as JsonDecoder
        val element: JsonElement = input.decodeJsonElement()
        return if (element is JsonObject) init(KeyedDecodingContainer(element, input.json)) else nothing
    }

    override fun serialize(encoder: Encoder, value: T): Unit = throw kotlinx.serialization.SerializationException("${descriptor.serialName} is only read")
}

/** One sentence about starts the server merged or gave back. */
data class CycleStartNotice(val kind: Kind) {
    sealed interface Kind {
        data class Merged(val absorbed: String, val into: String) : Kind

        /** The oldest first. */
        data class Restored(val dates: List<String>) : Kind
    }

    val id: String
        get() = when (kind) {
            is Kind.Merged -> "merged.${kind.absorbed}.${kind.into}"
            is Kind.Restored -> "restored.${kind.dates.joinToString(".")}"
        }

    /** "Dein Beginn am 17. Sept. wurde mit dem 14. Sept. zusammengelegt." */
    fun sentence(locale: Locale = Locale.getDefault()): String = when (kind) {
        is Kind.Merged -> localized("cycle.startNotice.merged %@ %@", dayLabel(kind.absorbed, locale), dayLabel(kind.into, locale))
        is Kind.Restored -> {
            val days = kind.dates.map { dayLabel(it, locale) }
            if (days.size == 1) {
                localized("cycle.startNotice.restoredOne %@", days[0])
            } else {
                localized("cycle.startNotice.restoredMany %@", LocaleFormats.current.list(days, locale))
            }
        }
    }

    companion object {
        /** Null when nothing was folded in. */
        fun merged(outcome: CyclePeriodOutcome?, requestedDate: String): CycleStartNotice? =
            outcome?.absorbed?.let { CycleStartNotice(Kind.Merged(absorbed = it.startDate, into = outcome.startDate ?: requestedDate)) }

        /** Null for an empty list. */
        fun restored(starts: List<CycleRestoredStart>): CycleStartNotice? =
            starts.map { it.startDate }.distinct().sorted().takeIf { it.isNotEmpty() }?.let { CycleStartNotice(Kind.Restored(it)) }

        /** "17. Sept.", read in UTC, so no zone moves the day. */
        internal fun dayLabel(key: String, locale: Locale): String {
            val anchor = ProfileDay.anchor(forKey = key) ?: return key
            return LocaleFormats.current.date(anchor, "dMMM", locale, ZoneOffset.UTC)
        }
    }
}
