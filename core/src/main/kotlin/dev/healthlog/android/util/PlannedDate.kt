package dev.healthlog.android.util

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * The time of a planned dose in the night a clock time comes twice. Since 1.51
 * the server means the first 02:30, as [Calendar.dateBySettingTime] does. An
 * older one names the second in Berlin and Sydney. Read as it stands, that
 * would be one more dose beside the one this phone rings for.
 */
object PlannedTime {
    const val firstOfTwoMinimumServerVersion = "1.51.0"

    /** What a server names, as the app means it. A moment with seconds is one somebody took a dose at and stays. */
    fun read(at: Instant, zone: ZoneId = ProfileDay.timeZone): Instant =
        if (isPlanned(at)) at.atZone(zone).withEarlierOffsetAtOverlap().toInstant() else at

    /** The way back: [at] as a server before 1.51 names it. That one took the time for UTC and corrected twice by the offset. */
    fun asBefore151(at: Instant, zone: ZoneId): Instant {
        if (!isPlanned(at) || !comesTwice(at, zone)) return at
        val asUtc = at.atZone(zone).toLocalDateTime().toInstant(ZoneOffset.UTC)
        var guess = asUtc
        repeat(2) { guess = asUtc.minusSeconds(zone.rules.getOffset(guess).totalSeconds.toLong()) }
        return guess
    }

    fun comesTwice(at: Instant, zone: ZoneId = ProfileDay.timeZone): Boolean =
        zone.rules.getValidOffsets(at.atZone(zone).toLocalDateTime()).size > 1

    private fun isPlanned(at: Instant): Boolean = at.nano == 0 && at.epochSecond % 60 == 0L
}

/** A slot in an answer of the server, see [PlannedTime.read]. */
typealias PlannedDate = @Serializable(with = PlannedDateSerializer::class) Instant

object PlannedDateSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.PlannedDate", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): Instant = PlannedTime.read(WireDateSerializer.deserialize(decoder))
    override fun serialize(encoder: Encoder, value: Instant) = WireDateSerializer.serialize(encoder, value)
}
