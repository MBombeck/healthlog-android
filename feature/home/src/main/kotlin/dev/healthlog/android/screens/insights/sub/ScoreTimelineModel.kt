package dev.healthlog.android.screens.insights.sub

import android.view.Window
import androidx.compose.foundation.layout.size
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLRangeOption
import dev.healthlog.android.designsystem.HLScoreBand
import dev.healthlog.android.designsystem.HLScoreRingTone
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.HLTimeRange
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.label
import dev.healthlog.android.designsystem.month
import dev.healthlog.android.models.HealthScorePillar
import dev.healthlog.android.models.InsightsLayoutTileId
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricTypeKindResolver
import dev.healthlog.android.models.ScoreDayPoint
import dev.healthlog.android.models.ScoreDetail
import dev.healthlog.android.models.ScoreMethod
import dev.healthlog.android.models.ServerName
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.models.hasValue
import dev.healthlog.android.models.of
import dev.healthlog.android.screens.dashboard.HealthScorePresentation
import dev.healthlog.android.screens.insights.WellnessScorePresentation
import dev.healthlog.android.screens.timeline.symbol
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.observed
import dev.healthlog.android.util.rounded
import java.time.Instant

/** What the page "History" of a score shows: its days as bars, the picked day with its parts, and how the number is made. */
data class ScoreTimelineModel(
    val id: String,
    val title: String,
    /** The stored days, oldest first. */
    val bars: List<Bar> = emptyList(),
    val selectedDay: String,
    /** Today in the zone of the account, as the server sent it. */
    val today: String,
    val score: Double? = null,
    val tone: HLScoreRingTone = HLScoreRingTone.Empty,
    val isLoad: Boolean = false,
    /** "5 of 5 values". */
    val coverage: String? = null,
    /** "30-day avg 80", the mean of the server. */
    val mean: String? = null,
    val factors: List<Factor> = emptyList(),
    /** What stands in the place of the parts when a score with parts has none that day. */
    val factorsNote: String? = null,
    /** A part was held back that day after a self-check. */
    val withheld: Boolean = false,
    val method: Method = Method(),
) {
    /** The bars shown: the last week or the whole month. */
    enum class Window(val days: Int, private val period: HLTimeRange) : HLRangeOption {
        week(7, HLTimeRange.week),
        month(30, HLTimeRange.month),
        ;

        override val label: String get() = period.label
        override val rangeAccessibilityLabel: String get() = period.rangeAccessibilityLabel
    }

    /** One stored day. [date] is its middle, where the bar stands. */
    data class Bar(val day: String, val date: Instant, val value: Double)

    /** One part of the score of the picked day. */
    data class Factor(
        val id: String,
        val label: String,
        /** "54 bpm, usually 58". */
        val meta: String? = null,
        val valueText: String? = null,
        val symbol: String? = null,
        val target: ScoreDetailModel.Target? = null,
        val band: HLScoreBand? = null,
    ) {
        val spokenLabel: String get() = listOfNotNull(label, valueText, if (valueText == null) null else band?.word(), meta).joinToString(", ")
    }

    /** One line of "Calculation". */
    data class MethodRow(val id: String, val title: String, val detail: String? = null, val value: String? = null, val link: String? = null)

    data class Method(
        val origin: List<MethodRow> = emptyList(),
        val inputs: List<MethodRow> = emptyList(),
        val criteria: List<MethodRow> = emptyList(),
        val standard: List<MethodRow> = emptyList(),
    )

    /** The days the picker steps through: the stored ones, and the picked one also where it has no score. */
    val days: List<String>
        get() = bars.map { it.day }.let { if (selectedDay in it) it else (it + selectedDay).sorted() }
    private val selectedIndex: Int get() = maxOf(0, days.indexOf(selectedDay))
    val previousDay: String? get() = days.getOrNull(selectedIndex - 1)
    val nextDay: String? get() = days.getOrNull(selectedIndex + 1)
    val canGoPrevious: Boolean get() = previousDay != null
    val canGoNext: Boolean get() = nextDay != null

    /** Today and the 29 days before it: only such a day has a page. */
    fun isInWindow(day: String, calendar: Calendar = Calendar.current): Boolean {
        val end = CalendarDate.localDay(today, calendar) ?: return false
        return day >= CalendarDate.key(forPicked = calendar.dateByAddingDays(-(historyDays - 1), to = end), calendar = calendar) && day <= today
    }

    /** The last 7 or 30 stored days, or those that end with the picked day where it lies before them. */
    fun visibleBars(window: Window): List<Bar> {
        val size = window.days
        if (bars.size <= size) return bars
        val index = bars.indexOfFirst { it.day == selectedDay }
        if (index < 0 || index >= bars.size - size) return bars.takeLast(size)
        return bars.subList(maxOf(0, index + 1 - size), index + 1)
    }

    /** "Today, 29 Nov" on today, "28 Nov" on any other day. */
    fun dayLabel(now: Instant = HLClock.now(), calendar: Calendar = Calendar.current): String {
        val date = CalendarDate.localDay(selectedDay, calendar) ?: return selectedDay
        val short = HLDateFormat.dayMonth(date, relativeTo = now, calendar = calendar)
        return if (selectedDay == today) localized("insights.scoreDetail.today %@", short) else short
    }

    fun ringStatement(now: Instant = HLClock.now()): String = listOfNotNull(title, dayLabel(now), scoreText).joinToString(", ")

    val scoreText: String? get() = score?.rounded()?.toInt()?.toString()
    val fraction: Double get() = score?.let { (it / 100).coerceIn(0.0, 1.0) } ?: 0.0

    /** Where the answer for the picked day stands. */
    sealed interface DayAnswer {
        data object Loading : DayAnswer
        data class Loaded(override val detail: ScoreDetail) : DayAnswer

        /** The server sent nothing for the day. */
        data object Missing : DayAnswer

        val detail: ScoreDetail? get() = null
    }

    companion object {
        /** The scores that have this page. */
        val scores = setOf("READINESS", "SLEEP_SCORE", "HEALTH_SCORE", "STRESS_SCORE", "STRAIN_SCORE")

        /** Stress and strain have no parts. */
        val scoresWithParts = setOf("READINESS", "SLEEP_SCORE", "HEALTH_SCORE")
        const val historyDays = 30

        fun serves(metric: String, contract: Boolean): Boolean = contract && metric in scores

        fun bars(points: List<ScoreDayPoint>, calendar: Calendar = Calendar.current): List<Bar> =
            points.sortedBy { it.day }.mapNotNull { point -> CalendarDate.localDay(point.day, calendar)?.let { Bar(point.day, it, point.value) } }

        /** The page of [metric] on [selectedDay]. [frame] is the newest page: its days and its method stand while the day is on its way. */
        fun page(
            metric: String,
            title: String,
            selectedDay: String,
            answer: DayAnswer,
            frame: ScoreDetail?,
            fallbackToday: String,
            partBands: Map<String, String> = emptyMap(),
            canOpenMood: Boolean = true,
            calendar: Calendar = Calendar.current,
        ): ScoreTimelineModel {
            val detail = answer.detail
            val window = detail ?: frame
            val isLoad = metric == "STRESS_SCORE" || metric == "STRAIN_SCORE"
            val hasParts = metric in scoresWithParts
            val model = ScoreTimelineModel(
                id = metric, title = title, bars = bars(window?.days.orEmpty(), calendar), selectedDay = selectedDay, today = window?.today ?: fallbackToday,
                isLoad = isLoad, method = method(window?.method ?: ScoreMethod(), metric, isLoad),
            )
            if (detail == null) {
                val stored = model.bars.firstOrNull { it.day == selectedDay }?.value
                return model.copy(
                    score = stored,
                    tone = if (stored == null) HLScoreRingTone.Empty else HLScoreRingTone.Neutral,
                    factorsNote = localized("insights.scoreDetail.noFactors").takeIf { answer == DayAnswer.Missing && hasParts },
                )
            }
            val factors = detail.components.mapNotNull { factor(metric, it, detail.method.criteria, ownBand = partBands[it.key], canOpenMood) }
            return model.copy(
                score = detail.score,
                tone = HLScoreRingTone.resolve(serverBand = detail.band, hasValue = detail.score != null),
                // How many parts made the score, or, where it has none, whose number it is.
                coverage = when {
                    detail.required > 1 -> localized("insights.scoreDetail.coverage %lld %lld", detail.present, detail.required)
                    detail.method.origin == "computed" -> null
                    else -> originLabel(detail.method.origin)
                },
                mean = detail.mean30?.let(::meanLine),
                factors = factors,
                factorsNote = localized("insights.scoreDetail.noFactors").takeIf { factors.isEmpty() && hasParts },
                withheld = detail.withheld.isNotEmpty(),
            )
        }

        fun meanLine(mean: Double): String = localized("30-day avg %@", number(mean))

        fun factor(metric: String, part: ScoreDetail.Component, criteria: List<ScoreMethod.Criterion>, ownBand: String? = null, canOpenMood: Boolean = true): Factor? {
            val name = partName(metric, part.key, part.label) ?: return null
            val pillar = if (metric == "HEALTH_SCORE") HealthScorePillar.of(part.key) else null
            return Factor(
                id = part.key,
                label = name,
                meta = readingLine(metric, part.key, part.observed, part.usual),
                valueText = part.value?.rounded()?.toInt()?.toString(),
                symbol = if (pillar != null) ScoreFactorSymbol.symbol(forPillar = pillar) else ScoreFactorSymbol.symbol(forKey = part.key),
                target = if (pillar != null) ScoreFactorSymbol.metric(forPillar = pillar)?.let(ScoreDetailModel.Target::Metric)
                else target(part.key, part.valuesRoute, fallback = contributor(part.key).deepNavKind, canOpenMood),
                band = part.value?.let { HLScoreBand.of(ownBand ?: ScoreMethod.Criterion.band(it, criteria)) },
            )
        }

        private fun contributor(key: String) = WellnessScorePresentation.Contributor(key, value = null, weight = 0.0)

        /** The name of a part or of an input; null draws no row. */
        fun partName(metric: String, key: String, label: String?): String? {
            if (metric == "HEALTH_SCORE") {
                activityPartName(key)?.let { return it }
                val pillar = HealthScorePillar.of(key)
                return (if (pillar is HealthScorePillar.Unknown) ServerName.shown(own = null, label = label) else null) ?: HealthScorePresentation.label(pillar)
            }
            return when (key) {
                "resting_hr" -> WellnessScorePresentation.Contributor.name("rhr", label)
                "workouts" -> localized("Workouts")
                else -> WellnessScorePresentation.Contributor.name(key, label)
            }
        }

        /** "54 bpm, usually 58", the reading alone without a usual, nothing without a reading. */
        fun readingLine(metric: String, key: String, observed: ScoreDetail.Observed?, usual: Double?): String? {
            val unit = observed?.unit.orEmpty()
            val reading = observed?.label?.takeIf { it.isNotEmpty() } ?: observed?.value?.let { observedText(metric, key, it, unit) } ?: return null
            if (usual == null) return reading
            val usualText = when (unit) {
                "breaths/min" -> HLValueFormat.number(usual, fractionDigits = 1..1)
                "bpm", "ms" -> HLValueFormat.number(usual, fractionDigits = 0..1)
                else -> value(usual, unit)
            }
            return localized("insights.scoreDetail.reading %@ %@", reading, usualText)
        }

        /** Named where a bare number would not say what it is. */
        private fun observedText(metric: String, key: String, value: Double, unit: String): String {
            val text = value(value, unit)
            if (metric == "HEALTH_SCORE") {
                return when (key) {
                    "ACTIVITY" -> if (unit == "min/week") text else localized("insights.scoreDetail.stepsPerDay %@", number(value))
                    "SLEEP" -> localized("insights.scoreDetail.perNight %@", HLTimeFormat.duration(value * 60))
                    "ADIPOSITY" -> localized("insights.scoreDetail.waistToHeight %@", HLValueFormat.number(value, fractionDigits = 2..2))
                    // One decimal: 5.7 and 6.5 are thresholds.
                    "GLYCAEMIA" -> if (unit == "%") "HbA1c " + HLNumberFormat.percent(value, fractionDigits = 1)
                    else localized("insights.scoreDetail.fastingGlucose %@ %@", HLValueFormat.number(value, fractionDigits = 0..1), unit)
                    else -> text
                }
            }
            if (unit != "score" || metric != "READINESS") return text
            return when (key) {
                "sleep" -> localized("insights.scoreDetail.sleepScoreValue %@", text)
                "mood" -> localized("insights.scoreDetail.stabilityValue %@", text)
                else -> text
            }
        }

        /** One served value in its unit, as a person reads it. */
        fun value(value: Double, unit: String): String = when (unit) {
            "min" -> HLTimeFormat.duration(value * 60)
            "min/week" -> localized("insights.scoreDetail.perWeek %@", HLTimeFormat.duration(value * 60))
            "clock" -> HLTimeFormat.clock(Math.floorMod(value.rounded().toInt(), 1440), UserDefaults.standard)
            "sd-min" -> localized("insights.scoreDetail.spreadMinutes %@", number(value))
            "%" -> HLNumberFormat.percent(value.rounded().toInt())
            "breaths/min" -> HLValueFormat.number(value, fractionDigits = 1..1) + "/min"
            "score" -> number(value)
            "" -> HLValueFormat.number(value, fractionDigits = 0..1)
            else -> "${HLValueFormat.number(value, fractionDigits = 0..1)} $unit"
        }

        /** The page of the mood, else the metric the route of the server names, else the one the app knows for the part. */
        fun target(key: String, route: String?, fallback: MetricKind?, canOpenMood: Boolean): ScoreDetailModel.Target? {
            if (key == "mood") return ScoreDetailModel.Target.Mood.takeIf { canOpenMood }
            val named = route?.split('/')?.lastOrNull { it.isNotEmpty() }?.let { InsightsLayoutTileId.kind(forSlug = it) ?: MetricTypeKindResolver.kind(forMetricType = it) }
            return (named ?: fallback)?.let(ScoreDetailModel.Target::Metric)
        }

        /** They only take points off and carry no share by design. */
        private val partsWithoutShare = setOf("temperature", "spo2")

        /** "Calculation", from the method of the server alone. */
        fun method(method: ScoreMethod, metric: String, isLoad: Boolean): Method {
            val named = method.inputs.mapNotNull { input -> partName(metric, input.key, input.label)?.let { input to it } }
            // What a row is missing for stands in one line, but only where every other share is known.
            val hasUnknownShare = named.any { (input, _) -> input.weight == null && input.key !in partsWithoutShare }
            val rest = if (hasUnknownShare) null else WellnessScorePresentation.unnamedShare(named.mapNotNull { it.first.weight })
            val minimum = method.minimum?.takeIf { method.criteria.isNotEmpty() }
            return Method(
                origin = listOf(MethodRow("origin", originLabel(method.origin) ?: localized("insights.scoreDetail.method.computed"))),
                inputs = named.map { (input, name) -> MethodRow(input.key, name, detail = input.window?.let(::windowText), value = input.weight?.let(::shareText)) } +
                    listOfNotNull(rest?.let { MethodRow("rest", localized("insights.score.rest"), value = shareText(it)) }),
                criteria = method.criteria.mapIndexed { index, criterion ->
                    MethodRow(
                        "criterion.$index", localized("insights.scoreDetail.method.range %@ %@", number(criterion.min), number(criterion.max)),
                        value = HLScoreBand.legendWord(serverBand = criterion.band, isLoad = isLoad),
                    )
                } + listOfNotNull(
                    minimum?.let { MethodRow("minimum", localized("insights.scoreDetail.method.minimum"), value = localized("insights.scoreDetail.coverage %lld %lld", it.count, it.of)) },
                ),
                standard = listOfNotNull(method.standard?.let { MethodRow("standard", it.name, link = it.url) }),
            )
        }

        /** "Last night against 30 nights", "14 nights", "Last day". */
        fun windowText(window: ScoreMethod.Window): String {
            val night = window.unit == "night"
            val against = window.against
            return when {
                window.count != 1 -> localized(if (night) "insights.scoreDetail.window.nights %lld" else "insights.scoreDetail.window.days %lld", window.count)
                against == null -> localized(if (night) "insights.scoreDetail.window.lastNight" else "insights.scoreDetail.window.lastDay")
                else -> localized(if (night) "insights.scoreDetail.window.lastNightAgainst %lld" else "insights.scoreDetail.window.lastDayAgainst %lld", against)
            }
        }

        fun shareText(weight: Double): String = HLNumberFormat.percent((weight * 100).rounded().toInt())

        fun originLabel(origin: String?): String? = when (origin) {
            "computed" -> localized("insights.scoreDetail.method.computed")
            "estimate" -> localized("insights.scores.origin.estimate")
            "device" -> localized("insights.scores.origin.device")
            else -> null
        }

        private fun number(value: Double): String = HLValueFormat.number(value, fractionDigits = 0..0)
    }
}

/** The symbols of the rows, in one place. */
object ScoreFactorSymbol {
    const val allValues = "list.bullet"
    const val method = "sum"

    /** Of a part of the readiness or of the sleep score. */
    fun symbol(forKey: String): String = WellnessScorePresentation.Contributor(forKey, value = null, weight = 0.0).deepNavKind?.descriptor?.sfSymbol ?: when (forKey) {
        "mood" -> "face.smiling"
        "sufficiency" -> "clock"
        "efficiency" -> "bed.double"
        "consistency" -> "repeat"
        "timing" -> "alarm"
        "composition" -> "square.stack.3d.up"
        else -> "circle.dashed"
    }

    fun symbol(forPillar: HealthScorePillar): String = metric(forPillar)?.descriptor?.sfSymbol ?: when (forPillar) {
        HealthScorePillar.Wellbeing -> "face.smiling"
        HealthScorePillar.Lipids -> "drop"
        else -> "circle.dashed"
    }

    /** The page the row of a part of the health score opens. */
    fun metric(forPillar: HealthScorePillar): MetricKind? = when (forPillar) {
        HealthScorePillar.BloodPressure -> MetricKind.bloodPressure
        HealthScorePillar.Glycaemia -> MetricKind.glucose
        HealthScorePillar.Sleep -> MetricKind.sleep
        HealthScorePillar.Adiposity -> MetricKind.weight
        HealthScorePillar.Activity -> MetricKind.steps
        else -> null
    }
}

// inlined: midday: the date of a bar is already the middle of its day
// inlined: allValuesCount: bars.size
// omitted: picking: the host asks for the page of the day
// omitted: isShown: the switch of iOS for all symbols at once, which stands on
