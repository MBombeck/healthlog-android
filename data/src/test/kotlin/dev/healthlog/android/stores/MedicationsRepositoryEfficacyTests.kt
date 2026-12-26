package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.EfficacyTargetSelection
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.efficacy
import dev.healthlog.android.repositories.setEfficacyTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a medication is held against, as the server answers it. Without an answer the page says nothing about it. */
class MedicationsRepositoryEfficacyTests : StoreTest() {
    private val repo by lazy { MedicationsRepository(world.api, world.outbox) }

    private val pinned = """{"medicationId":"med-1","medicationName":"Ramipril","eligible":true,"startsOn":"2026-01-15","resolution":{"tier":"override","cls":"C09AA"},"windowDays":180,"minWeeksPerSide":4,
        "markers":{"start":"2026-01-15","startSource":"startsOn","doseChanges":[{"at":"2026-02-10T00:00:00Z","label":"5 mg"}],"pauses":[{"from":"2026-03-01T00:00:00Z","to":"2026-03-08T00:00:00Z"}]},
        "targets":[{"kind":"metric","key":"BLOOD_PRESSURE_SYS","label":"Systolic","unit":"mmHg","primary":true,"referenceBand":{"low":110,"high":130},
        "series":[{"t":"2026-01-01T00:00:00Z","value":148,"status":"above"},{"t":"2026-02-01T00:00:00Z","value":138,"status":"above"},{"t":"2026-03-01T00:00:00Z","value":128,"status":"in-range"}],
        "beforeAfter":{"present":true,"before":{"mean":147.5,"count":6,"from":"2025-12-15","to":"2026-01-14"},"after":{"mean":131.2,"count":9,"from":"2026-01-16","to":"2026-03-01"},"delta":{"mean":-16.3,"pct":-11.1}},
        "levelShift":{"present":true,"at":"2026-01-20T00:00:00Z","nearStart":true}}],
        "adherence":[{"date":"2026-02-01","rate":100,"taken":1,"missed":0},{"date":"2026-02-02","rate":0,"taken":0,"missed":1}],
        "overrideOptions":{"metrics":[{"key":"PULSE","label":"Pulse"}],"biomarkers":[{"id":"bio-ldl","label":"LDL","unit":"mg/dL"}]}}"""

    @Test
    fun `the whole answer is read, days and moments alike`() = onMain {
        server.answer = { Answer.data(pinned) }
        val efficacy = checkNotNull(repo.efficacy(medicationID = "med-1"))
        assertTrue(efficacy.eligible && efficacy.resolution.isOverride)
        assertTrue(efficacy.markers.start != null)
        assertEquals(listOf("5 mg"), efficacy.markers.doseChanges.map { it.label })
        assertTrue(efficacy.markers.pauses.single().to != null)
        val target = efficacy.targets.single()
        assertEquals(3, target.series.size)
        assertEquals(-16.3, target.beforeAfter.delta?.mean ?: 0.0, 0.0)
        assertEquals(1 to 1, efficacy.adherence.sumOf { it.taken } to efficacy.adherence.sumOf { it.missed })
        assertEquals("bio-ldl", efficacy.overrideOptions.biomarkers.single().id)
    }

    @Test
    fun `one that is not eligible is read and says why`() = onMain {
        server.answer = {
            Answer.data(
                """{"medicationId":"med-2","medicationName":"Ibuprofen","eligible":false,"reason":"one_shot","startsOn":null,"resolution":{"tier":"none","cls":null},"windowDays":180,"minWeeksPerSide":4,
                "markers":{"start":null,"startSource":null,"doseChanges":[],"pauses":[]},"targets":[],"adherence":[],"overrideOptions":{"metrics":[],"biomarkers":[]}}""",
            )
        }
        val efficacy = checkNotNull(repo.efficacy(medicationID = "med-2"))
        assertFalse(efficacy.eligible)
        assertEquals("one_shot", efficacy.reason)
    }

    @Test
    fun `no route, a refusal and an answer of another shape are nothing, never an error`() = onMain {
        for (answer in listOf(Answer(404), Answer(422), Answer(500), Answer.data("[]"))) {
            server.answer = { answer }
            assertNull(repo.efficacy(medicationID = "med-1"))
        }
    }

    @Test
    fun `a target is set and let go with a PUT`() = onMain {
        server.answer = { Answer.data("""{"ok":true,"cleared":false}""") }
        assertEquals(false, repo.setEfficacyTarget("med-1", EfficacyTargetSelection.Metric("PULSE")).cleared)
        server.answer = { Answer.data("""{"ok":true,"cleared":true}""") }
        assertEquals(true, repo.setEfficacyTarget("med-1", EfficacyTargetSelection.Clear).cleared)
    }
}
