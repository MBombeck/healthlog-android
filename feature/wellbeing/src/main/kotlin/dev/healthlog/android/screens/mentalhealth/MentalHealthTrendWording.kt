package dev.healthlog.android.screens.mentalhealth

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.models.mentalhealth.MentalHealthTrendDTO
import dev.healthlog.android.util.localized
import java.time.Instant
import kotlin.math.abs

/** What became of the score, in the sentences of the web. */
internal object MentalHealthTrendWording {
    enum class Since { previous, first }

    data class Line(val since: Since, val date: Instant, val change: Int, val verdict: MentalHealthTrendDTO.Verdict, val threshold: Int)

    /** None for a first check-in. */
    fun lines(`for`: MentalHealthTrendDTO): List<Line> {
        val previousDate = `for`.previous?.let { MentalHealthDateFormat.date(it.takenAt) } ?: return emptyList()
        val fromPrevious = `for`.changeFromPrevious ?: return emptyList()
        val sincePrevious = `for`.sincePrevious?.let { Line(Since.previous, previousDate, fromPrevious, it, `for`.threshold) }
        val firstDate = MentalHealthDateFormat.date(`for`.first.takenAt)
        val fromFirst = `for`.changeFromFirst
        // With two check-ins the first is the one before.
        val sinceFirst = `for`.sinceFirst?.takeIf { `for`.n >= 3 && firstDate != null && fromFirst != null }?.let { Line(Since.first, firstDate!!, fromFirst!!, it, `for`.threshold) }
        return listOfNotNull(sincePrevious, sinceFirst)
    }

    /** Stands before the counted points, so that the number chooses its plural. */
    fun sign(change: Int): String = if (change > 0) "+" else if (change < 0) "−" else ""

    fun text(line: Line): String {
        val date = HLDateFormat.date(line.date, HLDateFormat.Style.numeric)
        val key = when (line.since) {
            Since.previous -> "mentalHealth.trend.sincePrevious %@ %@ %lld"
            Since.first -> "mentalHealth.trend.sinceFirst %@ %@ %lld"
        }
        val verdict = when (line.verdict) {
            MentalHealthTrendDTO.Verdict.improved -> "mentalHealth.trend.verdict.improved %lld"
            MentalHealthTrendDTO.Verdict.worsened -> "mentalHealth.trend.verdict.worsened %lld"
            MentalHealthTrendDTO.Verdict.withinThreshold -> "mentalHealth.trend.verdict.withinThreshold %lld"
        }
        return localized(key, date, sign(line.change), abs(line.change)) + " " + localized(verdict, line.threshold)
    }
}
