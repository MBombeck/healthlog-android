package dev.healthlog.android.screens.mood

import dev.healthlog.android.designsystem.HLSheetBar
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.ServerMoodLevel
import dev.healthlog.android.util.HLError
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The face is saved at once, the note with it only on "Done": leaving over it asks, and a refused write keeps the sheet. */
class MoodAnnotationGuardTests {
    private fun entry(note: String? = null, tagKeys: List<String> = emptyList()) =
        MoodEntry(id = "e1", mood = ServerMoodLevel.of(score = 4), tags = emptyList(), tagKeys = tagKeys, moodLoggedAt = Instant.ofEpochSecond(1_790_000_000), note = note)

    private fun holds(
        entry: MoodEntry?, note: String = "", tags: List<String> = emptyList(), tagKeys: Set<String> = emptySet(), ratings: Map<String, Int> = emptyMap(), moved: Boolean = false,
    ) = MoodScreen.holdsAnnotation(entry, note, tags, tagKeys, ratings, moved)

    @Test
    fun `before a face and with the face alone the sheet leaves at once`() {
        assertFalse(holds(null, note = "typed"))
        assertFalse(holds(entry()))
        assertFalse(holds(entry(), note = "  \n"))
        assertFalse(holds(entry(note = "Walk", tagKeys = listOf("sun")), note = "Walk", tagKeys = setOf("sun")))
    }

    @Test
    fun `a note, a tag of either kind, a rating or another date asks first`() {
        assertTrue(holds(entry(), note = "Walk in the park"))
        assertTrue(holds(entry(), tags = listOf("park")))
        assertTrue(holds(entry(), tagKeys = setOf("sun")))
        assertTrue(holds(entry(), ratings = mapOf("energy" to 3)))
        assertTrue(holds(entry(), moved = true))
        assertTrue("a deleted note is a change too", holds(entry(note = "Walk")))
        assertEquals(HLSheetBar.CloseStep.asksFirst, HLSheetBar.closeStep(isDirty = holds(entry(), note = "Walk"), isBusy = false))
    }

    @Test
    fun `only a stored or queued annotation closes the sheet`() {
        assertTrue(MoodScreen.isKept(saved = true, error = null))
        assertTrue(MoodScreen.isKept(saved = false, error = HLError.Network(HLError.Underlying.Timeout)))
        assertFalse(MoodScreen.isKept(saved = false, error = HLError.Server(status = 422, code = null, message = "")))
        assertFalse(MoodScreen.isKept(saved = false, error = null))
    }

    @Test
    fun `the first face records, another one corrects, the same one does nothing`() {
        assertEquals(MoodScreen.FaceTap.record, MoodScreen.FaceTap.of(4, open = false, saved = null))
        assertEquals(MoodScreen.FaceTap.correct, MoodScreen.FaceTap.of(4, open = true, saved = 1))
        assertEquals(MoodScreen.FaceTap.keep, MoodScreen.FaceTap.of(4, open = true, saved = 4))
        assertEquals("a level this build cannot name", MoodScreen.FaceTap.correct, MoodScreen.FaceTap.of(4, open = true, saved = null))
    }
}
