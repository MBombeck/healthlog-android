package dev.healthlog.android.stores

import dev.healthlog.android.util.HLClock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** The way back stays as long as somebody needs to find it. */
@OptIn(ExperimentalCoroutinesApi::class)
class UndoCoordinatorTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val now: Instant = Instant.parse("2026-12-24T08:00:00Z")

    @Before
    fun prepare() {
        Dispatchers.setMain(main)
        HLClock.hold(now, ZoneId.of("Europe/Berlin"))
    }

    @After
    fun release() {
        HLClock.release()
        Dispatchers.resetMain()
        main.close()
    }

    @Test
    fun `somebody who needs longer gets longer, and the slot says so`() {
        val undo = UndoCoordinator(readingTime = { seconds -> seconds * 6 })
        assertEquals(30.0, undo.enqueue("Archived") {}.ttl, 0.0)
        assertEquals(now.plusSeconds(30), undo.current?.expiresAt)
        assertEquals("never shorter than the page asked for", 5.0, UndoCoordinator(readingTime = { 1.0 }).enqueue("Archived") {}.ttl, 0.0)
        undo.clearOnLogout()
    }
}
