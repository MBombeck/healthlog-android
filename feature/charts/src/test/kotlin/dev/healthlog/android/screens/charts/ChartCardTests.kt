package dev.healthlog.android.screens.charts

import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.models.CoachReadStrip
import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.models.BPClassification
import dev.healthlog.android.models.BPTargets
import dev.healthlog.android.models.EmptyReason
import dev.healthlog.android.models.MeasurementSeries
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.SeriesStats
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.models.TrendSentiment
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.repositories.CoachReadRepository
import dev.healthlog.android.repositories.MetricStatusDTO
import dev.healthlog.android.screens.insights.AssessmentCard
import dev.healthlog.android.screens.insights.AssessmentCardState
import dev.healthlog.android.screens.insights.InsightsMetricStatusCard
import dev.healthlog.android.screens.insights.InsightsMetricStatusDescriptor
import dev.healthlog.android.screens.insights.MetricRangeDelta
import dev.healthlog.android.screens.insights.drawsChartContext
import dev.healthlog.android.stores.ChartDetailRange
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import java.time.Instant
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The rules around the chart, from the tests of the iOS app for each of these files. */
class ChartCardTests {
    private val locale = Locale.getDefault()

    @Before
    fun english() = Locale.setDefault(Locale.US)

    @After
    fun back() = Locale.setDefault(locale)

    private fun point(day: Int, value: Double) = SeriesPoint("p$day", Instant.ofEpochSecond(1_793_000_000L + day * 86_400L), value)

    // MARK: ChartCardPhase

    @Test
    fun `points decide first, then the load, then its error`() {
        fun phase(points: Int, state: MetricDataState = MetricDataState.Empty(EmptyReason.NoData), loading: Boolean = false, error: Boolean = false) =
            ChartCardPhase.resolve(points, state, loading, error)
        assertEquals(ChartCardPhase.chart, phase(2, loading = true, error = true))
        assertEquals(ChartCardPhase.singlePoint, phase(1, loading = true))
        assertEquals(ChartCardPhase.loading, phase(0, loading = true, error = true))
        assertEquals(ChartCardPhase.failed, phase(0, error = true))
        assertEquals(ChartCardPhase.loading, phase(0, MetricDataState.Unknown))
        assertEquals(ChartCardPhase.empty, phase(0))
    }

    // MARK: ChartCardFootLine

    @Test
    fun `the foot line is the narrowing, else the change, else an empty line`() {
        val delta = MetricRangeDelta(MetricRangeDelta.Source.Server(-4.0, "mmHg", TrendSentiment.positive), ChartDetailRange.month)
        assertEquals(ChartCardFootLine.Caption("Morning"), ChartCardFootLine.resolve("Morning", delta))
        assertEquals(ChartCardFootLine.Delta(delta), ChartCardFootLine.resolve(null, delta))
        assertTrue(ChartCardFootLine.resolve(null, delta.copy(source = MetricRangeDelta.Source.OwnComparison(emptyList()))).isReserved)
        assertTrue(ChartCardFootLine.resolve(null, null).isReserved)
    }

    // MARK: MetricRangeDelta

    @Test
    fun `the server's change is signed in the unit and carries its verdict`() {
        val down = MetricRangeDelta.resolve(MetricRangeDelta.Source.Server(-4.04, "mmHg", TrendSentiment.positive))
        assertEquals("−4 mmHg", down?.deltaText)
        assertEquals("arrow.down", down?.symbol)
        assertEquals(MetricRangeDelta.Sentiment.favourable, down?.sentiment)
        val flat = MetricRangeDelta.resolve(MetricRangeDelta.Source.Server(0.04, "", TrendSentiment.unknown))
        assertEquals("±0" to "minus", flat?.deltaText to flat?.symbol)
        assertNull(MetricRangeDelta.resolve(MetricRangeDelta.Source.Server(Double.NaN, "mmHg", TrendSentiment.neutral)))
    }

    @Test
    fun `the window before takes the server's direction`() {
        val small = MetricRangeDelta.resolve(MetricRangeDelta.Source.PriorWindow(0.3, "mmHg", TrendIndicator.flat))
        assertEquals("±0.3 mmHg" to "minus", small?.deltaText to small?.symbol)
        assertTrue(small?.comparesPriorWindow == true)
        assertNull(MetricRangeDelta.resolve(MetricRangeDelta.Source.PriorWindow(1.0, "mmHg", TrendIndicator.unknown)))
    }

    @Test
    fun `without the server the halves of the window are compared, and never judged`() {
        val points = listOf(point(0, 100.0), point(1, 100.0), point(8, 103.0), point(9, 103.0))
        val result = MetricRangeDelta.resolve(points)
        assertEquals("+3%", result?.deltaText)
        assertEquals(3.0, result?.percent)
        assertEquals(MetricRangeDelta.Sentiment.neutral, result?.sentiment)
        assertNull(MetricRangeDelta.resolve(points.take(3)))
        assertNull(MetricRangeDelta.resolve(listOf(point(0, 1.0), point(1, 1.0), point(2, 1.0), point(9, 2.0))))
        assertNull(MetricRangeDelta.resolve(points.map { it.copy(value = if (it.value == 100.0) 0.0 else 3.0) }))
        assertEquals(localized("insights.metric.rangeDelta.flat"), MetricRangeDelta.format(0.04))
    }

    // MARK: Assessment

    @Test
    fun `the assessment shows a finished text, waits for one, or is not there`() {
        fun dto(provider: Boolean = true, text: String? = null, preparing: Boolean = false, insufficient: Boolean = false) =
            MetricStatusDTO(provider, text, cached = false, updatedAt = null, preparing = preparing, insufficient = insufficient)
        fun state(dto: MetricStatusDTO?, loading: Boolean = false, failed: Boolean = false) = AssessmentCard.resolveState(dto, loading, failed)
        assertEquals(AssessmentCardState.Suppressed, state(null))
        assertEquals(AssessmentCardState.Loading, state(null, loading = true, failed = true))
        assertEquals(AssessmentCardState.Failed, state(null, failed = true))
        assertEquals(AssessmentCardState.Suppressed, state(dto(provider = false, text = "x")))
        assertEquals(AssessmentCardState.Ready("Steady.", false, null), state(dto(text = "Steady."), failed = true))
        assertEquals(AssessmentCardState.Suppressed, state(dto(insufficient = true, preparing = true)))
        assertEquals(AssessmentCardState.Loading, state(dto(preparing = true)))
        assertEquals(AssessmentCardState.Failed, state(dto(preparing = true), failed = true))
    }

    // MARK: Status card

    @Test
    fun `the status card says only what the server said`() {
        val empty = InsightsMetricStatusDescriptor.build(MetricKind.bloodPressure, digest = null)
        assertEquals(false, empty?.hasAnyContent)
        val digest = hlJson.decodeFromString(
            ComprehensiveDigest.serializer(),
            """{"summaries":{"BLOOD_PRESSURE_SYS":{"avg30":121.6},"BLOOD_PRESSURE_DIA":{"avg30":78.2}},
                "bpClassification":{"category":"Hypertension grade 2"},"bpPctInTarget":71.6,"bpTargets":{"sysLow":120,"sysHigh":129,"diaLow":70}}""",
        )
        val card = requireNotNull(InsightsMetricStatusDescriptor.build(MetricKind.bloodPressure, digest))
        assertEquals("122/78", card.headlineValue)
        assertEquals(72, card.pctInTarget)
        assertEquals(localized("90d"), card.inTargetWindowLabel)
        // A missing edge is no band.
        assertNull(card.targetBandCaption)
        // Never the tone of an alarm for readings at home.
        assertEquals(HLBadge.Tone.warning, card.chipTone)
        val spoken = InsightsMetricStatusCard.accessibilityLabel(card)
        assertTrue(spoken, spoken.indexOf(localized("Hypertension grade 2")) in 1 until spoken.indexOf(localized("insights.metric.statusCard.notADiagnosis")))
        assertFalse(localized("insights.metric.statusCard.notADiagnosis") in InsightsMetricStatusCard.accessibilityLabel(card.copy(chipLabel = null)))
        assertEquals(BPClassification.unknown, classification("severe"))
        assertEquals(BPClassification.highNormal, classification("elevated"))
        assertTrue(InsightsMetricStatusDescriptor.bpTargetBandCaption(BPTargets(120.0, 129.0, 70.0, 84.5)).orEmpty().isNotEmpty())
    }

    private fun classification(word: String) =
        hlJson.decodeFromString(ComprehensiveDigest.serializer(), """{"bpClassification":"$word"}""").bpClassification

    // MARK: The usual range

    private fun strip(json: String) = hlJson.decodeFromString(CoachReadStrip.serializer(), """{"baseline":$json}""")

    @Test
    fun `the usual range is said only when the server says whose day it is`() {
        val units = UnitPreferences.standard
        val old = strip("""{"low":62,"high":70,"latest":66,"placement":"within"}""")
        assertEquals(66.0, old.baseline?.latest)
        assertNull(ChartCoachReadLine.text(old, MetricKind.pulse, units))
        assertNull(ChartCoachReadLine.text(strip("null"), MetricKind.pulse, units))
        val today = strip("""{"low":62,"high":70,"latest":74,"latestDate":"2026-11-05","latestIsToday":true,"placement":"above"}""")
        val unit = "bpm"
        assertEquals(localized("insights.coachRead.today.above %@ %@ %@ %@", "62", "70", unit, "74 $unit"), ChartCoachReadLine.text(today, MetricKind.pulse, units))
        val steady = strip("""{"low":61,"high":61,"latest":64,"latestIsToday":true,"placement":"above"}""")
        assertEquals(localized("insights.coachRead.steady.above %@ %@ %@", "61", unit, "64 $unit"), ChartCoachReadLine.text(steady, MetricKind.pulse, units))
        assertNull(strip("""{"low":1,"high":2,"latest":3,"latestIsToday":true,"placement":"sideways"}""").baseline)
        assertEquals("BLOOD_PRESSURE_SYS", CoachReadRepository.metric(MetricKind.bloodPressure))
        assertNull(CoachReadRepository.metric(MetricKind.sleep))
    }

    // MARK: Context, height, speech

    @Test
    fun `the marks need the capability and one of five charts`() {
        assertTrue(drawsChartContext(MetricKind.bloodPressure, "daily.asks\ninsights.chart-context"))
        assertFalse(drawsChartContext(MetricKind.bloodPressure, null))
        assertFalse(drawsChartContext(MetricKind.steps, "insights.chart-context"))
        assertEquals(63.5, ChartContextChartContent.ribbonTop(60.0..160.0, useLog = false), 1e-9)
    }

    @Test
    fun `the phone keeps the fixed height, a wide window takes a share`() {
        assertEquals(HLChartStyle.heightRegular, MetricChartHeight.height(visibleHeight = 874.dp, width = 370.dp))
        assertEquals(400.dp, MetricChartHeight.height(visibleHeight = 1000.dp, width = HLLayout.sideBySideMinimum))
        assertEquals(HLChartStyle.heightRegular, MetricChartHeight.height(visibleHeight = 300.dp, width = HLLayout.sideBySideMinimum))
    }

    @Test
    fun `both lines of a pressure are spoken, over the range of both`() {
        val points = listOf(point(0, 120.0).copy(secondary = 80.0), point(1, 130.0))
        val series = MeasurementSeries(MetricKind.bloodPressure, points, SeriesStats(125.0, 120.0, 130.0, 5.0, 2))
        val descriptor = ChartsAccessibility.makeDescriptor(series, MetricKind.bloodPressure)
        assertEquals(listOf(localized("Systolic"), localized("Diastolic")), descriptor.series.map { it.name })
        assertEquals(listOf(2, 1), descriptor.series.map { it.dataPoints.size })
        assertEquals(80.0..130.0, descriptor.yAxis.range)
        val flat = series.copy(points = listOf(point(0, 5.0), point(1, 5.0)))
        assertEquals(5.0..6.0, ChartsAccessibility.yRange(flat))
    }

    @Test
    fun `the baseline of the weight is the median of the last 90 days`() {
        assertNull(personalBaseline((0..3).map { point(it, 1.0) }))
        assertEquals(3.0, personalBaseline((1..5).map { point(it, it.toDouble()) }))
        assertEquals(3.5, personalBaseline((1..6).map { point(it, it.toDouble()) }))
    }
}
