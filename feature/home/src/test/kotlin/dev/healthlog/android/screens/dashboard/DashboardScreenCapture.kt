package dev.healthlog.android.screens.dashboard

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.healthlog.android.designsystem.HLScoreRingTone
import dev.healthlog.android.designsystem.HLSyncActivityGlyph
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.models.SleepRatingLevel
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.discardUnsent
import dev.healthlog.android.screens.HomeCapture
import dev.healthlog.android.screens.HomeStack
import dev.healthlog.android.screens.HomeWorld
import dev.healthlog.android.screens.insights.bloodpressureweek.BloodPressureWeekStartResult
import dev.healthlog.android.screens.insights.bloodpressureweek.BloodPressureWeekStartSheet
import dev.healthlog.android.screens.tap
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.screens.waitForText
import dev.healthlog.android.stores.SyncAttention
import dev.healthlog.android.stores.SyncSlotGlyph
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import dev.healthlog.android.widgetshared.MedicationDosePhase
import java.util.UUID
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.encodeUtf8
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The start page in its states. The time is Monday, 30 November 2026, 10:41. */
class DashboardScreenCapture(variant: CaptureVariant) : HomeCapture(variant) {
    private fun page(name: String, world: HomeWorld = HomeWorld(), before: ComposeContentTestRule.(HomeWorld) -> Unit = {}) =
        screen(name, world, content = { HomeStack(it.container) }) { shown ->
            if (shown.mode != HomeWorld.Mode.silent) {
                val overview = shown.container.overview
                waitFor { overview.dashboardStore.let { !it.isLoading && (it.summary != null || it.error != null) } }
                waitFor { overview.dailyDigestStore.let { it.hasLoadedOnce && !it.isLoading } }
                settle()
            }
            before(shown)
        }

    /** What is asked, the scores, the tiles. */
    @Test
    fun home() = page("dashboard") { waitForTag("dashboard.scores") }

    @Test
    fun tiles() = page("dashboard-tiles") {
        waitForTag("dashboard.scores")
        onNodeWithTag("dashboard.quickAction.customize").performScrollTo()
    }

    /** While an entry is given up the page says so, and a tap leads to the card that lists it. */
    @Test
    fun unsentEntries() = page("dashboard-unsent-entries", HomeWorld().apply { holdUnsent() }) { waitForTag("home.unsentEntries") }

    @Test
    fun `the line about unsent entries leads to the server page and goes with the last one`() {
        val world = HomeWorld()
        val id = world.holdUnsent()
        drive({ HomeStack(world.container) }) {
            waitForTag("home.unsentEntries")
            onNode(hasText(localized("daily.action.open")) and hasAnyAncestor(hasTestTag("home.unsentEntries"))).performScrollTo().performClick()
            waitForText("server")
            runBlocking { world.container.outboxReplay.discardUnsent(id) }
            onNodeWithTag("BackButton").performClick()
            waitForTag("dashboard.scores")
            waitFor { onAllNodesWithTag("home.unsentEntries").fetchSemanticsNodes().isEmpty() }
        }
        world.close()
    }

    private fun HomeWorld.holdUnsent(): UUID = runBlocking {
        val row = OutboxQueue.Operation(
            kind = OutboxKind.takeMedication, lastError = "parked:refused",
            payload = """{"entry":{"medicationId":"med-1","scheduledFor":"2026-11-30T07:00:00Z","takenAt":"2026-11-30T07:05:00Z","skipped":false}}""".encodeUtf8(),
        )
        container.outbox.enqueue(row)
        row.id
    }

    /** A server with the morning and without the asks. */
    @Test
    fun morning() = page("dashboard-morning", HomeWorld(HomeWorld.Mode.morning)) { waitForTag("dashboard.morning.toDo") }

    /** A server from before the morning. */
    @Test
    fun older() = page("dashboard-older", HomeWorld(HomeWorld.Mode.older)) { waitForTag("today.hero.facts") }

    @Test
    fun empty() = page("dashboard-empty", HomeWorld(HomeWorld.Mode.empty))

    @Test
    fun loading() = page("dashboard-loading", HomeWorld(HomeWorld.Mode.silent)) { waitForTag("dashboard.skeleton") }

    @Test
    fun error() = page("dashboard-error", HomeWorld(HomeWorld.Mode.broken))

    /** The connection went after the first answer: what was read stands. */
    @Test
    fun offline() = page("dashboard-offline") { world ->
        waitForTag("dashboard.scores")
        world.goOffline()
        runBlocking { world.container.overview.dashboardStore.refresh(force = true) }
        settle()
    }

    /** Opened in the morning without a connection: the tiles of yesterday with their time, and no doses. */
    @Test
    fun offlineStart() = page("dashboard-offline-last-values", HomeWorld(HomeWorld.Mode.older, isFull = true).apply { layout = layout.replace("\"todayCardVisible\":true", "\"todayCardVisible\":false").replace("\"widgets\":[", "\"widgets\":[$DOSES_TILE,") }) { world ->
        waitForTag("dashboard.complianceRing.tap")
        world.goOffline()
        HLClock.hold(HLClock.now().plusSeconds(21 * 3600), HLClock.zone())
        // The request itself goes on waiting for a network.
        Task { world.container.overview.dashboardStore.refresh() }
        waitForTag("metric.storedState")
        settle()
        assertEquals("yesterday's doses", 0, onAllNodesWithTag("dashboard.complianceRing.tap").fetchSemanticsNodes().size)
        onNodeWithTag("metric.storedState").performScrollTo()
    }

    /** No connection from the first moment on, and requests that wait for one: nothing is on its way, so no outline says so. */
    @Test
    fun offlineFromTheStart() = page("dashboard-offline-start", HomeWorld(HomeWorld.Mode.silent)) { world ->
        waitForTag("dashboard.scores.skeleton")
        world.container.backendAvailability.start(world.container.reachability)
        world.goOffline()
        waitForTag("dashboard.todayHero.error")
        for (outline in listOf("dashboard.scores.skeleton", "dashboard.skeleton")) assertEquals(outline, 0, onAllNodesWithTag(outline).fetchSemanticsNodes().size)
    }

    /** The outline of the scores takes the room of the scores: what stands below does not move when they come. */
    @Test
    fun scoresTakeThePlaceOfTheirOutline() {
        val tiles = listOf(TodayScoreTile.Score.health, TodayScoreTile.Score.sleep, TodayScoreTile.Score.readiness).map {
            TodayScoreTile(it, "Score", "Score", "78", 0.78, HLScoreRingTone.Neutral, isStale = false, lastValueLine = null, href = null, spokenBase = "Score")
        }
        val heights = mutableMapOf<String, Int>()
        drive({
            Column {
                Box(Modifier.onSizeChanged { heights["outline"] = it.height }) { TodayScoreRowSkeleton() }
                Box(Modifier.onSizeChanged { heights["scores"] = it.height }) { TodayScoreRow(tiles, onOpen = {}) }
            }
        }) { waitForIdle() }
        assertEquals(heights["scores"], heights["outline"])
    }

    /** The saved order comes after the values. The tiles wait for it, so none changes its place. */
    @Test
    fun tilesStandStillFromTheFirstMoment() {
        val order = CountDownLatch(1)
        val world = HomeWorld(isFull = true) { path, _ ->
            if (path == "/api/dashboard/snapshot" || path == "/api/dashboard/widgets") order.await()
            null
        }
        fun ComposeContentTestRule.kinds() = onAllNodes(SemanticsMatcher("a tile") { "dashboard.tile." in it.config.getOrNull(SemanticsProperties.TestTag).orEmpty() })
            .fetchSemanticsNodes().sortedWith(compareBy({ it.positionInRoot.y }, { it.positionInRoot.x })).map { it.config[SemanticsProperties.TestTag] }
        drive({ HomeStack(world.container) }) {
            try {
                waitFor { world.container.overview.dashboardStore.summary != null }
                mainClock.advanceTimeBy(500)
                val early = kinds()
                order.countDown()
                waitFor { world.container.overview.run { dailyBriefingStore.snapshotBriefing != null && dashboardLayoutStore.lastUpdatedAt != null } }
                waitFor { kinds().isNotEmpty() }
                assertEquals("tiles before their order was known", emptyList<String>(), early)
                assertEquals(listOf("dashboard.tile.bloodPressure", "dashboard.tile.weight"), kinds().take(2))
            } finally {
                order.countDown()
                world.close()
            }
        }
    }

    /** A server that never says the order does not keep the values back. */
    @Test
    fun tilesDoNotWaitForever() {
        val never = CountDownLatch(1)
        val world = HomeWorld { path, _ ->
            if (path == "/api/dashboard/snapshot") never.await()
            null
        }
        drive({ HomeStack(world.container) }) {
            try {
                waitForTag("dashboard.tile.weight")
            } finally {
                never.countDown()
                world.close()
            }
        }
    }

    /** More to do than the card shows at once. */
    @Test
    fun toDo() = page("dashboard-to-do", HomeWorld(HomeWorld.Mode.morning, isFull = true)) { tap("dashboard.morning.toDo.more") }

    /** The closed row in the saved order, with the way to all values. */
    @Test
    fun tileRow() = page("dashboard-tile-row", HomeWorld(HomeWorld.Mode.morning, isFull = true).apply { layout = layout.replace("\"tilesExpanded\":true", "\"tilesExpanded\":false") }) {
        waitForTag("dashboard.tiles.allValues")
        settle()
        onNodeWithTag("dashboard.tiles.allValues").performScrollTo()
    }

    /** Without the card at the top: the notifications of the watch, the hint of the rules, the ring of the doses. */
    @Test
    fun cards() = page("dashboard-cards", HomeWorld(HomeWorld.Mode.older, isFull = true).apply { layout = layout.replace("\"todayCardVisible\":true", "\"todayCardVisible\":false").replace("\"widgets\":[", "\"widgets\":[$DOSES_TILE,") }) {
        waitForTag("dashboard.rhythmEvents.tile")
        waitForTag("dashboard.complianceRing.tap")
        tap("dashboard.highlight.toggle")
    }

    /** Entries that were given up, and what the sync says about them. */
    @Test
    fun sync() = page("dashboard-sync") { world ->
        waitForTag("dashboard.scores")
        world.container.syncStateStore.noteDeadLettered(2)
        settle()
        tap(HLSyncActivityGlyph.identifier(SyncSlotGlyph.Attention(SyncAttention.FailedWrites(2))))
        waitForTag("sync.panel")
        settle()
    }

    /** An answer about the night the server refused. */
    @Test
    fun sleepRating() = page("dashboard-sleep-rating") { world ->
        waitForTag("dashboard.scores")
        settle()
        onAllNodesWithText(localized("daily.action.answer"))[0].performScrollTo().performClick()
        waitForTag("sleep.rating.askSheet")
        world.writeStatus = 422
        onNodeWithTag("sleep.rating.face.${SleepRatingLevel.poor.rawValue}").performClick()
        waitForTag("sleep.rating.error")
        settle()
    }

    /** Nothing planned today. */
    @Test
    fun intakesEmpty() = screen("dashboard-intakes-empty", HomeWorld(HomeWorld.Mode.empty), content = { world ->
        Sheet(true, {}) { AnstehendeEinnahmenSheet(world.container.medicationsStore) }
    }) { waitForTag("dashboard.intakesSheet.empty") }

    /** One overdue, one to come, one taken late: the words that warn stand in the colour that warns, and each open row says whose dose it records. */
    @Test
    fun intakesOverdue() {
        val name = "dashboard-intakes-overdue"
        val world = HomeWorld().apply { lisIsLate = true }
        // The server resolves the state of a dose, as its version says.
        MedicationCapabilities.record(MedicationCapability.entries.toSet(), UserDefaults.standard)
        screen(name, world, content = {
            LaunchedEffect(Unit) { it.container.medicationsStore.load() }
            Sheet(true, {}) { AnstehendeEinnahmenSheet(it.container.medicationsStore) }
        }) {
            waitForTag("dashboard.intakesSheet.row.t-nap-1")
            waitForText(localized("dashboard.intakesSheet.subtitle.count", 2, 3))
            settle()
            val open = onNodeWithTag("dashboard.intakesSheet.row.t-nap-1").fetchSemanticsNode().config
            // A screen reader says the description and leaves out the texts below it.
            val said = open[SemanticsProperties.ContentDescription].single()
            assertTrue(said, said.startsWith("Naproxen, 250 mg, ") && MedicationDosePhase.overdue.title in said)
            assertEquals(Role.Button to localized("Mark as taken"), open[SemanticsProperties.Role] to open[SemanticsActions.OnClick].label)
            assertTrue(SemanticsActions.OnClick !in onNodeWithTag("dashboard.intakesSheet.row.t-lis").fetchSemanticsNode().config)
            assertEquals("one stop for each open dose", 0, onAllNodesWithTag("dashboard.intakesSheet.action.t-nap-1").fetchSemanticsNodes().size)
        }
    }

    /** The tap of a finger on the ring and that of a screen reader on the row are the same dose. */
    @Test
    fun intakesMarked() {
        val world = HomeWorld()
        MedicationCapabilities.record(MedicationCapability.entries.toSet(), UserDefaults.standard)
        screen("dashboard-intakes-marked", world, content = {
            LaunchedEffect(Unit) { it.container.medicationsStore.load() }
            Sheet(true, {}) { AnstehendeEinnahmenSheet(it.container.medicationsStore) }
        }) {
            waitForText(localized("dashboard.intakesSheet.subtitle.count", 2, 3))
            settle()
            onNodeWithTag("dashboard.intakesSheet.action.t-nap-1", useUnmergedTree = true).performClick()
            waitFor { world.asked.any { it.method != "GET" && it.path.startsWith("/api/medications") } }
            waitForText(localized("dashboard.intakesSheet.subtitle.count", 1, 3))
            settle()
        }
    }

    /** The start of a week of blood pressure, which the server refused. */
    @Test
    fun bloodPressureWeek() = screen("dashboard-blood-pressure-week", content = {
        Sheet(true, {}) { BloodPressureWeekStartSheet { _, _ -> BloodPressureWeekStartResult.refused } }
    }) {
        waitForTag("bpWeek.startSheet")
        onNodeWithTag("hl.sheet.confirm").performClick()
        waitFor { onAllNodesWithContentDescription(localized("Error: %@", localized("Save failed. Please try again."))).fetchSemanticsNodes().isNotEmpty() }
        settle()
    }

    private companion object {
        const val DOSES_TILE = """{"id":"medications","order":-1,"visible":true,"tileVisible":true}"""
    }

    /** The doses of today, from the ask. */
    @Test
    fun intakes() = page("dashboard-intakes", HomeWorld(HomeWorld.Mode.morning)) {
        waitForTag("dashboard.morning.toDo.row")
        settle()
        onAllNodesWithTag("dashboard.morning.toDo.row")[0].performScrollTo().performClick()
        waitForIdle()
    }
}
