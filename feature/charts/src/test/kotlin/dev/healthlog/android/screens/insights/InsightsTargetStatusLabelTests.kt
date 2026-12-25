package dev.healthlog.android.screens.insights

import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.screens.insights.sub.InsightsTargetStatusLabel
import org.junit.Assert.assertEquals
import org.junit.Test

/** The class of a target in the language of the reader. */
class InsightsTargetStatusLabelTests : ScreensTest() {
    @Test
    fun `the names of the server are read in German`() {
        assertEquals("Übergewicht", InsightsTargetStatusLabel.label("Overweight"))
        assertEquals("Hypertonie Grad 1", InsightsTargetStatusLabel.label("Hypertension Grade 1"))
        assertEquals("Optimal", InsightsTargetStatusLabel.label("Optimal"))
    }

    @Test
    fun `a name it does not know stays as it came`() {
        assertEquals("Brand new category", InsightsTargetStatusLabel.label("Brand new category"))
        assertEquals("", InsightsTargetStatusLabel.label(""))
    }
}
