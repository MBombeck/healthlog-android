package dev.healthlog.android.models.cycle

import dev.healthlog.android.models.cycle.CycleGateResolver.BiologicalSexSignal
import dev.healthlog.android.models.cycle.CycleGateResolver.Input
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Core/CycleGateResolverTests.swift. */
class CycleGateResolverTests {
    private fun offers(gender: String?, sex: BiologicalSexSignal = BiologicalSexSignal.unknown, optIn: Boolean = false) =
        CycleGateResolver.isAvailable(Input(profileGender = gender, biologicalSex = sex, explicitOptIn = optIn))

    @Test
    fun genderOfTheProfile() {
        for (female in listOf("female", "Female", "FEMALE")) assertTrue(female, offers(female))
        // Everything else is no pole of its own and answers like OTHER.
        for (other in listOf("male", "MALE", "other", "OTHER", null, "", "NON_BINARY", "divers", "space-alien")) {
            assertFalse("$other", offers(other))
            assertFalse("$other", CycleGateResolver.genderEnablesCycle(other))
        }
    }

    @Test
    fun optInWins() {
        for (gender in listOf("male", "other", "OTHER", null)) assertTrue("$gender", offers(gender, optIn = true))
    }

    @Test
    fun sexOfTheHealthData() {
        val offering = BiologicalSexSignal.entries.filter { offers(null, sex = it) }
        assertEquals(listOf(BiologicalSexSignal.female), offering)
        assertTrue(offers("male", sex = BiologicalSexSignal.female))
        assertTrue(offers("OTHER", sex = BiologicalSexSignal.female))
    }
}
