package dev.healthlog.android.screens.lifecircumstances

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import dev.healthlog.android.screens.HealthRecordCapture
import dev.healthlog.android.screens.HealthRecordWorld
import dev.healthlog.android.screens.show
import dev.healthlog.android.screens.tap
import dev.healthlog.android.screens.touch
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.CapturedScreen
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Test

/** The answers about the life of a person, section by section, and the questionnaire about alcohol. */
class LifeCircumstancesCapture(private val variant: CaptureVariant) : HealthRecordCapture(variant) {
    private val route = MoreRoute.lifeCircumstances

    @Test
    fun answered() {
        page("life", route) { waitForTag("life.section.tobacco") }
    }

    @Test
    fun unanswered() {
        page("life-empty", route, HealthRecordWorld(HealthRecordWorld.Mode.empty)) { waitForTag("life.section.tobacco") }
    }

    @Test
    fun failed() {
        page("life-failed", route, HealthRecordWorld(HealthRecordWorld.Mode.broken)) { waitForTag("life.loadFailed") }
    }

    @Test
    fun off() {
        page("life-off", route, HealthRecordWorld(HealthRecordWorld.Mode.off)) { waitForTag("life.disabled") }
    }

    private fun section(key: String, end: String? = null, name: String = "life-$key"): CapturedScreen = page(name, route) {
        tap("life.section.$key.header")
        show(end ?: "life.section.$key.header")
    }

    @Test
    fun tobacco() {
        section("tobacco")
    }

    @Test
    fun activity() {
        section("activity")
    }

    @Test
    fun work() {
        val screen = section("work")
        if (variant == CaptureVariant.germanLargestFont) return
        val (first, second) = listOf("situation", "nature").map { name -> screen.elements.single { it.id == "life.work.$name" }.frame }
        // Two lines as high as their menu: the stack gives 12, and the space under the section 12 more to each of its elements.
        assertEquals(first.height + 24, second.y - first.y, 4.0)
    }

    @Test
    fun habits() {
        val screen = section("habits")
        if (variant != CaptureVariant.germanLight) return
        val field = screen.elements.single { it.id == "life.habits.caffeine" }
        assertEquals("beside its label the field has its least width", 72.0, field.frame.width, 0.4)
        assertEquals("the label takes the rest and one line", 1, screen.texts.single { it.text == localized("life.field.caffeineDrinksPerDay") }.lines)
    }

    @Test
    fun goals() {
        section("goals")
    }

    /** At the largest size the questions stand below the screen. */
    @Test
    fun lastQuestions() {
        section("habits", end = "life.habits.latestCaffeine", name = "life-habits-end")
    }

    @Test
    fun advanced() {
        page("life-work-advanced", route) {
            tap("life.section.work.header")
            touch("life.section.work.advanced")
            show("life.section.work.aiShift")
        }
    }

    @Test
    fun quitMonth() {
        page("life-tobacco-month", route) {
            tap("life.section.tobacco.header")
            tap("life.tobacco.quitMonth")
            show("life.tobacco.quitMonth.clear")
        }
    }

    @Test
    fun alcoholResult() {
        section("alcohol", end = "life.auditC.result")
    }

    /** A switch that could not be stored says so above the answers. */
    @Test
    fun notice() {
        page("life-notice", route) { world ->
            tap("life.section.tobacco.header")
            tap("life.section.tobacco.advanced")
            show("life.section.tobacco.ai")
            world.mode = HealthRecordWorld.Mode.broken
            tap("life.section.tobacco.ai")
            show("life.notice")
        }
    }

    @Test
    fun alcoholForm() {
        page("life-alcohol-form", route, HealthRecordWorld(HealthRecordWorld.Mode.empty)) {
            tap("life.section.alcohol.header")
            tap("life.auditC.start")
            tap("life.auditC.item.0.option.2")
            val answer = onAllNodesWithText("Manchmal", useUnmergedTree = true).onFirst().fetchSemanticsNode().config[SemanticsProperties.Text].single()
            assertEquals("an answer is read in the language of the questionnaire", "de", answer.spanStyles.single().item.localeList?.first()?.language)
            show("life.auditC.item.0")
        }
    }

    @Test
    fun screening() {
        page("life-screening", route) { show("life.screening") }
    }
}
