package dev.healthlog.android.screens.insights.sub

import dev.healthlog.android.designsystem.label
import dev.healthlog.android.models.DailyMorning
import dev.healthlog.android.screens.dashboard.TodayMorningPresentation
import dev.healthlog.android.screens.mood.filter
import dev.healthlog.android.screens.timeline.text

/** What the morning knows about a score beyond its number: the lines about the night, and each device score under the maker's name. */
data class MorningDetails(val lines: List<String> = emptyList(), val deviceValues: List<String> = emptyList())

/** From the card of the morning that carries the score: the night for the sleep score, the reading of today for the readiness. */
fun ScoreDetailModel.Companion.morningDetails(metric: String, morning: DailyMorning?): MorningDetails {
    val kind = when (metric) {
        "SLEEP_SCORE" -> DailyMorning.Card.Kind.night
        "READINESS" -> DailyMorning.Card.Kind.todayDifferent
        else -> return MorningDetails()
    }
    val card = morning?.cards?.firstOrNull { it.kindToken == kind } ?: return MorningDetails()
    return MorningDetails(
        lines = if (kind == DailyMorning.Card.Kind.night) card.lines.map { it.text }.filter { it.isNotEmpty() } else emptyList(),
        deviceValues = card.sourceValues.map { "${it.label} ${TodayMorningPresentation.sourceValueText(it)}" },
    )
}

/** The lines before the words of the server, the devices under the parts. Nothing twice. */
fun ScoreDetailModel.adding(details: MorningDetails): ScoreDetailModel = copy(
    explanation = details.lines.filter { it !in explanation } + explanation,
    footnotes = footnotes + details.deviceValues.filter { it !in footnotes },
)
