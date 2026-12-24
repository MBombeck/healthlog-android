package dev.healthlog.android.models

import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** One measure of the variability for every surface. The cases about the start page and the page of the variability come with them. */
class HRVMeasureRuleTests {
    private fun summaries(sdnn: Int?, rmssd: Int?) = buildMap {
        sdnn?.let { put("HEART_RATE_VARIABILITY", MeasurementAvailabilityDTO.CountSummary(count = it, latest = 44.0, mean = 45.0)) }
        rmssd?.let { put("HRV_RMSSD", MeasurementAvailabilityDTO.CountSummary(count = it, latest = 55.0, mean = 54.0)) }
    }

    private fun primary(sdnn: Int?, rmssd: Int?, blocked: Set<MetricKind> = emptySet()) = HRVMeasureRule.primary(summaries(sdnn, rmssd), blocked)

    @Test
    fun `only SDNN gives SDNN`() = assertEquals(listOf(MetricKind.hrv, MetricKind.hrv), listOf(primary(400, null), primary(400, 0)))

    @Test
    fun `only RMSSD gives RMSSD`() = assertEquals(listOf(MetricKind.hrvRMSSD, MetricKind.hrvRMSSD), listOf(primary(null, 30), primary(0, 30)))

    @Test
    fun `both give RMSSD, however many SDNN readings there are`() = assertEquals(MetricKind.hrvRMSSD, primary(4000, 1))

    @Test
    fun `neither gives nothing`() = assertNull(primary(null, null))

    @Test
    fun `recovery off, RMSSD counts only without any SDNN`() {
        assertEquals(MetricKind.hrv, primary(400, 30, blocked = setOf(MetricKind.hrvRMSSD)))
        assertEquals(MetricKind.hrvRMSSD, primary(null, 30, blocked = setOf(MetricKind.hrvRMSSD)))
    }

    private fun slice(hrvMeasure: String?): MeasurementAvailabilityDTO {
        val field = hrvMeasure?.let { ""","hrvMeasure":$it""" }.orEmpty()
        return hlJson.decodeFromString(
            MeasurementAvailabilityDTO.serializer(),
            """{"summaries":{"HRV_RMSSD":{"count":30},"HEART_RATE_VARIABILITY":{"count":400}},"recoveryEmpty":null$field}""",
        )
    }

    @Test
    fun `the measure of the server is read, null included, and a name nobody knows is none`() {
        assertEquals(MetricKind.hrv to true, slice(""""HEART_RATE_VARIABILITY"""").let { it.hrvMeasure to it.reportsHRVMeasure })
        assertEquals(MetricKind.hrvRMSSD to true, slice(""""HRV_RMSSD"""").let { it.hrvMeasure to it.reportsHRVMeasure })
        assertEquals(null to true, slice("null").let { it.hrvMeasure to it.reportsHRVMeasure })
        for (wire in listOf(null, """"HRV_SOMETHING_NEW"""", "7")) assertEquals(wire, null to false, slice(wire).let { it.hrvMeasure to it.reportsHRVMeasure })
    }

    @Test
    fun `a stored slice keeps the decision of the server and the reason of the recovery`() {
        for (wire in listOf(""""HEART_RATE_VARIABILITY"""", "null", null)) {
            val slice = slice(wire)
            val stored = hlJson.decodeFromString(MeasurementAvailabilityDTO.serializer(), hlJson.encodeToString(MeasurementAvailabilityDTO.serializer(), slice))
            assertEquals(wire, slice, stored)
            assertNull(wire, stored.recoveryEmpty)
        }
        val older = hlJson.decodeFromString(MeasurementAvailabilityDTO.serializer(), """{"summaries":{}}""")
        assertEquals(MeasurementAvailabilityDTO.unreportedReason, older.recoveryEmpty)
    }
}
