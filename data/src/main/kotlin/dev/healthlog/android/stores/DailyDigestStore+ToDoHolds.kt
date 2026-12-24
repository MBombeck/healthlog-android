package dev.healthlog.android.stores

import java.time.Instant

/** Puts a row off. The ones whose time is over are cleared away on the occasion. */
fun DailyDigestStore.snoozeToDo(key: String, until: Instant) = setToDoHolds(activeToDoHolds() + (key to until))

fun DailyDigestStore.activeToDoHolds(): Map<String, Instant> {
    val current = now()
    return toDoHolds.filterValues { it > current }
}



// inlined: readHolds: DailyDigestStore
