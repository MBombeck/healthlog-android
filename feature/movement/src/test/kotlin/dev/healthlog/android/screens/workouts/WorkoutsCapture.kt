package dev.healthlog.android.screens.workouts

import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.screens.MovementCapture
import dev.healthlog.android.screens.MovementStack
import dev.healthlog.android.screens.MovementWorld
import dev.healthlog.android.screens.insights.sub.InsightsWorkoutsPage
import dev.healthlog.android.screens.press
import dev.healthlog.android.screens.show
import dev.healthlog.android.screens.showText
import dev.healthlog.android.screens.tap
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.workoutsStore
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.util.localized
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.junit.Test

/** The workouts and one of them, in every state. */
class WorkoutsCapture(variant: CaptureVariant) : MovementCapture(variant) {
    private fun list(name: String, world: MovementWorld = MovementWorld(), before: ComposeContentTestRule.(MovementWorld) -> Unit) = page(name, MoreRoute.workouts, world, before)

    private fun detail(name: String, id: String = "run", world: MovementWorld = MovementWorld(), before: ComposeContentTestRule.(MovementWorld) -> Unit) = list(name, world) {
        tap("workouts.row.$id")
        waitForTag("workout.duration")
        before(it)
    }

    @Test
    fun list() {
        list("workouts") { waitForTag("workouts.summary") }
    }

    /** A server before the summary, the filters and the deletion. */
    @Test
    fun olderServer() {
        list("workouts-older-server", MovementWorld(features = emptyList())) { waitForTag("workouts.row.run") }
    }

    @Test
    fun loading() {
        list("workouts-loading", MovementWorld(MovementWorld.Mode.silent)) { world -> waitFor { world.container.workoutsStore.isLoading } }
    }

    @Test
    fun empty() {
        list("workouts-empty", MovementWorld(MovementWorld.Mode.empty)) { waitForTag("workouts.empty") }
    }

    @Test
    fun failed() {
        list("workouts-failed", MovementWorld(MovementWorld.Mode.broken)) { world -> waitFor { world.container.workoutsStore.error != null } }
    }

    @Test
    fun nextPageFailed() {
        val server = MovementWorld().apply { total = 60; nextPage = MovementWorld.Mode.broken }
        list("workouts-next-page-failed", server) { world ->
            waitForTag("workouts.row.run")
            // The page asks once its end is in view; with large text that is far down.
            runOnUiThread { MainScope().launch { world.container.workoutsStore.loadNextPage() } }
            waitFor { world.container.workoutsStore.loadMoreError != null }
            show("workouts.paging.retry")
        }
    }

    @Test
    fun nextPageLoading() {
        val world = MovementWorld().apply { total = 60; nextPage = MovementWorld.Mode.silent }
        list("workouts-next-page-loading", world) {
            waitForTag("workouts.row.run")
            show("workouts.paging.loading")
        }
    }

    /** The chosen sport is gone by the time the list comes. */
    @Test
    fun noMatches() {
        list("workouts-no-matches") { world ->
            // The page may be shown a second time with the sport still chosen.
            if (world.mode != MovementWorld.Mode.empty) {
                waitForTag("workouts.row.run")
                world.mode = MovementWorld.Mode.empty
                runOnUiThread { MainScope().launch { world.container.workoutsStore.setSportType("running") } }
            }
            waitForTag("workouts.filter.noMatches")
        }
    }

    @Test
    fun settings() {
        list("workouts-settings") {
            waitForTag("workouts.summary")
            press("workouts.settings")
            waitForTag("workouts.settings.summary")
        }
    }

    @Test
    fun run() {
        detail("workout-run") { waitForTag("workout.route") }
    }

    @Test
    fun runFigures() {
        detail("workout-run-figures") { show("workout.performance") }
    }

    @Test
    fun runZones() {
        detail("workout-run-zones") { show("workout.hr") }
    }

    @Test
    fun runRoute() {
        detail("workout-run-route") { show("workout.route") }
    }

    @Test
    fun runEnd() {
        detail("workout-run-end") {
            // The row stands before the answer. What the answer adds above it pushes it off the page again.
            waitForTag("workout.route")
            waitForTag("workout.hr")
            showText(localized("Data source"))
        }
    }

    /** No curve, no way and no figures of a watch. */
    @Test
    fun yoga() {
        detail("workout-yoga", id = "yoga", world = MovementWorld(features = ServerFeatureKey.entries - ServerFeatureKey.workoutsDeleteAnySource)) { world -> waitFor { world.asked.any { it.path == "/api/workouts/yoga" } } }
    }

    @Test
    fun menu() {
        detail("workout-menu") {
            waitForTag("workout.route")
            press("workouts.detail.menu")
            waitForMenu()
        }
    }

    @Test
    fun insightsPage() {
        insights("insights-workouts") { waitForTag("insights.workouts.row.run") }
    }

    /** With the way to the health data of the phone. */
    @Test
    fun insightsPageEmpty() {
        insights("insights-workouts-empty", MovementWorld(MovementWorld.Mode.empty)) { waitForTag("insights.workouts.empty.sync") }
    }

    @Test
    fun insightsPageFailed() {
        insights("insights-workouts-failed", MovementWorld(MovementWorld.Mode.broken)) { world -> waitFor { world.container.workoutsStore.error != null } }
    }

    @Test
    fun insightsPageLoading() {
        insights("insights-workouts-loading", MovementWorld(MovementWorld.Mode.silent)) { world -> waitFor { world.container.workoutsStore.isLoading } }
    }

    private fun insights(name: String, world: MovementWorld = MovementWorld(), before: ComposeContentTestRule.(MovementWorld) -> Unit) =
        shown(name, world, { MovementStack(world, Unit) { path -> InsightsWorkoutsPage(world.container.workoutsStore, openWorkout = { path += WorkoutRoute(it) }, syncHealthData = {}) } }, before)

    /** Its one entry has the word of the language and no name of its own. */
    private fun ComposeContentTestRule.waitForMenu() = waitFor { onAllNodes(isPopup()).fetchSemanticsNodes().isNotEmpty() }
}
