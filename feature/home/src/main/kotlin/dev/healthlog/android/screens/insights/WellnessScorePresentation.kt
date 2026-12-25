package dev.healthlog.android.screens.insights

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.repositories.TimelineRepository
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.Calendar

/** How a score of the server is told. */
object WellnessScorePresentation {
    /** The day a score rests on, short ("24.11."). Null for a text that is no day. */
    fun shortDayText(dayKey: String, calendar: Calendar, language: AppLanguage): String? =
        TimelineRepository.date(fromDayKey = dayKey, calendar = calendar)?.let { HLDateFormat.shortDayMonth(it, language = language, calendar = calendar) }
}
// omitted: everything else of this file: the page of a score, which is not here yet
