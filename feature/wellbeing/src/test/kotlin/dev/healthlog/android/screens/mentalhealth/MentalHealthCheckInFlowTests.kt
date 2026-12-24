package dev.healthlog.android.screens.mentalhealth

import dev.healthlog.android.models.mentalhealth.AssessmentWording
import dev.healthlog.android.models.mentalhealth.CrisisResourceFallback
import dev.healthlog.android.models.mentalhealth.MentalHealthAssessmentDTO
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.models.mentalhealth.MentalHealthTrendDTO
import dev.healthlog.android.screens.WellbeingTest
import dev.healthlog.android.screens.WellbeingWorld
import dev.healthlog.android.stores.MentalHealthStore
import dev.healthlog.android.stores.resultPoints
import dev.healthlog.android.stores.trend
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/MentalHealth/MentalHealthCheckInFlowTests.swift of iOS 1.7.3. What it reads from the source is in `MentalWellbeingCapture`. */
class MentalHealthCheckInFlowTests : WellbeingTest() {
    private val phq9 = MentalHealthInstrument.phq9
    private val crisis = CrisisResourceFallback.forLocale("de-DE")

    private fun withStore(run: (MentalHealthStore) -> Unit) {
        val world = WellbeingWorld()
        try {
            run(world.container.mentalHealthStore)
        } finally {
            world.close()
        }
    }

    private fun row(id: String, score: Int, takenAt: String, instrument: String = "PHQ9"): MentalHealthAssessmentDTO = hlJson.decodeFromString(
        """{"id":"$id","instrument":"$instrument","locale":"de","version":"1","totalScore":$score,"severityBand":"mild","item9Flagged":false,"crisisShownAt":null,"takenAt":"$takenAt","createdAt":"$takenAt"}""",
    )

    private fun result(id: String? = "new", takenAt: String? = "2026-12-13T00:00:00.000Z", serverDerived: Boolean = true, flagged: Boolean = false) = MentalHealthStore.Result(
        instrument = phq9, totalScore = 7, severityBand = "mild", actionThreshold = 10, item9Flagged = flagged, crisis = crisis.takeIf { flagged }, serverDerived = serverDerived,
        wording = AssessmentWording.validated, assessmentID = id, takenAt = takenAt,
    )

    private val trend: MentalHealthTrendDTO = hlJson.decodeFromString(
        """{"instrument":"PHQ9","n":3,"threshold":5,"higherIsBetter":false,"first":{"score":12,"takenAt":"2026-10-01T00:00:00.000Z"},"previous":{"score":11,"takenAt":"2026-11-15T00:00:00.000Z"},
            "latest":{"score":7,"takenAt":"2026-12-13T00:00:00.000Z"},"changeFromPrevious":-4,"changeFromFirst":-5,"sincePrevious":"within_threshold","sinceFirst":"improved"}""",
    )

    /** For every questionnaire and every time. */
    @Test
    fun introAlwaysFirst() = withStore { store ->
        for (instrument in MentalHealthInstrument.entries + phq9) {
            store.begin(instrument)
            assertEquals(MentalHealthStore.Phase.form, store.phase)
            assertTrue(instrument.rawValue, store.isOnIntro)
            store.startQuestions()
            assertFalse(store.isOnIntro)
            store.backToChoose()
            assertFalse(store.isOnIntro)
        }
    }

    @Test
    fun introNotes() {
        assertEquals(
            listOf("mentalHealth.wording.originalNote", "mentalHealth.disclaimer", "mentalHealth.optInNote"),
            MentalWellbeingIntro.noteKeys(phq9, translationIsUnvalidated = false),
        )
        assertEquals(
            listOf("mentalHealth.instrumentDescription.sci", "mentalHealth.wording.unvalidatedNote", "mentalHealth.disclaimer", "mentalHealth.optInNote"),
            MentalWellbeingIntro.noteKeys(MentalHealthInstrument.sci, translationIsUnvalidated = true),
        )
        // No key is left in the text.
        for (instrument in MentalHealthInstrument.entries) {
            val keys = MentalWellbeingIntro.noteKeys(instrument, translationIsUnvalidated = true) + MentalWellbeingIntro.purposeKey(instrument)
            for (key in keys) assertNotEquals(key, localized(key))
        }
        assertEquals("mentalHealth.form.disclaimer", MentalWellbeingIntro.identifier(forNoteKey = "mentalHealth.disclaimer"))
    }

    @Test
    fun whereTheSentenceStands() {
        assertEquals(
            listOf(
                MentalWellbeingForm.StemPlacement.introOnly, MentalWellbeingForm.StemPlacement.introOnly,
                MentalWellbeingForm.StemPlacement.progressHint, MentalWellbeingForm.StemPlacement.aboveQuestion,
            ),
            MentalHealthInstrument.entries.map(MentalWellbeingForm::stemPlacement),
        )
    }

    @Test
    fun progress() {
        assertEquals(3 to 9, MentalWellbeingForm.progress(step = 2, scoredCount = 9))
        assertNull(MentalWellbeingForm.progress(step = 9, scoredCount = 9))
        val text = localized("mentalHealth.progress.question %lld %lld", 3, 9)
        assertTrue(text, "3" in text && "9" in text && "mentalHealth" !in text)
        assertEquals(listOf(0.1, 1.0, 0.0), listOf(0 to 10, 9 to 10, 0 to 0).map { (step, total) -> MentalWellbeingForm.progressFraction(step, total) })
        // On only once this one is answered, and never past the last.
        assertFalse(MentalWellbeingForm.canAdvance(step = 0, answers = listOf(-1, -1), totalSteps = 2))
        assertTrue(MentalWellbeingForm.canAdvance(step = 0, answers = listOf(0, -1), totalSteps = 2))
        assertFalse(MentalWellbeingForm.canAdvance(step = 1, answers = listOf(0, 0), totalSteps = 2))
    }

    /** Back to the page before the questions loses nothing; the cross would, so it asks. */
    @Test
    fun backAndAbort() = withStore { store ->
        store.begin(MentalHealthInstrument.gad7)
        store.startQuestions()
        store.setAnswer(2, at = 0)
        store.returnToIntro()
        assertTrue(store.isOnIntro)
        assertEquals(2, store.answers.first())
        assertTrue(store.hasAnswers)
        store.backToChoose()
        assertTrue(store.answers.isEmpty())
        assertEquals(MentalHealthStore.Phase.choose, store.phase)
    }

    @Test
    fun trendLine() {
        assertEquals(trend, MentalHealthStore.trend(result(), listOf(trend)))
        assertNull(MentalHealthStore.trend(result(takenAt = "2026-12-01T00:00:00.000Z"), listOf(trend)))
        assertNull(MentalHealthStore.trend(result(serverDerived = false), listOf(trend)))
        val lines = MentalHealthTrendWording.lines(trend)
        assertEquals(listOf(MentalHealthTrendWording.Since.previous, MentalHealthTrendWording.Since.first), lines.map { it.since })
        assertEquals(-4 to MentalHealthTrendDTO.Verdict.withinThreshold, lines.first().change to lines.first().verdict)
        val text = MentalHealthTrendWording.text(lines.first())
        assertTrue(text, "−4" in text && "5" in text && "mentalHealth.trend" !in text)
        assertEquals(listOf("+", "", "−"), listOf(3, 0, -3).map(MentalHealthTrendWording::sign))
    }

    /** With the first check-in there is nothing to compare, with the second only one thing. */
    @Test
    fun trendLineCounts() {
        assertTrue(MentalHealthTrendWording.lines(trend.copy(n = 1, previous = null, changeFromPrevious = null, changeFromFirst = null, sincePrevious = null, sinceFirst = null)).isEmpty())
        assertEquals(listOf(MentalHealthTrendWording.Since.previous), MentalHealthTrendWording.lines(trend.copy(n = 2)).map { it.since })
    }

    /** The line ends on the new result, also without a server and when there was one on the same day. */
    @Test
    fun resultPoints() {
        val history = listOf(
            row("old", 11, "2026-11-15T00:00:00.000Z"),
            row("who", 60, "2026-12-01T00:00:00.000Z", instrument = "WHO5"),
            row("sameDay", 9, "2026-12-13T00:00:00.000Z"),
            row("new", 7, "2026-12-13T00:00:00.000Z"),
        )
        val points = MentalHealthStore.resultPoints(result(), history)
        assertEquals(listOf("old", "sameDay", "new"), points.map { it.id })
        assertEquals(7, points.last().score)
        assertEquals(listOf(11, 7), MentalHealthStore.resultPoints(result(id = null, takenAt = null, serverDerived = false), history.take(1)).map { it.score })
    }

    @Test
    fun resultBlocks() {
        val block = MentalWellbeingResult.Block.entries
        assertEquals(block - MentalWellbeingResult.Block.crisis, MentalWellbeingResult.blocks(result(), chartPoints = 3, hasHistory = true))
        assertEquals(listOf(MentalWellbeingResult.Block.result, MentalWellbeingResult.Block.attribution), MentalWellbeingResult.blocks(result(), chartPoints = 1, hasHistory = false))
        // Where help is stands above everything.
        assertEquals(MentalWellbeingResult.Block.crisis, MentalWellbeingResult.blocks(result(flagged = true), chartPoints = 2, hasHistory = true).first())
    }
}
