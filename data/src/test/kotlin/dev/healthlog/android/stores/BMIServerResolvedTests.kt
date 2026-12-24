package dev.healthlog.android.stores

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.CoachReadRepository
import dev.healthlog.android.repositories.MetricInsightsRepository
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults
import java.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The latest body mass index is the one of the server. The card of the 30 days comes with its page. */
class BMIServerResolvedTests {
    private val weighed: Instant = Instant.parse("2026-12-20T07:00:00Z")
    private val derived = Measurement(id = "w", kind = MetricKind.bmi, recordedAt = weighed, value = MeasurementValue.Scalar(24.9))

    @Test
    fun `the server's value is dated by the newest weighing`() {
        val point = ChartDetailStore.bmiLatestPoint(server = ServerLatestReading(value = 25.1, at = null), derived = derived)
        assertEquals(25.1 to weighed, point?.let { it.value to it.at })
    }

    @Test
    fun `without a value, or without a date for it, the page keeps its own`() {
        assertNull(ChartDetailStore.bmiLatestPoint(server = null, derived = derived))
        assertNull(ChartDetailStore.bmiLatestPoint(server = ServerLatestReading(25.1, at = null), derived = null))
        assertNull(ChartDetailStore.serverBMILatest(targets = null))
    }

    @After
    fun forget() = KnownServerVersion.forget(UserDefaults.standard)

    /** From `HRVMeasureRuleTests`. */
    @Test
    fun `the page of RMSSD reads the assessment only from a server that writes it about RMSSD`() {
        fun request() = MetricInsightsRepository.statusRequest(MetricKind.hrvRMSSD, locale = "de")
        assertNull(request())
        KnownServerVersion.record(ServerVersionInfo("1.50.0"))
        assertNull(request())
        KnownServerVersion.record(ServerVersionInfo("1.50.1"))
        assertEquals("HEART_RATE_VARIABILITY", request()?.query?.toMap()?.get("metric"))
        assertEquals("HRV_RMSSD", CoachReadRepository.metric(MetricKind.hrvRMSSD))
    }
}
