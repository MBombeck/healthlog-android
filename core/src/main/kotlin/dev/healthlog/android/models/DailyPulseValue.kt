package dev.healthlog.android.models

import java.time.Instant

/** One day of the pulse as the server resolves it: [mean] is the mean of the hours, the others count every reading. */
data class DailyPulseValue(val day: Instant, val mean: Double, val count: Int, val min: Double? = null, val max: Double? = null)
