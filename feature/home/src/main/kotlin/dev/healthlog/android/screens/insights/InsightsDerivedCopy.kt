package dev.healthlog.android.screens.insights

import dev.healthlog.android.util.localized

/** The names of the scores the server works out. */
object InsightsDerivedCopy {
    fun title(`for`: String): String = when (`for`) {
        "READINESS" -> localized("Readiness")
        "SLEEP_SCORE" -> localized("Sleep score")
        "RECOVERY_SCORE" -> localized("Recovery")
        "STRESS_SCORE" -> localized("Stress")
        "STRAIN_SCORE" -> localized("Daily load")
        "FITNESS_AGE" -> localized("Cardio fitness")
        "VASCULAR_AGE_DELTA" -> localized("Vascular age")
        "HRV_BALANCE" -> localized("HRV balance")
        else -> `for`
    }
}
