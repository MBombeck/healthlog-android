package dev.healthlog.android.screens.mentalhealth

import dev.healthlog.android.util.iso8601WithFractional
import java.time.Instant

/** The moments of a check-in come as text. A plain day is none. */
object MentalHealthDateFormat {
    fun date(raw: String): Instant? = iso8601WithFractional(raw)
}
