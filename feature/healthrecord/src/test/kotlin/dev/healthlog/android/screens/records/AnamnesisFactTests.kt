package dev.healthlog.android.screens.records

import android.app.Application
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.designsystem.ResourceCatalogue
import dev.healthlog.android.models.AnamnesisCopy
import dev.healthlog.android.models.AnamnesisFactFailure
import dev.healthlog.android.models.AnamnesisFactKind
import dev.healthlog.android.models.AnamnesisFactProvenance
import dev.healthlog.android.models.AnamnesisFactRevision
import dev.healthlog.android.models.AnamnesisFactState
import dev.healthlog.android.models.AnamnesisFactValue
import dev.healthlog.android.models.AnamnesisFactsPayload
import dev.healthlog.android.models.allLabelKeys
import dev.healthlog.android.models.labelKey
import dev.healthlog.android.models.subtitleKey
import dev.healthlog.android.models.titleKey
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.util.HLError
import java.time.Instant
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `AnamnesisFactTests.swift`: the three questions, their answers and what is said about them. */
class AnamnesisFactTests : HealthRecordTest() {
    private fun revision(
        kind: AnamnesisFactKind,
        value: AnamnesisFactValue?,
        unreadable: Boolean = false,
        validUntil: Instant? = null,
        superseded: String? = null,
    ) = AnamnesisFactRevision(
        id = "rev-1", kind = kind, value = value, unreadable = unreadable, validFrom = Instant.EPOCH, validUntil = validUntil,
        provenance = AnamnesisFactProvenance.userReported, supersededByRevisionId = superseded, createdAt = Instant.EPOCH,
    )

    /** The texts in German and in English. A key without a text answers itself. */
    private val languages = listOf(Locale.GERMAN, Locale.ENGLISH).map { language ->
        val application = ApplicationProvider.getApplicationContext<Application>()
        val configuration = Configuration(application.resources.configuration).apply { setLocale(language) }
        ResourceCatalogue { application.createConfigurationContext(configuration).resources }
    }

    @Test
    fun `each kind carries exactly the values of the server, in its order`() {
        assertEquals(listOf("NEVER", "FORMER", "CURRENT"), AnamnesisFactKind.smokingStatus.allowedValues.map { it.rawValue })
        assertEquals(listOf("NONE", "OCCASIONAL", "WEEKLY", "MOST_DAYS"), AnamnesisFactKind.alcoholPattern.allowedValues.map { it.rawValue })
        assertEquals(listOf("NONE", "FIXED_SHIFT", "ROTATING"), AnamnesisFactKind.shiftSchedule.allowedValues.map { it.rawValue })
        assertEquals(listOf("SMOKING_STATUS", "ALCOHOL_PATTERN", "SHIFT_SCHEDULE"), AnamnesisFactKind.entries.map { it.rawValue })
    }

    @Test
    fun `none is shared, never is not, and an answer to another question is refused`() {
        assertTrue(AnamnesisFactKind.alcoholPattern.allows(AnamnesisFactValue.declaredNone))
        assertTrue(AnamnesisFactKind.shiftSchedule.allows(AnamnesisFactValue.declaredNone))
        assertFalse(AnamnesisFactKind.smokingStatus.allows(AnamnesisFactValue.declaredNone))
        assertTrue(AnamnesisFactKind.smokingStatus.allows(AnamnesisFactValue.never))
        assertFalse(AnamnesisFactKind.alcoholPattern.allows(AnamnesisFactValue.never))
        assertFalse(AnamnesisFactKind.smokingStatus.allows(AnamnesisFactValue.rotating))
        assertFalse(AnamnesisFactKind.shiftSchedule.allows(AnamnesisFactValue.weekly))
    }

    @Test
    fun `an unknown word keeps its spelling`() {
        val value = AnamnesisFactValue("VAPING_ONLY")
        assertEquals("VAPING_ONLY", value.rawValue)
        assertTrue(value.isUnknown)
        assertFalse(AnamnesisFactValue.never.isUnknown)
    }

    @Test
    fun `an unknown origin shows no badge`() {
        assertEquals(AnamnesisFactProvenance.userReported, AnamnesisFactProvenance("USER_REPORTED"))
        assertEquals(AnamnesisFactProvenance.userCorrection, AnamnesisFactProvenance("USER_CORRECTION"))
        assertNull(AnamnesisFactProvenance("IMPORTED").labelKey)
        assertNotNull(AnamnesisFactProvenance.userCorrection.labelKey)
    }

    @Test
    fun `not answered and answered with none are two things`() {
        val none = revision(AnamnesisFactKind.alcoholPattern, AnamnesisFactValue.declaredNone)
        val payload = AnamnesisFactsPayload(current = mapOf(AnamnesisFactKind.alcoholPattern to none), history = listOf(none))
        val alcohol = payload.state(AnamnesisFactKind.alcoholPattern)
        val smoking = payload.state(AnamnesisFactKind.smokingStatus)
        assertEquals(AnamnesisFactState.Recorded(none, AnamnesisFactValue.declaredNone), alcohol)
        assertEquals(AnamnesisFactState.NeverRecorded, smoking)
        assertNotEquals(alcohol, smoking)
        assertNull(smoking.value)
        assertEquals(AnamnesisFactValue.declaredNone, alcohol.value)
        assertNotNull(alcohol.revision)
        assertNull(smoking.revision)
    }

    @Test
    fun `an answer nobody can read is a state of its own`() {
        val unreadable = revision(AnamnesisFactKind.smokingStatus, value = null, unreadable = true)
        val payload = AnamnesisFactsPayload(current = mapOf(AnamnesisFactKind.smokingStatus to unreadable), history = listOf(unreadable))
        val state = payload.state(AnamnesisFactKind.smokingStatus)
        assertEquals(AnamnesisFactState.Unreadable(unreadable), state)
        assertTrue(state.isRecorded)
        assertNull(state.value)
        assertNotEquals(AnamnesisFactState.NeverRecorded, state)
    }

    @Test
    fun `current is what neither ended nor was replaced`() {
        assertTrue(revision(AnamnesisFactKind.smokingStatus, AnamnesisFactValue.never).isCurrent)
        assertFalse(revision(AnamnesisFactKind.smokingStatus, AnamnesisFactValue.never, validUntil = NOW).isCurrent)
        assertFalse(revision(AnamnesisFactKind.smokingStatus, AnamnesisFactValue.never, superseded = "r2").isCurrent)
    }

    @Test
    fun `a failure of the revision reloads, one of the value does not`() {
        assertTrue(AnamnesisFactFailure.Conflict.requiresReload)
        assertTrue(AnamnesisFactFailure.StaleRevision.requiresReload)
        assertTrue(AnamnesisFactFailure.CurrentExists.requiresReload)
        assertFalse(AnamnesisFactFailure.InvalidValue.requiresReload)
        assertFalse(AnamnesisFactFailure.RequestInFlight.requiresReload)
    }

    @Test
    fun `status and code of the server name the failure`() {
        fun from(status: Int, code: String?) = AnamnesisFactFailure.from(HLError.Server(status, code, "x"))
        assertEquals(AnamnesisFactFailure.Conflict, from(409, "anamnesis.fact.conflict"))
        assertEquals(AnamnesisFactFailure.CurrentExists, from(409, "anamnesis.fact.currentExists"))
        assertEquals(AnamnesisFactFailure.InvalidValue, from(422, "anamnesis.fact.invalidValue"))
        assertEquals("the check of the server names none", AnamnesisFactFailure.InvalidValue, from(422, null))
        assertEquals(AnamnesisFactFailure.StaleRevision, from(404, null))
        assertEquals("the same request is still running", AnamnesisFactFailure.RequestInFlight, from(409, null))
        assertEquals(AnamnesisFactFailure.Other(HLError.Offline), AnamnesisFactFailure.from(HLError.Offline))
    }

    @Test
    fun `a failure that has its name keeps it`() {
        val failures = listOf(
            AnamnesisFactFailure.Conflict, AnamnesisFactFailure.StaleRevision, AnamnesisFactFailure.InvalidValue, AnamnesisFactFailure.CurrentExists,
            AnamnesisFactFailure.RequestInFlight, AnamnesisFactFailure.Other(HLError.Offline),
        )
        for (failure in failures) assertEquals(failure, AnamnesisFactFailure.from(failure))
    }

    @Test
    fun `every key has a text in German and in English`() {
        val keys = AnamnesisCopy.all + AnamnesisFactKind.entries.flatMap { listOf(it.titleKey, it.subtitleKey) + it.allLabelKeys } +
            listOf(AnamnesisFactProvenance.userReported, AnamnesisFactProvenance.userCorrection).map { checkNotNull(it.labelKey) }
        for (texts in languages) assertEquals(emptyList<String>(), keys.filter { texts.string(it, emptyList()) in listOf(it, "") })
    }

    @Test
    fun `none reads differently for each question`() {
        val alcohol = AnamnesisFactKind.alcoholPattern.labelKey(AnamnesisFactValue.declaredNone)
        val shift = AnamnesisFactKind.shiftSchedule.labelKey(AnamnesisFactValue.declaredNone)
        assertNotEquals(alcohol, shift)
        for (texts in languages) assertNotEquals(texts.string(alcohol, emptyList()), texts.string(shift, emptyList()))
    }

    @Test
    fun `not answered never reads as none`() {
        val none = listOf(AnamnesisFactKind.alcoholPattern, AnamnesisFactKind.shiftSchedule).map { it.labelKey(AnamnesisFactValue.declaredNone) }
        for (texts in languages) {
            val absence = texts.string(AnamnesisCopy.neverRecorded, emptyList())
            for (key in none) assertNotEquals(absence, texts.string(key, emptyList()))
        }
    }

    @Test
    fun `the sentences about the time carry their days`() {
        for (texts in languages) {
            assertTrue(texts.string(AnamnesisCopy.validitySince, listOf("1 May")).contains("1 May"))
            val range = texts.string(AnamnesisCopy.validityRange, listOf("1 May", "3 June"))
            assertTrue(range, range.contains("1 May") && range.contains("3 June"))
        }
    }
}
