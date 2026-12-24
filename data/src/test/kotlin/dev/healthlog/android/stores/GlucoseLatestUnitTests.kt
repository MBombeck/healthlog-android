package dev.healthlog.android.stores

import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSeries
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.SeriesStats
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.MetricInsightsRepository
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The last glucose value in the unit of its series: 99 mg/dL is no 99 mmol/L. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GlucoseLatestUnitTests {
    @get:Rule
    val server = TestServer()

    private val at: Instant = Instant.ofEpochSecond(1_780_000_000)

    private fun store(seriesUnit: String): ChartDetailStore {
        val api = World(server).api
        return ChartDetailStore(MetricKind.glucose, MeasurementsRepository(api), MetricInsightsRepository(api), resolveLocale = { "de" }).apply {
            series = MeasurementSeries(
                kind = MetricKind.glucose,
                points = listOf(5.2, 5.6).mapIndexed { index, value -> SeriesPoint(id = "p$index", at = at.plusSeconds((index - 2) * 86_400L), value = value) },
                stats = SeriesStats(mean = 5.4, min = 5.2, max = 5.6, stdDev = 0.2, count = 2),
                unit = seriesUnit,
            )
        }
    }

    private fun raw(value: Double) = Measurement(id = "srv-1", kind = MetricKind.glucose, recordedAt = at, value = MeasurementValue.Scalar(value))

    @Test
    fun `a reading is converted for an account in millimoles`() {
        val store = store(seriesUnit = "mmol/L")
        store.latestRawMeasurement = raw(99.0)
        assertEquals(99 / 18.0182, store.latestPoint!!.value, 1e-9)
    }

    @Test
    fun `an account in milligrams keeps it`() {
        val store = store(seriesUnit = "mg/dL")
        store.latestRawMeasurement = raw(99.0)
        assertEquals(99.0, store.latestPoint!!.value, 0.0)
    }

    @Test
    fun `one made of the points of the series is not converted twice`() {
        val store = store(seriesUnit = "mmol/L")
        store.latestRawMeasurement = raw(5.5)
        store.latestRawIsInSeriesUnit = true
        assertEquals(5.5, store.latestPoint!!.value, 0.0)
    }

    @Test
    fun `no other kind is touched`() {
        val point = SeriesPoint(id = "x", at = at, value = 72.0)
        assertEquals(point, ChartDetailStore.inSeriesUnit(point, MetricKind.pulse, seriesUnit = "mmol/L"))
        assertEquals(point, ChartDetailStore.inSeriesUnit(point, MetricKind.glucose, seriesUnit = null))
    }
}
