package dev.healthlog.android.screens

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.NutrientCode
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.screens.personalrecords.RecordPicture
import dev.healthlog.android.screens.personalrecords.enriched
import dev.healthlog.android.screens.personalrecords.recordOf
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.nutrientStore
import dev.healthlog.android.stores.workoutsStore
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.settle
import java.util.concurrent.CountDownLatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** What a tap on these pages does: which page opens and what the server is asked. */
class MovementActionsTests(private val variant: CaptureVariant) : MovementCapture(variant) {
    @Before
    fun once() = assumeTrue(variant == CaptureVariant.germanLight)

    private fun ComposeContentTestRule.waitForRequest(world: MovementWorld, text: String) = waitFor { world.asked.any { text in "$it ${it.body}" } }

    @Test
    fun `a sport is asked of the server, and the way back shows all`() = walk(MoreRoute.workouts) { world ->
        waitForTag("workouts.row.run")
        press("workouts.filter")
        showMenuItem("Radfahren")
        waitForRequest(world, "sportType=cycling")
        waitFor { world.container.workoutsStore.workouts.map { it.id } == listOf("ride") }
        press("workouts.filter")
        showMenuItem("Alle Sportarten")
        waitFor { world.container.workoutsStore.workouts.size == 8 }
    }

    @Test
    fun `the summary goes and comes with the setting`() = walk(MoreRoute.workouts) { world ->
        waitForTag("workouts.summary")
        press("workouts.settings")
        press("workouts.settings.summary")
        waitForRequest(world, "\"summary\":false")
        waitFor { onAllNodesWithTag("workouts.summary").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `a workout is deleted after a question, and the list has it no more`() = walk(MoreRoute.workouts) { world ->
        tap("workouts.row.strength")
        press("workouts.detail.menu")
        showMenuItem("Löschen")
        assertFalse(world.asked.any { it.method == "DELETE" })
        pressIn(isDialog(), "Löschen")
        waitForRequest(world, "DELETE /api/workouts/strength")
        waitFor { onAllNodesWithTag("workouts.row.strength").fetchSemanticsNodes().isEmpty() && onAllNodesWithTag("workouts.row.run").fetchSemanticsNodes().isNotEmpty() }
    }

    /** The page is gone by then, so its `dismiss()` has nothing to close. */
    @Test
    fun `going back while a workout is still being deleted leaves the page below open`() {
        val answer = CountDownLatch(1)
        walk(MoreRoute.nutrients, MovementWorld().apply { deletion = answer }) { world ->
            val path = world.container.appRouter.morePath
            runOnIdle { path += MoreRoute.workouts }
            tap("workouts.row.strength")
            press("workouts.detail.menu")
            showMenuItem("Löschen")
            pressIn(isDialog(), "Löschen")
            waitForRequest(world, "DELETE /api/workouts/strength")
            press("BackButton")
            waitFor { path.toList() == listOf(MoreRoute.workouts) }
            answer.countDown()
            waitFor { world.container.workoutsStore.workouts.none { it.id == "strength" } }
            settle()
            assertEquals(listOf(MoreRoute.workouts), path.toList())
        }
    }

    @Test
    fun `every page goes back to the one before it`() = walk(MoreRoute.nutrients) { world ->
        val path = world.container.appRouter.morePath
        tap("nutrients.energyBalance.row")
        waitForTag("nutrients.energyBalance.headline")
        press("BackButton")
        waitFor { path.isEmpty() }
        tap("nutrients.row.magnesium")
        waitForTag("nutrients.detail.personalTarget.progress")
        press("BackButton")
        waitFor { path.isEmpty() }
    }

    @Test
    fun `an older server offers neither filter nor deletion`() = walk(MoreRoute.workouts, MovementWorld(features = emptyList())) { world ->
        waitForTag("workouts.row.run")
        for (tag in listOf("workouts.filter", "workouts.settings", "workouts.summary")) assertTrue(tag, onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty())
        tap("workouts.row.run")
        waitForTag("workout.duration")
        assertTrue(onAllNodesWithTag("workouts.detail.menu").fetchSemanticsNodes().isEmpty())
        assertFalse(world.asked.any { "module-list-layout" in it.path || "activity/calendar" in it.path })
    }

    @Test
    fun `a glass of water is sent once`() = walk(MoreRoute.nutrients) { world ->
        tap("nutrients.water.add.300")
        waitForRequest(world, "POST /api/nutrients/water")
        assertEquals(1, world.asked.count { it.method == "POST" && it.path == "/api/nutrients/water" })
        assertTrue(world.asked.first { it.path == "/api/nutrients/water" }.body.contains("300"))
    }

    @Test
    fun `a nutrient opens its page, and an own target is kept`() = walk(MoreRoute.nutrients) { world ->
        tap("nutrients.row.magnesium")
        waitForTag("nutrients.detail.personalTarget.progress")
        press("nutrients.detail.personalTarget.edit")
        waitForTag("nutrients.target.editor.value")
        onNodeWithTag("nutrients.target.editor.value").performTextReplacement("400")
        press("hl.sheet.confirm")
        waitForRequest(world, "PATCH /api/nutrients/targets")
        waitFor { world.container.nutrientStore.personalTarget(NutrientCode.magnesium)?.value == 400.0 }
    }

    @Test
    fun `the module can be switched on where its list would be`() = walk(MoreRoute.nutrients, MovementWorld(nutrition = false)) { world ->
        press("nutrients.optIn.enable")
        waitFor { world.asked.any { it.method != "GET" && "nutrients" in it.body } }
    }

    @Test
    fun `a record opens the page of its measure`() = walk(MoreRoute.personalRecords) { world ->
        waitFor { onAllNodesWithContentDescription("Gewicht", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithContentDescription("Gewicht:", substring = true).onFirst().performScrollTo().performClick()
        waitFor { world.openedMetrics == listOf(MetricKind.weight) }
    }

    /** Before the drawing the layer is empty, and an empty layer has no picture. */
    @Test
    fun `the shared picture is the drawn square and not an empty one`() {
        var picture: Bitmap? = null
        drive({ RecordPicture(enriched(recordOf(value = 72.4), MetricKind.weight), UnitPreferences.standard) { picture = it } }) {
            waitForIdle()
            onRoot().captureToImage()
            waitFor { picture != null }
        }
        val drawn = checkNotNull(picture).copy(Bitmap.Config.ARGB_8888, false)
        assertEquals(1080 to 1080, drawn.width to drawn.height)
        // The run of colour lets some of what is behind through, as on iOS.
        assertTrue(Color.alpha(drawn.getPixel(540, 540)) > 0)
    }

    @Test
    fun `a page that failed asks again`() = walk(MoreRoute.achievements, MovementWorld(MovementWorld.Mode.broken)) { world ->
        waitFor { world.container.overview.achievementsStore.error != null }
        world.mode = MovementWorld.Mode.filled
        waitForTag("hl.errorBanner")
        val actions = onAllNodesWithTag("hl.errorBanner").onFirst().fetchSemanticsNode().config[SemanticsActions.CustomActions]
        runOnIdle { actions.first().action() }
        waitForTag("achievements.badge.bp-green-30")
    }

    private fun ComposeContentTestRule.showMenuItem(text: String) = pressIn(isPopup(), text)

    /** Only in the menu or in the question: the page behind it may have the same word. */
    private fun ComposeContentTestRule.pressIn(window: SemanticsMatcher, text: String) {
        val entry = hasText(text) and hasClickAction() and hasAnyAncestor(window)
        waitFor { onAllNodes(entry).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(entry).onFirst().performClick()
        waitForIdle()
    }
}
