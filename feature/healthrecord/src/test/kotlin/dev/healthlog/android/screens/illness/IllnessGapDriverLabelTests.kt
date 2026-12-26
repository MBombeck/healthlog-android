package dev.healthlog.android.screens.illness

import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** `IllnessGapDriverLabelTests.swift`: the name of the sign that took longest to come back. */
class IllnessGapDriverLabelTests : HealthRecordTest() {
    private val names = mapOf(
        "RESTING_HEART_RATE" to "restingHeartRate", "HEART_RATE_VARIABILITY" to "hrv", "HRV_RMSSD" to "hrvRmssd", "RECOVERY_SCORE" to "recovery",
        "OXYGEN_SATURATION" to "spo2", "BODY_TEMPERATURE" to "temperature", "RESPIRATORY_RATE" to "respiratoryRate", "BLOOD_PRESSURE_SYS" to "bloodPressureSys",
        "BLOOD_PRESSURE_DIA" to "bloodPressureDia", "PULSE" to "pulse", "WEIGHT" to "weight", "FUNCTIONAL_IMPACT" to "functionalImpact",
    )

    @Test
    fun `every sign the server compares has its name`() {
        for ((type, name) in names) {
            val label = checkNotNull(IllnessVitalLabel.label(type)) { type }
            assertEquals(type, localized("illness.vital.$name"), label)
            assertFalse("$type has no text", label.startsWith("illness.vital."))
        }
    }

    @Test
    fun `a sign from a newer server has no name, so its row is left out`() = assertNull(IllnessVitalLabel.label("SOME_FUTURE_METRIC"))
}
