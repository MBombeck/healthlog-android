package dev.healthlog.android.repositories

/** The server refuses a longer window. */
val MeasurementsRepository.Companion.serverDaysCap: Int
    get() = 3650

fun MeasurementsRepository.Companion.clampDays(days: Int): Int = days.coerceIn(1, serverDaysCap)
