package dev.healthlog.android.screens.achievements

import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.HLAdaptiveGrid
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.models.Achievement
import dev.healthlog.android.models.AchievementFormat
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.util.localized
import java.time.Instant
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `AchievementDetailSheetTests.swift`, `AchievementGridTests.swift` and `AchievementsScreenTests.swift`. How the badges look is in the captures. */
class AchievementsScreenTests : RuleTest(Locale.GERMANY) {
    private val earned = Achievement(
        id = "intake-total-50", key = "intake-total-50", title = "Konsequent dabei", description = "50 Einnahmen erfasst.", iconName = "Pill", unlocked = true,
        unlockedAt = Instant.parse("2026-11-03T09:00:00Z"), progress = 1.0, points = 60,
    )
    private val open = Achievement(
        id = "bp-50", key = "bp-50", title = "Vitalwerte-Profi", description = "Erfasse 50 Blutdruck-Messungen.", iconName = "Heart", unlocked = false, progress = 0.42, points = 90,
        current = 21.0, target = 50.0, format = AchievementFormat.count,
    )
    private val hidden = Achievement(id = "hidden-night-owl", key = "hidden-night-owl", title = "achievements.hiddenCard.title", description = "achievements.hiddenCard.description", iconName = "HelpCircle", unlocked = false, points = 25)

    @Test
    fun `a badge says how far it is, and a secret one only that it is secret`() {
        assertTrue(AchievementMedallionButton.spoken(earned), "Konsequent dabei" in AchievementMedallionButton.spoken(earned) && "60" in AchievementMedallionButton.spoken(earned))
        val spoken = AchievementMedallionButton.spoken(open)
        assertTrue(spoken, "42" in spoken && "90" !in spoken)
        assertEquals(localized("Secret achievement"), AchievementMedallionButton.spoken(hidden))
        assertEquals(localized("Secret achievement"), AchievementDetailSheet.visibleTitle(hidden))
        assertFalse("achievements." in AchievementDetailSheet.spoken(hidden))
    }

    @Test
    fun `the page of a badge says when it was earned or that it is not yet`() {
        assertTrue("2026" in AchievementDetailSheet.status(earned))
        assertEquals(localized("Not unlocked yet"), AchievementDetailSheet.status(open))
        assertEquals(3, listOf(earned, open, hidden).map(AchievementDetailSheet::status).toSet().size)
    }

    @Test
    fun `the way so far is counted the way the badge counts`() {
        assertEquals("21 / 50", AchievementDetailSheet.absoluteProgressLabel(open))
        val days = checkNotNull(AchievementDetailSheet.absoluteProgressLabel(open.copy(format = AchievementFormat.days)))
        assertTrue(days, "21" in days && "Tage" in days)
        assertTrue("%" in checkNotNull(AchievementDetailSheet.absoluteProgressLabel(open.copy(format = AchievementFormat.percent))))
        assertNull(AchievementDetailSheet.absoluteProgressLabel(earned))
        assertNull(AchievementDetailSheet.absoluteProgressLabel(open.copy(target = 0.0)))
    }

    @Test
    fun `what is shared names the badge, and its points if it has some`() {
        assertTrue("60" in AchievementDetailSheet.shareMessage(earned) && earned.title in AchievementDetailSheet.shareMessage(earned))
        assertFalse(Regex("""\d""").containsMatchIn(AchievementDetailSheet.shareMessage(earned.copy(points = null))))
    }

    private fun columns(window: Int, size: DynamicTypeSize = DynamicTypeSize.large): Int {
        val width = minOf(HLLayout.readableWidth, window.dp) - HLLayout.pageMargin * 2
        return HLAdaptiveGrid.columns(width, AchievementGrid.minimumWidth, HLAdaptiveGrid.maximumColumns(AchievementGrid.maximumColumns, size), HLLayout.tileGap)
    }

    @Test
    fun `three badges stand side by side on a phone, four or five on a wide page`() {
        for (window in listOf(360, 375, 393, 412, 440)) assertEquals("$window", 3, columns(window))
        for (window in listOf(600, 744, 840, 1032, 1376)) assertTrue("$window", columns(window) in 4..5)
        assertEquals(2, columns(320))
        assertEquals(2, columns(440, DynamicTypeSize.accessibility1))
        assertEquals(1, columns(440, DynamicTypeSize.accessibility3))
    }
}
