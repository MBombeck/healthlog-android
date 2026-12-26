package dev.healthlog.android.util

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * `JSONDecoder.hlDefault` and `JSONEncoder.hlDefault` in one: unknown keys are
 * ignored, a missing optional is null, and null optionals are left out when
 * writing, which is what Swift's synthesised Codable does.
 */
val hlJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

/** A date in a type that is decoded or encoded: `val takenAt: WireDate?`. */
typealias WireDate = @Serializable(with = WireDateSerializer::class) Instant

/** Reads ISO 8601 with or without a fraction and plain days; writes whole seconds, like `.iso8601`. */
object WireDateSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.Date", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): Instant {
        val raw = decoder.decodeString()
        return iso8601WithFractionalOrDayKey(raw)
            ?: throw SerializationException("Invalid date format: $raw. Expected ISO8601 or YYYY-MM-DD.")
    }

    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(iso8601(value))
}

/** An instant to the millisecond where it has parts of a second. Whole seconds look as [WireDateSerializer] writes them. */
object SlotDateSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.SlotDate", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): Instant = WireDateSerializer.deserialize(decoder)
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(text(value))
    fun text(value: Instant): String = if (value.nano == 0) iso8601(value) else value.truncatedTo(ChronoUnit.MILLIS).toString()
}

/** A moment the row can do without: anything but a readable one is null, and the row stays. */
@OptIn(ExperimentalSerializationApi::class)
object TolerantWireDateSerializer : KSerializer<Instant?> {
    override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.TolerantDate", PrimitiveKind.STRING).nullable

    override fun deserialize(decoder: Decoder): Instant? =
        ((decoder as? JsonDecoder)?.decodeJsonElement() as? JsonPrimitive)?.contentOrNull?.let(::iso8601WithFractional)

    override fun serialize(encoder: Encoder, value: Instant?) = if (value == null) encoder.encodeNull() else encoder.encodeString(iso8601(value))
}
/** `ISO8601DateFormatter.plain.string(from:)`. `Instant.toString()` would add the fraction. */
fun iso8601(date: Instant): String = date.truncatedTo(ChronoUnit.SECONDS).toString()

/** `ISO8601DateFormatter.fractional.string(from:)`: always with three digits. */
fun iso8601Fractional(date: Instant): String =
    "${iso8601(date).removeSuffix("Z")}.${(date.nano / 1_000_000).toString().padStart(3, '0')}Z"

fun iso8601WithFractionalOrDayKey(raw: String): Instant? = iso8601WithFractional(raw) ?: hlDayKey(raw)

/** Milliseconds is as fine as iOS reads. */
fun iso8601WithFractional(raw: String): Instant? = try {
    OffsetDateTime.parse(raw).toInstant().truncatedTo(ChronoUnit.MILLIS)
} catch (_: DateTimeException) {
    null
}

private val dayKey = Regex(" *(\\d{4})-(\\d{1,2})-(\\d{1,2}) *")

/**
 * A day key is midnight UTC, whatever zone the reader is in. As generous as
 * `DateFormatter`: spaces around it, single digits, and a 31st the month does
 * not have, which counts on into the next one.
 */
fun hlDayKey(raw: String): Instant? {
    val (year, month, day) = dayKey.matchEntire(raw)?.destructured ?: return null
    if (month.toInt() !in 1..12 || day.toInt() !in 1..31) return null
    return LocalDate.of(year.toInt(), month.toInt(), 1).plusDays(day.toLong() - 1).atStartOfDay(ZoneOffset.UTC).toInstant()
}

// omitted: plain, fractional: two formatter objects in Swift, one parser here
// omitted: hlDefault: is hlJson, for both directions
// omitted: fast: the formatters of iOS cost a tenth of a millisecond for every date; `java.time` reads one in a microsecond
// inlined: instantOrDayKey: `iso8601WithFractionalOrDayKey`
