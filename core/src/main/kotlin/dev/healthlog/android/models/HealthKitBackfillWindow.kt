package dev.healthlog.android.models

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.RawRepresentable
import java.time.Instant
import java.time.ZoneId

/** How far back the first import reads. Chosen once in the setup; new values always come live. */
enum class HealthKitBackfillWindow(override val rawValue: String) : RawRepresentable {
    sevenDays("sevenDays"),
    thirtyDays("thirtyDays"),
    ninetyDays("ninetyDays"),
    oneYear("oneYear"),
    allTime("allTime"),
    ;

    /** The earliest moment to read. Whole days of the phone's own calendar, also over a change of the clocks. */
    fun lowerBound(now: Instant = HLClock.now(), zone: ZoneId = HLClock.zone()): Instant {
        val today = now.atZone(zone)
        return when (this) {
            sevenDays -> today.minusDays(7).toInstant()
            thirtyDays -> today.minusDays(30).toInstant()
            ninetyDays -> today.minusDays(90).toInstant()
            oneYear -> today.minusYears(1).toInstant()
            allTime -> distantPast
        }
    }

    companion object {
        val default: HealthKitBackfillWindow = allTime

        /** The order of the choice on the page. */
        val pickerOrder: List<HealthKitBackfillWindow> = listOf(sevenDays, thirtyDays, ninetyDays, oneYear, allTime)

        /** Swift: `Date.distantPast`. */
        val distantPast: Instant = Instant.parse("0001-01-01T00:00:00Z")
    }
}
