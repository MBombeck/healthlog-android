package dev.healthlog.android.models

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.serialization.Serializable

/** The connection to Dawarich and the days it has. */
@Serializable(with = DawarichStatus.Serializer::class)
data class DawarichStatus(
    val connected: Boolean,
    /** `YYYY-MM-DD`, null when no day is stored. */
    val oldestDay: String? = null,
    val latestDay: String? = null,
) {
    internal object Serializer : HandWrittenCodable<DawarichStatus>("DawarichStatus") {
        override fun init(c: KeyedDecodingContainer) = DawarichStatus(
            connected = c.lenient<Boolean>("connected") ?: false,
            oldestDay = MovementDay.validKey(c.lenient<String>("oldestDay")),
            latestDay = MovementDay.validKey(c.lenient<String>("latestDay")),
        )
    }
}

/** Where a day went. What the server does not know is null. */
@Serializable(with = DayMovement.Serializer::class)
data class DayMovement(val distance: Distance?, val placesVisited: Int?, val awayFromHomeMinutes: Int?, val travel: Travel?) {
    /** The unit is the server's, `km` or `mi`. */
    data class Distance(val unit: String, val total: Double?, val driving: Double?, val train: Double?)

    data class Travel(
        val isTravelDay: Boolean,
        /** Two letters, null when the server does not know the country. */
        val countryCode: String?,
    )

    /** Whether there is anything to show for the day. */
    val hasValues: Boolean
        get() = distance?.total != null || distance?.driving != null || distance?.train != null ||
            placesVisited != null || awayFromHomeMinutes != null || travel?.isTravelDay == true

    internal object Serializer : HandWrittenCodable<DayMovement>("DayMovement") {
        override fun init(c: KeyedDecodingContainer): DayMovement {
            val d = c.lenientContainer("distance")
            // Without its unit a number says nothing.
            val unit = d?.lenient<String>("unit")?.ifEmpty { null }
            val t = c.lenientContainer("travel")
            val isTravelDay = t?.lenient<Boolean>("isTravelDay")
            return DayMovement(
                distance = if (d == null || unit == null) null else Distance(unit, d.lenient<Double>("total"), d.lenient<Double>("driving"), d.lenient<Double>("train")),
                placesVisited = c.lenient<Int>("placesVisited"),
                awayFromHomeMinutes = c.lenient<Int>("awayFromHomeMinutes"),
                travel = if (t == null || isTravelDay == null) null else Travel(isTravelDay, t.lenient<String>("countryCode")?.ifEmpty { null }),
            )
        }
    }
}

/** What this app reads of `GET /api/day/{date}`. */
@Serializable(with = DayMovementPayload.Serializer::class)
data class DayMovementPayload(
    val movement: DayMovement?,
    /** Whether the server named the block at all. Named and null is a day without movement. */
    val blockPresent: Boolean = true,
    val weather: DayWeather? = null,
) {
    internal object Serializer : HandWrittenCodable<DayMovementPayload>("DayMovementPayload") {
        override fun init(c: KeyedDecodingContainer) = DayMovementPayload(
            movement = c.lenient<DayMovement>("movement"),
            blockPresent = c.contains("movement"),
            weather = c.lenient<DayWeather>("weather"),
        )
    }
}

/** This server has no movement. */
class MovementBlockAbsent : Exception()

/** Counts in days. A day is its key, `YYYY-MM-DD`. */
object MovementDay {
    private val key = Regex("\\d{4}-\\d{2}-\\d{2}")

    private fun day(raw: String): LocalDate? = if (key.matches(raw)) tryOrNull { LocalDate.parse(raw) } else null

    /** Its midnight in UTC, null for what is no day. */
    fun date(key: String): Instant? = day(key)?.atStartOfDay(ZoneOffset.UTC)?.toInstant()

    internal fun validKey(key: String?): String? = key?.takeIf { day(it) != null }

    fun shift(key: String, by: Int): String? = day(key)?.plusDays(by.toLong())?.toString()

    /** Where the person is now. */
    fun today(now: Instant = HLClock.now(), timeZone: ZoneId = HLClock.zone()): String = now.atZone(timeZone).toLocalDate().toString()
}
