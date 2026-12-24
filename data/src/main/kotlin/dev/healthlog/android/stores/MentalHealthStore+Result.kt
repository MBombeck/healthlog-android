package dev.healthlog.android.stores

import dev.healthlog.android.models.mentalhealth.MentalHealthAssessmentDTO
import dev.healthlog.android.models.mentalhealth.MentalHealthTrendDTO
import dev.healthlog.android.screens.mentalhealth.MentalHealthDateFormat
import dev.healthlog.android.util.HLClock
import java.time.Instant

/** Only once it ends on the check-in that is shown. */
val MentalHealthStore.resultTrend: MentalHealthTrendDTO?
    get() = result?.let { MentalHealthStore.trend(it, trends) }

fun MentalHealthStore.Companion.trend(`for`: MentalHealthStore.Result, `in`: List<MentalHealthTrendDTO>): MentalHealthTrendDTO? {
    if (!`for`.serverDerived) return null
    val takenAt = `for`.takenAt?.let(MentalHealthDateFormat::date) ?: return null
    return `in`.firstOrNull { it.instrument == `for`.instrument && MentalHealthDateFormat.date(it.latest.takenAt) == takenAt }
}

/** One score of the chart. */
data class ScorePoint(val id: String, val date: Instant, val score: Int, val band: String)

/** The oldest first, the new result last. */
fun MentalHealthStore.Companion.resultPoints(
    `for`: MentalHealthStore.Result,
    history: List<MentalHealthAssessmentDTO>,
    now: Instant = HLClock.now(),
): List<ScorePoint> {
    val points = history.filter { it.instrument == `for`.instrument }
        .mapNotNull { row -> MentalHealthDateFormat.date(row.takenAt)?.let { ScorePoint(row.id, it, row.totalScore, row.severityBand) } }
    val newID = `for`.assessmentID ?: "result"
    val own = points.firstOrNull { it.id == newID }
    val others = points.filter { it.id != newID }
    val date = own?.date ?: `for`.takenAt?.let(MentalHealthDateFormat::date) ?: now
    // The server keeps days: a second check-in of the same day stands after the first.
    val after = others.maxOfOrNull { it.date }?.plusSeconds(1)
    val last = ScorePoint(newID, if (after == null) date else maxOf(date, after), own?.score ?: `for`.totalScore, own?.band ?: `for`.severityBand)
    return (others + last).sortedBy { it.date }
}
