package dev.healthlog.android.services

import dev.healthlog.android.services.HealthSyncProgress.Problem
import dev.healthlog.sync.Status
import dev.healthlog.sync.SyncError
import dev.healthlog.sync.sync.Work
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the app makes of the state the sync writes down. */
class HealthConnectSyncTest {
    private val status = Status(paired = true, server = "https://health.example.org/", lastSuccessAt = null, lastError = null, lastSent = 0, backfillPending = true)

    @Test
    fun `a first import tells how much is left`() {
        val reading = HealthConnectSync.reading(status.copy(backfillDone = 7, backfillTotal = 19), Work(running = true))
        assertEquals(HealthSyncProgress(isConnected = true, isRunning = true, isFirstImport = true, done = 7, total = 19), reading)
        val through = HealthConnectSync.reading(status.copy(backfillPending = false, lastSuccessAt = 1_000), Work())
        assertFalse(through.isFirstImport || through.isRunning)
        assertEquals(Instant.ofEpochSecond(1), through.lastSuccessAt)
    }

    @Test
    fun `before somebody agreed nothing is on its way, and without a pairing nothing is connected`() {
        assertFalse(HealthConnectSync.reading(status.copy(agreed = false), Work(startsNow = true)).isFirstImport)
        val none = HealthConnectSync.reading(status.copy(paired = false), Work())
        assertFalse(none.isConnected || none.isFirstImport)
        assertTrue(HealthConnectSync.reading(status, Work(startsNow = true)).isRunning)
    }

    @Test
    fun `only what a person can settle is a problem`() {
        assertEquals(Problem.disconnected, HealthConnectSync.progressProblem(SyncError.UNAUTHORIZED))
        assertEquals(Problem.disconnected, HealthConnectSync.progressProblem(SyncError.RESTORED))
        assertEquals(Problem.notAllowed, HealthConnectSync.progressProblem(SyncError.NO_PERMISSION))
        assertEquals(Problem.noBackground, HealthConnectSync.progressProblem(SyncError.NO_BACKGROUND))
        assertEquals(Problem.healthConnectMissing, HealthConnectSync.progressProblem(SyncError.HEALTH_CONNECT_OUTDATED))
        assertEquals(Problem.appTooOld, HealthConnectSync.progressProblem(SyncError.APP_TOO_OLD))
        for (passing in SyncError.transient + SyncError.SOME_NOT_ALLOWED) assertNull(passing, HealthConnectSync.progressProblem(passing))
        assertTrue("every other one is covered", SyncError.needsUser.all { HealthConnectSync.progressProblem(it) != null })
    }
}
