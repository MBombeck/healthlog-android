package dev.healthlog.android.screens.aboutme

import dev.healthlog.android.models.records.EmergencyBloodType
import dev.healthlog.android.models.records.EmergencyProfile
import dev.healthlog.android.models.records.EmergencyText
import dev.healthlog.android.models.records.OrganDonorStatus
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the card and its form say; the store's half of `EmergencyProfileTests.swift` stands in :data. */
class EmergencyProfileCopyTests : HealthRecordTest() {
    @Test
    fun `a missing fact has no value, an unreadable text says so`() {
        val stored = EmergencyProfile(
            bloodType = EmergencyBloodType.oPositive, organDonor = OrganDonorStatus.yes, contacts = EmergencyText.Text("Alex, 0151"), note = EmergencyText.Unreadable,
        )
        val rows = EmergencyProfileCopy.rows(stored)
        assertEquals(6, rows.size)
        assertEquals(listOf(null, "Alex, 0151", null, localized("anamnesis.state.unreadable")), rows.drop(2).map { it.value })
    }

    @Test
    fun `a value of a later server is offered in its picker`() {
        assertEquals(EmergencyBloodType.unrecognized, EmergencyProfileCopy.choices(EmergencyBloodType.choices, stored = EmergencyBloodType.unrecognized).last())
        assertEquals(EmergencyBloodType.choices, EmergencyProfileCopy.choices(EmergencyBloodType.choices, stored = EmergencyBloodType.aPositive))
    }
}
