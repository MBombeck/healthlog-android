package dev.healthlog.android.screens

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.text
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.NavigationStack
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.screens.RecordsWorld.State
import dev.healthlog.android.screens.documents.DocumentIntake
import dev.healthlog.android.screens.documents.DocumentsDestinations
import dev.healthlog.android.screens.documents.LocalDocumentIntake
import dev.healthlog.android.screens.documents.isDocumentsRoute
import dev.healthlog.android.screens.imaging.ImagingDestinations
import dev.healthlog.android.screens.imaging.isImagingRoute
import dev.healthlog.android.screens.visits.VisitsDestinations
import dev.healthlog.android.screens.visits.isVisitsRoute
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.capture
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.CapturedScreen
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.localized
import org.junit.After
import org.junit.Before
import org.robolectric.Shadows.shadowOf

/** What the captures of the vault and of the visits share: a page on its stack, a sheet over an empty page, and the taps in between. */
abstract class FiledRecordsCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    protected val path: SnapshotStateList<Any> = mutableListOf<Any>().toMutableStateList()
    private val worlds = mutableListOf<RecordsWorld>()

    @Before
    fun camera() = shadowOf(ApplicationProvider.getApplicationContext<Context>().packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)

    @After
    fun closeWorlds() = worlds.forEach { it.close() }

    protected fun world(state: State = State.many, modules: String = """"labs":true,"imaging":true,"inboundDocuments":true""", change: RecordsWorld.() -> Unit = {}): RecordsWorld = RecordsWorld(state, modules).also {
        worlds += it
        it.change()
    }

    @Composable
    private fun Destination(route: Any, container: AppContainer) {
        val open = { link: RelatedLink -> { openedAddresses += link.recordID } }
        when {
            isDocumentsRoute(route) -> DocumentsDestinations(route, container, path, open)
            isVisitsRoute(route) -> VisitsDestinations(route, container, path, open)
            isImagingRoute(route) -> ImagingDestinations(route, container, path, open)
            // The way back to where a link came from, in another module or another capture.
            else -> HLNavigationPage(onBack = { path.pop() }, title = "$route") {}
        }
    }

    protected fun page(
        name: String, route: Any, world: RecordsWorld, settled: String?, intake: DocumentIntake? = null, before: ComposeContentTestRule.() -> Unit = {},
    ): CapturedScreen = capture(name, before = {
        settled?.let { waitFor(it) }
        before()
    }) {
        CompositionLocalProvider(LocalDocumentIntake provides intake) {
            NavigationStack(path, root = { Destination(route, world.container) }) { Destination(it, world.container) }
        }
    }

    protected fun sheet(name: String, settled: String, before: ComposeContentTestRule.() -> Unit = {}, content: @Composable () -> Unit): CapturedScreen =
        capture(name, before = {
            waitFor(settled)
            before()
        }) {
            var open by remember { mutableStateOf(true) }
            Sheet(open, { open = false }) { content() }
        }

    protected fun ComposeContentTestRule.waitFor(tag: String) {
        try {
            waitUntil(TIMEOUT) {
                waitForIdle()
                onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (timeout: ComposeTimeoutException) {
            val there = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.TestTag), useUnmergedTree = true).fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag] }
            throw AssertionError("no $tag, but $there", timeout)
        }
        waitForIdle()
    }

    protected fun ComposeContentTestRule.waitForText(key: String) {
        waitUntil(TIMEOUT) {
            waitForIdle()
            onAllNodes(hasText(localized(key), substring = true) or hasContentDescription(localized(key), substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        waitForIdle()
    }

    /** On the row itself, not on the place where it stood: a late answer moves it away from under the finger. */
    protected fun ComposeContentTestRule.tap(tag: String) {
        waitFor(tag)
        val row = onAllNodesWithTag(tag, useUnmergedTree = true).onFirst()
        if (SemanticsActions.OnClick in row.fetchSemanticsNode().config) row.performSemanticsAction(SemanticsActions.OnClick) else row.performClick()
        waitForIdle()
    }

    protected fun ComposeContentTestRule.show(tag: String) {
        waitFor(tag)
        // What still arrives above the row pushes it away again.
        settle()
        onAllNodesWithTag(tag, useUnmergedTree = true).onFirst().performScrollTo()
        waitForIdle()
    }

    protected fun ComposeContentTestRule.type(tag: String, text: String) {
        waitFor(tag)
        onAllNodesWithTag(tag, useUnmergedTree = true).onFirst().performTextInput(text)
        waitForIdle()
    }

    protected fun ComposeContentTestRule.isThere(tag: String): Boolean = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    protected companion object {
        const val TIMEOUT = 60_000L
    }
}
