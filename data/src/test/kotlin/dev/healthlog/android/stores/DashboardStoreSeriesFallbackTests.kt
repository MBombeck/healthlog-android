package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.ComplianceSnapshot
import dev.healthlog.android.models.DashboardSummary
import dev.healthlog.android.models.DashboardWidgetConfig
import dev.healthlog.android.models.DashboardWidgetId
import dev.healthlog.android.models.DashboardWidgetLayout
import dev.healthlog.android.models.Greeting
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.DashboardRepository
import dev.healthlog.android.repositories.MeasurementsRepository
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The line of a tile spans its window, also when a frequent kind fills the page of all kinds. */
class DashboardStoreSeriesFallbackTests : StoreTest() {
    private val now = Instant.parse("2026-12-24T08:00:00Z")
    private val store by lazy { DashboardStore(DashboardRepository(world.api)) }
    private val rare = listOf("RESTING_HEART_RATE", "HRV_RMSSD")
    private var ownReadsFail = false
    private var days = ""

    private fun row(type: String, value: Double, before: Duration) =
        """{"id":"$type-$before","type":"$type","value":$value,"measuredAt":"${now - before}","source":"APPLE_HEALTH"}"""

    /** Two nights of each rare kind, and the pulse of a watch for the rest of the page. */
    private fun page(pulses: Int) = rare.flatMap { listOf(row(it, 56.0, Duration.ofHours(2)), row(it, 57.0, Duration.ofHours(26))) } +
        (0 until pulses).map { row("PULSE", 70.0, Duration.ofMinutes(5L * it)) }

    private fun nights(type: String) = (0L until 28).map { row(type, 50.0 + it, Duration.ofHours(2 + 24 * it)) }

    private fun answer(page: List<String>) {
        server.answer = { request ->
            val type = request.url.queryParameter("type")
            when {
                request.url.encodedPath.endsWith("/series-batch") && !ownReadsFail -> Answer.data("""{"series":{$days}}""")
                request.url.encodedPath.endsWith("/series") && !ownReadsFail -> {
                    val points = (0L until 28).joinToString { """{"id":"day-$it","at":"${now - Duration.ofHours(2 + 24 * it)}","value":${50 + it}}""" }
                    Answer.data("""{"kind":"${request.url.queryParameter("kind")}","points":[$points],"stats":{"mean":63,"min":50,"max":77,"stdDev":8,"count":28}}""")
                }
                type != null && !ownReadsFail -> Answer.data("""{"measurements":[${nights(type).joinToString()}]}""")
                type == null && request.url.encodedPath.endsWith("/measurements") -> Answer.data("""{"measurements":[${page.joinToString()}]}""")
                else -> Answer(422, "{}")
            }
        }
    }

    private suspend fun refresh(kinds: List<MetricKind> = listOf(MetricKind.restingHeartRate, MetricKind.hrvRMSSD)) {
        if (store.summary == null) {
            store.summary = DashboardSummary(Greeting("Hello", now), ComplianceSnapshot(0, 0), metrics = emptyList())
            val ids = listOf(DashboardWidgetId.pulse, DashboardWidgetId.hrv, DashboardWidgetId.steps, DashboardWidgetId.respiratoryRate, DashboardWidgetId.bodyTemperature, DashboardWidgetId.walkingSpeed)
            store.synthesiseMissingTiles(DashboardWidgetLayout(widgets = ids.mapIndexed { order, id -> DashboardWidgetConfig(id, visible = true, order = order) }))
        }
        store.refreshMetricStates(kinds = kinds, measurementsRepo = MeasurementsRepository(world.api), now = now)
    }

    private fun line(kind: MetricKind) = store.summary?.metrics?.first { it.kind == kind }?.sparkline.orEmpty()
    private fun ready(kind: MetricKind) = store.metricStates[kind] as MetricDataState.Ready
    private val ownReads get() = server.requests.count { it.url.encodedPath.endsWith("/series") || it.url.queryParameter("type") != null }

    @Test
    fun `two nights on a full page do not make the line of a month`() = onMain {
        answer(page(pulses = 396))
        refresh()
        val month = (0..27).map { 77.0 - it }
        assertEquals(listOf(month, month), listOf(MetricKind.restingHeartRate, MetricKind.hrvRMSSD).map(::line))
        for (kind in listOf(MetricKind.restingHeartRate, MetricKind.hrvRMSSD)) {
            assertEquals(kind.rawValue, 28, ready(kind).samples.size)
            assertEquals("the value stays the newest reading", 56.0, ready(kind).latest.value.primaryComponent, 0.0)
        }
        assertEquals(2, ownReads)
        refresh()
        assertEquals("the line it drew is asked for again, or the next night would never join it", 4, ownReads)
        assertEquals(28, ready(MetricKind.restingHeartRate).samples.size)
    }

    @Test
    fun `the steps of today are still added up from the rows of the page`() = onMain {
        answer(page(pulses = 396) + row("ACTIVITY_STEPS", 300.0, Duration.ofHours(1)) + row("ACTIVITY_STEPS", 200.0, Duration.ofHours(3)))
        refresh(listOf(MetricKind.steps))
        assertEquals(listOf(300.0, 200.0), ready(MetricKind.steps).samples.map { it.value.primaryComponent })
        assertEquals(28, line(MetricKind.steps).size)
    }

    @Test
    fun `a line that spans the window is not asked for`() = onMain {
        // A page that is not full holds everything there is.
        answer(page(pulses = 20))
        refresh()
        assertEquals(listOf(57.0, 56.0), line(MetricKind.restingHeartRate))
        assertEquals(0, ownReads)
        // A full one that goes back further than the window as well.
        answer(page(pulses = 395) + row("PULSE", 70.0, Duration.ofDays(31)))
        refresh()
        assertEquals(0, ownReads)
    }

    @Test
    fun `a tile the server drew a line for asks for nothing`() = onMain {
        answer(page(pulses = 396))
        refresh()
        server.requests.clear()
        store.summary = store.summary?.run { copy(metrics = metrics.map { it.copy(id = it.kind.rawValue, sparkline = listOf(1.0, 2.0)) }) }
        refresh()
        assertEquals(0, ownReads)
        assertEquals(listOf(1.0, 2.0), line(MetricKind.restingHeartRate))
    }

    @Test
    fun `without its own readings a tile has a value and no line, and asks again`() = onMain {
        answer(page(pulses = 396))
        ownReadsFail = true
        refresh()
        for (kind in listOf(MetricKind.restingHeartRate, MetricKind.hrvRMSSD)) {
            assertTrue(kind.rawValue, line(kind).size < 2)
            assertEquals(kind.rawValue, listOf(56.0), ready(kind).samples.map { it.value.primaryComponent })
        }
        ownReadsFail = false
        refresh()
        assertEquals(28, line(MetricKind.restingHeartRate).size)
        assertEquals(28, line(MetricKind.hrvRMSSD).size)
        ownReadsFail = true
        refresh()
        assertEquals("a line that is there stays", 28, line(MetricKind.restingHeartRate).size)
    }

    private val batches get() = server.requests.filter { it.url.encodedPath.endsWith("/series-batch") }

    /** The last day first. */
    private fun days(type: String, readings: Int, vararg values: Double) = values.withIndex().joinToString(prefix = "\"$type\":[", postfix = "]") { (before, value) ->
        """{"type":"$type","value":$value,"measuredAt":"${now - Duration.ofHours(8 + 24L * before)}","count":$readings}"""
    }

    @Test
    fun `kinds without a series share one request`() = onMain {
        answer(page(pulses = 398) + row("RESPIRATORY_RATE", 15.0, Duration.ofHours(1)))
        days = listOf(days("RESPIRATORY_RATE", 40, 14.0, 13.0, 12.0), days("BODY_TEMPERATURE", 1, 36.6, 36.9), days("WALKING_SPEED", 5, 1.2, 1.3)).joinToString()
        val kinds = listOf(MetricKind.respiratoryRate, MetricKind.bodyTemperature, MetricKind.walkingSpeed)
        refresh(kinds)
        assertEquals("RESPIRATORY_RATE,BODY_TEMPERATURE,WALKING_SPEED", batches.single().url.queryParameter("types"))
        assertEquals("nothing else is asked for them", 0, ownReads)
        assertEquals("the value stays the newest reading", 15.0, ready(MetricKind.respiratoryRate).latest.value.primaryComponent, 0.0)
        assertEquals(listOf(12.0, 13.0, 14.0), line(MetricKind.respiratoryRate))
        assertEquals("the one reading of its day", 36.6, ready(MetricKind.bodyTemperature).latest.value.primaryComponent, 0.0)
        assertTrue("the mean of a day is no reading", store.metricStates[MetricKind.walkingSpeed] is MetricDataState.Empty)
    }

    @Test
    fun `without the shared answer a tile has a value and no line`() = onMain {
        answer(page(pulses = 398) + row("RESPIRATORY_RATE", 15.0, Duration.ofHours(1)) + row("RESPIRATORY_RATE", 16.0, Duration.ofHours(2)))
        ownReadsFail = true
        refresh(listOf(MetricKind.respiratoryRate, MetricKind.bodyTemperature))
        assertEquals(listOf(15.0), ready(MetricKind.respiratoryRate).samples.map { it.value.primaryComponent })
        assertTrue(line(MetricKind.respiratoryRate).size < 2)
        assertTrue(store.metricStates[MetricKind.bodyTemperature] is MetricDataState.Empty)
    }

    @Test
    fun `a page that holds everything asks for no days of a kind it has`() = onMain {
        answer(page(pulses = 20) + row("RESPIRATORY_RATE", 15.0, Duration.ofHours(1)) + row("RESPIRATORY_RATE", 16.0, Duration.ofHours(30)))
        refresh(listOf(MetricKind.respiratoryRate))
        assertEquals(0, batches.size)
    }
}
