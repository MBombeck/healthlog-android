package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.InjectionSiteEffectiveSet
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationWireDTO
import dev.healthlog.android.models.toDomain
import dev.healthlog.android.screens.glp1.InjectionBodyMap
import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The body map offers exactly the sites the medication allows. */
class InjectionBodyMapOfferTests {
    private fun medication(rest: String, form: String = "\"deliveryForm\":\"INJECTION\",\"trackInjectionSites\":true"): Medication =
        hlJson.decodeFromString<MedicationWireDTO>("""{"id":"m","name":"Substanz A","dose":"5 mg",$form,$rest}""").toDomain()

    private fun marked(allowed: List<InjectionSite> = emptyList(), excluded: List<InjectionSite> = emptyList()) =
        InjectionBodyMap.markedSites(available = InjectionSiteEffectiveSet.effective(allowed, excluded))

    @Test
    fun `an exclusion for every medication takes its dots, also over the list of the medication`() {
        val excluded = listOf(InjectionSite.abdomenLeftUpper, InjectionSite.abdomenRightUpper, InjectionSite.armLeft, InjectionSite.armRight)
        assertEquals(listOf(InjectionSite.abdomenLeftLower, InjectionSite.abdomenRightLower, InjectionSite.thighLeft, InjectionSite.thighRight), marked(excluded = excluded))
        assertEquals(listOf(InjectionSite.thighLeft), marked(listOf(InjectionSite.thighLeft, InjectionSite.armLeft), listOf(InjectionSite.armLeft)))
    }

    @Test
    fun `a medication restricted in the web app shows only its sites`() {
        val restricted = medication(""""allowedInjectionSites":["THIGH_LEFT","THIGH_RIGHT","ABDOMEN_LEFT"]""", """"treatmentClass":"GLP1"""")
        assertEquals(listOf(InjectionSite.abdomenLeftLower, InjectionSite.thighLeft, InjectionSite.thighRight), marked(restricted.allowedInjectionSites))
    }

    @Test
    fun `without a limit every site has its dot, a site nobody knows draws none`() {
        assertEquals(InjectionSite.serverCases, marked())
        assertTrue(marked(listOf(InjectionSite.unknown)).isEmpty())
    }

    @Test
    fun `the thighs are marked on the thigh, below the abdomen, each on its side`() {
        val thigh = InjectionBodyMap.positions.getValue(InjectionSite.thighLeft)
        assertTrue(thigh.y > InjectionBodyMap.positions.getValue(InjectionSite.abdomenLeftLower).y && thigh.y < 0.65f && thigh.x < 0.5f)
        assertTrue(InjectionBodyMap.positions.getValue(InjectionSite.thighRight).x > 0.5f)
    }

    @Test
    fun `the offer of the server is the only source where it comes`() {
        val medication = medication(""""allowedInjectionSites":[],"offeredInjectionSites":["ABDOMEN_LEFT","THIGH_LEFT","GLUTEAL_LEFT"]""")
        assertEquals(listOf(InjectionSite.abdomenLeftLower, InjectionSite.thighLeft), medication.offeredInjectionSites(listOf(InjectionSite.thighLeft)))
        assertTrue(medication.injectionSiteCaptureEnabled)
    }

    @Test
    fun `an empty offer is nothing, not everything`() {
        val injection = medication(""""offeredInjectionSites":[]""")
        assertTrue(injection.offeredInjectionSites(emptyList()).isEmpty())
        assertFalse(injection.injectionSiteCaptureEnabled)
        assertFalse(medication(""""offeredInjectionSites":[]""", """"treatmentClass":"GLP1"""").injectionSiteCaptureEnabled)
    }

    @Test
    fun `an older server without the field is worked out here`() {
        val medication = medication(""""allowedInjectionSites":["THIGH_LEFT","THIGH_RIGHT","UPPER_ARM_LEFT"]""")
        assertNull(medication.offeredInjectionSites)
        assertEquals(listOf(InjectionSite.thighLeft, InjectionSite.thighRight), medication.offeredInjectionSites(listOf(InjectionSite.armLeft)))
    }
}
