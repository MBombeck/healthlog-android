package dev.healthlog.android.services

import dev.healthlog.android.services.HealthSyncProgress.Problem
import dev.healthlog.sync.Status
import dev.healthlog.sync.SyncError
import dev.healthlog.sync.api.VersionInfo
import dev.healthlog.sync.health.DataGroup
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

    /** Three ways lead here: a no in the dialog, "Later" after the browser, and an app that was closed between the two. */
    @Test
    fun `a phone that is paired but was allowed nothing is not connected`() {
        val asked = HealthConnectSync.reading(status.copy(agreed = false), Work())
        assertTrue(asked.isPaired)
        assertFalse(asked.isConnected)
        assertFalse("the key is there, the browser has nothing more to do", asked.needsBrowser)
        assertTrue(HealthConnectSync.reading(status.copy(paired = false, agreed = false), Work()).needsBrowser)
        assertTrue("agreed and still on its way", HealthConnectSync.reading(status, Work()).isConnected)
    }

    @Test
    fun `a key the server no longer takes leads to the browser again`() {
        assertFalse(HealthConnectSync.isKeyTaken(SyncError.UNAUTHORIZED))
        for (other in listOf(null, SyncError.OFFLINE, SyncError.NO_PERMISSION, SyncError.NO_BACKGROUND)) assertTrue("$other", HealthConnectSync.isKeyTaken(other))
        assertTrue(HealthConnectSync.reading(status.copy(lastError = SyncError.UNAUTHORIZED), Work()).needsBrowser)
    }

    @Test
    fun `nobody is sent to a page without a link to tap`() {
        assertFalse("up to 1.50 the code is only a picture", HealthConnectSync.offersConnection(listOf(HealthSync.serverFeature)))
        assertFalse(HealthConnectSync.offersConnection(listOf(HealthSync.connectFeature)))
        assertTrue(HealthConnectSync.offersConnection(listOf(HealthSync.serverFeature, HealthSync.connectFeature)))
    }

    @Test
    fun `a run that did not get through is no problem, but it is said`() {
        val offline = HealthConnectSync.reading(status.copy(lastError = SyncError.OFFLINE), Work())
        assertTrue(offline.isHeldUp)
        assertNull(offline.problem)
        assertFalse(HealthConnectSync.reading(status.copy(lastError = SyncError.NO_PERMISSION), Work()).isHeldUp)
        assertFalse(HealthConnectSync.reading(status, Work()).isHeldUp)
    }

    @Test
    fun `one switch moves one group and leaves the rest as it was`() {
        val all = DataGroup.entries.toSet()
        val withoutSleep = HealthConnectSync.switched(all, all, HealthSync.Group.Kind.sleep, isOn = false)
        assertEquals(all - DataGroup.SLEEP, withoutSleep)
        assertEquals(all, HealthConnectSync.switched(withoutSleep, all, HealthSync.Group.Kind.sleep, isOn = true))
        // What this server does not take cannot be switched on.
        assertEquals(emptySet<DataGroup>(), HealthConnectSync.switched(emptySet(), all - DataGroup.CYCLE, HealthSync.Group.Kind.cycle, isOn = true))
        assertEquals("every group has a name of its own", all.size, all.map { HealthConnectSync.kind(it) }.toSet().size)
    }

    @Test
    fun `the app and the sync ask the server for the same ability`() {
        assertEquals(VersionInfo.SYNC_FEATURE, HealthSync.serverFeature)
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
