package dev.healthlog.android.stores

/** Seconds between two loads the return of the app starts. */
internal val MedicationsStore.Companion.foregroundRevalidateThrottle: Double
    get() = 3.0

// omitted: plannedMedications: what the reminder planner reads; DoseAlarmPlan reads the whole list and the settled doses
