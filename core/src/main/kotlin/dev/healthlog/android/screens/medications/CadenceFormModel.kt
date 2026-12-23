package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.Weekday
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.RawRepresentable
import java.time.Instant

/** The kinds the picker lists, in its order. "Once" is one of them, although the server keeps it on the medication. */
enum class CadenceKind(override val rawValue: String) : RawRepresentable {
    daily("daily"),
    weekdays("weekdays"),
    everyNWeeks("everyNWeeks"),
    monthly("monthly"),
    everyNMonths("everyNMonths"),
    yearly("yearly"),
    rolling("rolling"),
    cyclic("cyclic"),
    oneShot("oneShot"),
    asNeeded("asNeeded"),
    ;

    val id: String
        get() = rawValue
}

/** What the picker remembers for every kind, also while another one is chosen. */
data class CadenceSubControls(
    val weekdays: Set<Weekday>,
    /** 1 to 52. */
    val intervalWeeks: Int,
    /** 1 to 31. */
    val dayOfMonth: Int,
    /** 1 to 12. */
    val intervalMonths: Int,
    /** Its month and day are the yearly dose. */
    val yearlyDate: Instant,
    /** 1 to 365. */
    val rollingDays: Int,
    val cyclicOnWeeks: Int,
    /** The phase counts from the start of the course; there is no date of its own for it. */
    val cyclicOffWeeks: Int,
) {
    companion object {
        fun makeDefault(now: Instant = HLClock.now()) = CadenceSubControls(
            weekdays = setOf(Weekday.mon),
            intervalWeeks = 2,
            dayOfMonth = 1,
            intervalMonths = 3,
            yearlyDate = now,
            rollingDays = 7,
            cyclicOnWeeks = 3,
            cyclicOffWeeks = 1,
        )
    }
}

/** The chosen cadence, ready for the schedule rows. */
data class CadenceValue(
    val kind: CadenceKind,
    val rrule: String?,
    val rollingIntervalDays: Int?,
    val oneShot: Boolean,
    val asNeeded: Boolean,
    val cyclicOnWeeks: Int?,
    val cyclicOffWeeks: Int?,
)
