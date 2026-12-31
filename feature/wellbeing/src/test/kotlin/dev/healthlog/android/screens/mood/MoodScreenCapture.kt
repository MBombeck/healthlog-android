package dev.healthlog.android.screens.mood

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.screens.WellbeingCapture
import dev.healthlog.android.screens.WellbeingStack
import dev.healthlog.android.screens.WellbeingWorld
import dev.healthlog.android.screens.tap
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.screens.waitForText
import dev.healthlog.android.stores.WellbeingRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.localized
import org.junit.Test

/** The sheet with the five faces, the page of the mood, its history and its tags. */
class MoodScreenCapture(variant: CaptureVariant) : WellbeingCapture(variant) {
    private fun sheet(name: String, before: ComposeContentTestRule.(WellbeingWorld) -> Unit) = screen(name, content = { MoodSheet(it) }) { world ->
        waitForTag("mood.face.5")
        waitFor { !world.container.moodStore.isLoading }
        before(world)
    }

    @Composable
    private fun MoodSheet(world: WellbeingWorld) = with(world.container) { Sheet(true, onDismiss = {}) { MoodScreen(moodStore, moodTagCatalogStore, moodTagManagementStore) } }

    private fun page(name: String, world: WellbeingWorld = WellbeingWorld(), before: ComposeContentTestRule.(WellbeingWorld) -> Unit) =
        screen(name, world, content = { WellbeingStack(it.container, null) }, before)

    private fun filledPage(name: String, before: ComposeContentTestRule.(WellbeingWorld) -> Unit = {}) = page(name) { world ->
        waitForTag("insights.mood.showAll")
        waitFor { world.container.moodRelationsStore.hasSettledOnce && world.container.moodStore.dailySeries != null && !world.container.moodStore.isLoading }
        // The names of the tags change how high the cards are, and a page that scrolls before they are there stops elsewhere.
        waitFor { world.container.moodTagCatalogStore.didLoad }
        // The analysis is calculated beside the page.
        waitForText(localized("Mood calendar"))
        before(world)
    }

    private fun history(name: String, mode: WellbeingWorld.Mode = WellbeingWorld.Mode.filled, before: ComposeContentTestRule.(WellbeingWorld) -> Unit = {}) {
        val page: @Composable (WellbeingWorld) -> Unit = {
            // The page before it has read the tags.
            LaunchedEffect(Unit) { it.container.moodTagCatalogStore.load() }
            WellbeingStack(it.container, WellbeingRoute.moodHistory)
        }
        // The session is there before the server goes quiet.
        screen(name, WellbeingWorld().also { it.mode = mode }, page, before)
    }

    @Test
    fun faces() = sheet("01-mood-sheet") {}

    @Test
    fun logged() = sheet("40-mood-after") {
        tap("mood.face.4")
        waitForTag("mood.annotate.done")
    }

    @Test
    fun loggedEnd() = sheet("40-mood-after-end") {
        tap("mood.face.4")
        waitForTag("mood.annotate.done")
        settle()
        onNodeWithTag("mood.annotate.done").performScrollTo()
    }

    @Test
    fun manageTags() = sheet("16-mood-tags") { world ->
        tap("mood.face.4")
        tap("mood.annotate.manageTags")
        waitFor { world.container.moodTagManagementStore.didLoad }
    }

    @Test
    fun newTag() = sheet("16-mood-tag-edit") { world ->
        tap("mood.face.4")
        tap("mood.annotate.manageTags")
        waitFor { world.container.moodTagManagementStore.didLoad }
        onAllNodes(hasText(localized("mood.tags.manage.custom.add"))).onFirst().performScrollTo().performClick()
        waitForTag("mood.tags.edit.label.field")
    }

    /** A mood of another day: the month stands open, two weeks of it can be chosen. */
    @Test
    fun backdate() = sheet("16-mood-backdate") {
        onNode(hasContentDescription(localized("Pick date"))).performClick()
        waitForText(localized("Backdate entry"))
    }

    @Test
    fun newGroup() = sheet("16-mood-group-edit") { world ->
        tap("mood.face.4")
        tap("mood.annotate.manageTags")
        waitFor { world.container.moodTagManagementStore.didLoad }
        onAllNodes(hasText(localized("mood.tags.manage.group.add"))).onFirst().performScrollTo().performClick()
        waitForText(localized("mood.tags.manage.group.create"))
    }

    @Test
    fun page() = filledPage("16-mood-page")

    @Test
    fun pageLoading() = page("16-mood-page-loading", WellbeingWorld().apply { mode = WellbeingWorld.Mode.silent }) { waitForTag("insights.mood.loading") }

    @Test
    fun pageError() = page("16-mood-page-error", WellbeingWorld(WellbeingWorld.Mode.broken)) { waitForTag("async.list.error.retry") }

    @Test
    fun pagePatterns() = filledPage("16-mood-page-patterns") { onNodeWithTag("mood.patterns").performScrollTo() }

    @Test
    fun pageEnd() = filledPage("16-mood-page-end") { onNodeWithTag("insights.mood.showAll").performScrollTo() }

    @Test
    fun pageEmpty() = page("16-mood-page-empty", WellbeingWorld(WellbeingWorld.Mode.empty)) { waitForTag("insights.mood.empty") }

    @Test
    fun history() = history("16-mood-history") { world ->
        waitForText(localized("%lld entries", 85))
        waitFor { world.container.moodTagCatalogStore.didLoad }
    }

    @Test
    fun historyEmpty() = history("16-mood-history-empty", WellbeingWorld.Mode.empty) { waitForText(localized("No entries")) }

    @Test
    fun historyLoading() = history("16-mood-history-loading", WellbeingWorld.Mode.silent) { world -> waitFor { world.asked.any { it.path.startsWith("/api/mood-entries") } } }

    @Test
    fun historyError() = history("16-mood-history-error", WellbeingWorld.Mode.broken) { waitForTag("async.list.error.retry") }

    @Test
    fun edit() = screen(
        "16-mood-edit",
        content = { world ->
            val store = world.container.moodStore
            LaunchedEffect(Unit) { store.load() }
            Sheet(store.entries.firstOrNull(), onDismiss = {}) { EditMoodSheet(it, store, world.container.moodTagCatalogStore) {} }
        },
    ) { world -> waitFor { world.container.moodTagCatalogStore.didLoad } }
}
