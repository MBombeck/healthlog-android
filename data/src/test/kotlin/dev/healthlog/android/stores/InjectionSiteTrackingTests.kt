package dev.healthlog.android.stores

import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.InjectionSiteEffectiveSet
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.models.MedicationWireDTO
import dev.healthlog.android.models.toDomain
import dev.healthlog.android.repositories.InjectionSitePrefsDTO
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.util.hlJson
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The places of an injection: their names on both sides, who is asked for one, and which are left to choose from. */
class InjectionSiteTrackingTests {
    private fun medication(more: String): Medication = hlJson.decodeFromString<MedicationWireDTO>("""{"id":"m","name":"Medication","dose":"1 mg"$more}""").toDomain()

    @Test
    fun `the eight names of the server lead to eight places and back`() {
        val names = listOf("ABDOMEN_LEFT", "ABDOMEN_RIGHT", "ABDOMEN_UPPER_LEFT", "ABDOMEN_UPPER_RIGHT", "THIGH_LEFT", "THIGH_RIGHT", "UPPER_ARM_LEFT", "UPPER_ARM_RIGHT")
        val sites = names.map { InjectionSite.parse(it) }
        assertEquals(InjectionSite.serverCases.toSet(), sites.toSet())
        assertEquals(names, sites.map { it?.serverRawValue })
        assertNull(InjectionSite.unknown.serverRawValue)
    }

    @Test
    fun `the own spelling is read as well, and nothing is guessed`() {
        assertEquals(InjectionSite.abdomenLeftUpper, InjectionSite.parse("abdomen_left_upper"))
        assertEquals(InjectionSite.abdomenLeftUpper, InjectionSite.parse("ABDOMEN_UPPER_LEFT"))
        assertEquals(InjectionSite.abdomenLeftLower, InjectionSite.parse("ABDOMEN_LEFT"))
        assertEquals(InjectionSite.thighLeft, InjectionSite.parse("  THIGH_LEFT "))
        assertNull(InjectionSite.parse(null))
        assertNull(InjectionSite.parse("MARS"))
    }

    @Test
    fun `only an injection whose places are followed asks for one`() {
        val older = medication("")
        assertTrue(!older.trackInjectionSites && older.allowedInjectionSites.isEmpty() && !older.injectionSiteCaptureEnabled && !older.isInjection)
        val pen = medication(""","deliveryForm":"INJECTION","trackInjectionSites":true,"allowedInjectionSites":["ABDOMEN_LEFT","THIGH_RIGHT"]""")
        assertTrue(pen.isInjection && pen.injectionSiteCaptureEnabled)
        assertEquals(setOf(InjectionSite.abdomenLeftLower, InjectionSite.thighRight), pen.allowedInjectionSites.toSet())
        assertFalse(medication(""","deliveryForm":"ORAL","trackInjectionSites":true""").injectionSiteCaptureEnabled)
        val glp1 = medication(""","treatmentClass":"GLP1"""")
        assertTrue("known to be injected without being told", glp1.isInjection && glp1.injectionSiteCaptureEnabled)
    }

    @Test
    fun `the cache keeps what was allowed`() {
        val sites = listOf(InjectionSite.abdomenLeftLower, InjectionSite.armRight)
        val kept = Medication(id = "m", name = "Medication", dose = "1 mg", schedule = MedicationSchedule(entries = emptyList()), deliveryForm = "INJECTION", trackInjectionSites = true, allowedInjectionSites = sites)
        val read = hlJson.decodeFromString<Medication>(hlJson.encodeToString(kept))
        assertTrue(read.trackInjectionSites)
        assertEquals(sites, read.allowedInjectionSites)
    }

    @Test
    fun `without a list all eight are offered, and what the account excludes always goes`() {
        val thighs = listOf(InjectionSite.thighLeft, InjectionSite.thighRight)
        assertEquals(InjectionSite.serverCases - thighs.toSet(), InjectionSiteEffectiveSet.effective(allowed = emptyList(), globalExcluded = thighs))
        assertEquals(
            listOf(InjectionSite.abdomenLeftLower),
            InjectionSiteEffectiveSet.effective(allowed = listOf(InjectionSite.abdomenLeftLower, InjectionSite.thighRight), globalExcluded = listOf(InjectionSite.thighRight)),
        )
        assertEquals(emptyList<InjectionSite>(), InjectionSiteEffectiveSet.effective(allowed = listOf(InjectionSite.armLeft), globalExcluded = listOf(InjectionSite.armLeft)))
    }

    @Test
    fun `a dose that waited since before there were places is still read, and so are missing preferences`() {
        val entry = hlJson.decodeFromString<MedicationsRepository.BulkIntakeEntry>("""{"medicationId":"m1","scheduledFor":null,"takenAt":"2026-05-31T08:00:00Z","skipped":false,"idempotencyKey":"k1"}""")
        assertEquals("m1" to null, entry.medicationId to entry.injectionSite)
        assertEquals(listOf("THIGH_LEFT"), hlJson.decodeFromString<InjectionSitePrefsDTO>("""{"globalExcludedInjectionSites":["THIGH_LEFT"]}""").globalExcludedInjectionSites)
        assertEquals(emptyList<String>(), hlJson.decodeFromString<InjectionSitePrefsDTO>("{}").globalExcludedInjectionSites)
    }
}
