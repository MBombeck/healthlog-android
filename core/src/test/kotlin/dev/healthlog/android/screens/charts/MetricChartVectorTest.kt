package dev.healthlog.android.screens.charts

import dev.healthlog.android.CoreVectors.compare
import dev.healthlog.android.VectorRow
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.SeriesReferenceLine
import dev.healthlog.android.stores.ChartDetailRange
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLWeekStart
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.SeriesDayStats
import dev.healthlog.android.util.SeriesDownsampler
import dev.healthlog.android.util.bucketFirstDay
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.hlJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.decodeFromJsonElement
import org.junit.Test

/** The axes of a chart, against the iOS code, to the last bit. */
class MetricChartVectorTest {
    private fun ends(range: ClosedFloatingPointRange<Double>) = listOf(range.start, range.endInclusive)

    private fun VectorRow.points(): List<SeriesPoint> = hlJson.decodeFromJsonElement(JsonArray(list("points")))

    @Test
    fun `value axis`() = compare("charts", "domains") { row ->
        val values = row.numbers("values")
        val cap = row.flag("cap")
        val domain = MetricChartScale.yDomain(values, capsAtHundred = cap)
        mapOf(
            "y" to ends(domain),
            "tick" to MetricChartScale.tickStep(domain),
            "hours" to ends(MetricDurationFormat.hourDomain(values)),
            "widened" to listOf(4.0, 10.0, 20.0).map { ends(MetricChartScale.widened(domain, toSpan = it, capsAtHundred = cap)) },
        )
    }

    @Test
    fun `grid step`() = compare("charts", "steps") { row ->
        mapOf("step" to MetricChartScale.gridStep(span = row.number("span"), magnitude = row.number("magnitude")))
    }

    @Test
    fun `axis of a kind with its reference lines`() = compare("charts", "values") { row ->
        val kind = MetricKind.entries.fromRawValue(row.text("kind"))!!
        val unit = row.text("unit")
        val lines = hlJson.decodeFromJsonElement<List<SeriesReferenceLine>>(JsonArray(row.list("lines")))
        val domain = MetricChartScale.valueDomain(row.points(), references = lines, kind = kind, unit = unit, useLog = row.flag("log"))
        val stats = MetricChartMath.statsFor(row.points())
        mapOf(
            "domain" to ends(domain),
            "tick" to MetricChartScale.axisValues(domain, kind = kind, useLog = row.flag("log"), isAccessibilitySize = false),
            "bands" to MetricTargetBand.bands(lines).map { listOf(it.lower, it.upper) },
            "stats" to listOf(stats.mean, stats.min, stats.max, stats.stdDev),
            "axisUnit" to MetricDurationFormat.axisUnit(unit, kind = kind),
            "cellUnit" to MetricDurationFormat.cellUnit(unit, kind = kind),
            "target" to MetricChartMath.targetType(kind),
            "band" to MetricChartMath.bandTargetType(kind),
        )
    }

    @Test
    fun `date axis`() = compare("charts", "periods") { row ->
        val range = ChartDetailRange.entries.single { it.rawValue == row.int("days") }
        val domain = MetricChartScale.xDomain(range, dates = row.instants("dates"), now = row.instant("now"), calendar = Calendar(row.zone()))
        mapOf("domain" to domain?.let { listOf(it.start, it.endInclusive) })
    }

    @Test
    fun `figures per day`() = compare("charts", "dayStats") { row ->
        val stats = SeriesDayStats(points = row.points(), timeZone = row.zone(), perPoint = row.flag("perPoint"))
        fun list(part: SeriesDayStats.Component?) = part?.let { listOf(it.min, it.max, it.mean, it.median, it.count) }
        mapOf("primary" to list(stats.primary), "secondary" to list(stats.secondary))
    }

    @Test
    fun `means of a week, from the day the server names`() = compare("charts", "weeks") { row ->
        val defaults = InMemoryUserDefaults().also { HLWeekStart.record(weekStart = null, weekStartDay = row.int("iso"), defaults = it) }
        val means = SeriesDownsampler.aggregate(row.points(), by = SeriesDownsampler.Bucket.week, calendar = Calendar(row.zone()), firstDay = HLWeekStart.bucketFirstDay(defaults))
        mapOf("starts" to means.map { it.at }, "means" to means.map { it.value })
    }
}
