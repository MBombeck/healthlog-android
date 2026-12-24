package dev.healthlog.android.util

/** What each badge is worth, by its id. The server leaves the number out of its list, so the app keeps the table of the server. */
object AchievementPoints {
    /** Null for a badge this table does not know. */
    fun value(`for`: String): Int? = table[`for`]

    val table: Map<String, Int> = mapOf(
        // Intake totals
        "intake-total-1" to 8,
        "intake-total-10" to 24,
        "intake-total-50" to 60,
        "intake-total-150" to 140,
        "intake-total-300" to 320,

        // Compliance edge cases
        "over-intake-1" to 0,
        "skipped-intake-1" to 0,

        // Account / passkey / security
        "passkey-created-1" to 40,
        "passkey-login-1" to 45,
        "password-login-1" to 20,
        "bugreport-1" to 30,

        // Login streaks
        "login-streak-7" to 90,
        "login-streak-30" to 280,

        // On-time-perfect streak family
        "on-time-perfect-1" to 15,
        "on-time-perfect-7" to 45,
        "on-time-perfect-30" to 120,
        "on-time-perfect-180" to 320,
        "on-time-perfect-360" to 700,

        // Compliance ≥80% streak family
        "compliance-80-1" to 25,
        "compliance-80-7" to 85,
        "compliance-80-30" to 240,
        "compliance-80-180" to 650,
        "compliance-80-360" to 1500,

        // BMI green-zone streak family
        "bmi-green-1" to 18,
        "bmi-green-7" to 55,
        "bmi-green-30" to 145,
        "bmi-green-180" to 380,
        "bmi-green-360" to 850,

        // BP green-zone streak family
        "bp-green-1" to 20,
        "bp-green-7" to 60,
        "bp-green-30" to 160,
        "bp-green-180" to 420,
        "bp-green-360" to 950,

        // Pulse green-zone streak family
        "pulse-green-1" to 14,
        "pulse-green-7" to 40,
        "pulse-green-30" to 105,
        "pulse-green-180" to 280,
        "pulse-green-360" to 620,

        // Mood
        "mood-first" to 8,
        "mood-streak-7" to 50,
        "mood-streak-30" to 200,
        "mood-up-7" to 90,

        // Weight
        "weight-first" to 8,
        "weight-50" to 90,
        "weight-200" to 320,

        // BP
        "bp-first" to 8,
        "bp-50" to 90,
        "bp-200" to 320,

        // Pulse
        "pulse-first" to 8,

        // Engagement
        "consistent-month" to 140,
        "entry-streak-7" to 90,
        "entry-streak-30" to 260,
        "weekend-warrior" to 40,

        // Hidden
        "hidden-night-owl" to 25,
        "hidden-early-bird" to 25,
        "hidden-leap-day" to 50,
        "hidden-doctor-pdf" to 35,
        "hidden-locale-flip" to 15,
        "hidden-bug-buddy" to 60,

        // Care achievements (6, server v1.16.1)
        "miss-free-7" to 60,
        "miss-free-30" to 200,
        "miss-free-90" to 520,
        "measurement-weeks-4" to 120,
        "self-context-complete" to 40,
        "sleep-log-7" to 50,
    )
}

// inlined: knownIDs: the keys of the table
