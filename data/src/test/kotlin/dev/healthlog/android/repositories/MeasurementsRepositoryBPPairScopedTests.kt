package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.stores.StoreTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** The newest blood pressures are read as two pages and come together as pairs, never as 124/0. */
class MeasurementsRepositoryBPPairScopedTests : StoreTest() {
    private fun row(id: String, type: String, value: Int, at: String) = """{"id":"$id","type":"$type","value":$value,"unit":"mmHg","measuredAt":"$at"}"""

    private val sys = listOf(row("s1", "BLOOD_PRESSURE_SYS", 124, "2026-11-30T08:00:00Z"), row("s2", "BLOOD_PRESSURE_SYS", 128, "2026-11-30T07:00:00Z"))
    private val dia = listOf(row("d1", "BLOOD_PRESSURE_DIA", 82, "2026-11-30T08:00:00Z"), row("d2", "BLOOD_PRESSURE_DIA", 84, "2026-11-30T07:00:00Z"))

    private fun page(rows: List<String>) = Answer.data("""{"measurements":[${rows.joinToString(",")}]}""")

    @Test
    fun `two pages become pairs, and the second half can be corrected with the first`() = onMain {
        server.answer = {
            when (it.url.queryParameter("type")) {
                "BLOOD_PRESSURE_SYS" -> page(sys)
                "BLOOD_PRESSURE_DIA" -> page(dia)
                else -> page(emptyList())
            }
        }
        val rows = MeasurementsRepository(world.api, outbox = world.outbox).recent(MetricKind.bloodPressure, limit = 400)
        assertEquals(listOf(MeasurementValue.BloodPressure(124.0, 82.0), MeasurementValue.BloodPressure(128.0, 84.0)), rows.sortedBy { it.id }.map { it.value })
        assertEquals("d1", rows.first { it.id == "s1" }.bloodPressureDiastolicId)
    }

    @Test
    fun `when the pages of one kind fail, the page of all kinds still brings the pairs`() = onMain {
        server.answer = { if (it.url.queryParameter("type") != null) Answer(500) else page(sys + dia) }
        val rows = MeasurementsRepository(world.api, outbox = world.outbox).recent(MetricKind.bloodPressure, limit = 400)
        assertEquals(2, rows.size)
        assertEquals(setOf("d1", "d2"), rows.map { it.bloodPressureDiastolicId }.toSet())
    }
}
