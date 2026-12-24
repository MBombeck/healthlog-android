package dev.healthlog.android.screens.illness

import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.models.DayDoseOffset
import dev.healthlog.android.util.localized
import java.util.Locale
import kotlin.math.abs

/** How far a symptom stood from the dose of that day, in words. */
object DoseOffsetFormat {
    fun text(offset: DayDoseOffset, locale: Locale = Locale.getDefault()): String {
        val name = offset.title
        if (offset.minutes == 0) return localized("symptoms.doseOffset.atDose %@", name)
        val duration = HLTimeFormat.duration(abs(offset.minutes) * 60.0, locale = locale)
        return if (offset.minutes > 0) localized("symptoms.doseOffset.after %@ %@", duration, name) else localized("symptoms.doseOffset.before %@ %@", duration, name)
    }
}
