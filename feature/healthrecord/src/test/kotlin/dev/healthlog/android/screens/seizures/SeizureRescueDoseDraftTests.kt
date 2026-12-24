package dev.healthlog.android.screens.seizures

import dev.healthlog.android.models.seizures.SeizureTypeDTO
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.hlJson
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** The amount of a rescue dose: small, and written with a comma or a point. */
class SeizureRescueDoseDraftTests : HealthRecordTest() {
    private fun type(amount: String): SeizureTypeDTO = hlJson.decodeFromString(
        SeizureTypeDTO.serializer(), """{"id":"t","label":"Absence","rescueMedicationId":"m","rescueMedicationName":"Lorazepam","rescueDoseAmount":$amount,"rescueDoseUnit":"mg"}""",
    )

    private fun draft(amount: String) = SeizureRescueDoseDraft.of(type(amount), givenAt = HLClock.now())

    @Test
    fun `the plan opens with every place it has`() {
        Locale.setDefault(Locale.GERMANY)
        assertEquals("0,125", draft("0.125").amount)
        assertEquals(0.125, draft("0.125").body.doseAmount ?: 0.0, 0.0)
    }

    @Test
    fun `an amount nobody touched is sent as the plan has it`() {
        assertEquals(0.33333333, draft("0.33333333").body.doseAmount ?: 0.0, 0.0)
        assertEquals(0.5, draft("0.33333333").copy(amount = "0.5").body.doseAmount ?: 0.0, 0.0)
    }

    /** iOS 1.7 reads it as a hundred and twenty-five. */
    @Test
    fun `a small amount typed with a point is small in German too`() {
        Locale.setDefault(Locale.GERMANY)
        assertEquals(0.125, draft("5").copy(amount = "0.125").parsedAmount ?: 0.0, 0.0)
        assertEquals(0.125, draft("5").copy(amount = "0,125").parsedAmount ?: 0.0, 0.0)
    }
}
