package dev.healthlog.android.screens.insights

import dev.healthlog.android.screens.insights.sub.ScoreRingTileLabel
import org.junit.Assert.assertEquals
import org.junit.Test

/** The name under a ring breaks between words and never inside one. */
class ScoreRingTileLabelTests {
    @Test
    fun `a single word keeps one line`() {
        for (title in listOf("Gesundheitsscore", "Bereitschaft", "Schlafscore", "Gezondheidsscore", " Schlafscore ")) assertEquals(title, 1, ScoreRingTileLabel.lineLimit(title))
    }

    @Test
    fun `several words may wrap at a space`() {
        for (title in listOf("Health score", "Cardio Fitness", "Sleep score")) assertEquals(title, 2, ScoreRingTileLabel.lineLimit(title))
    }
}
