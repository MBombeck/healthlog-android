package dev.healthlog.sync

import androidx.datastore.preferences.preferencesDataStoreFile
import dev.healthlog.sync.health.DataGroup
import dev.healthlog.sync.sync.ScopedSyncStore
import dev.healthlog.sync.sync.Sent
import dev.healthlog.sync.sync.SentSession
import java.io.File
import java.security.Security
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * An update of the app over an installation of 0.1.0. The files in
 * `state-0.1.0` were written by the code of that release: a connected phone
 * with its choices, one type that is up to date, one in the middle of its
 * first import, a workout, and the day totals it had sent.
 *
 * One test, because a file belongs to one store as long as the process lives.
 */
@RunWith(RobolectricTestRunner::class)
// A store of preferences is read once in a process. A class of its own loader makes sure no other test has read these before.
@Config(sdk = [33], instrumentedPackages = ["dev.healthlog.update"])
class UpdateFrom010Test {
    private val context = RuntimeEnvironment.getApplication()

    @Before
    fun installed() {
        Security.addProvider(FakeKeystore)
        for (name in listOf("app", "sync_state", "workout_follow", "sent_totals")) {
            val from = checkNotNull(javaClass.getResourceAsStream("/state-0.1.0/$name.preferences_pb")) { name }
            context.preferencesDataStoreFile(name).also { File(it.parent!!).mkdirs() }.outputStream().use { from.copyTo(it) }
        }
    }

    @After
    fun leaveNothingBehind() = Security.removeProvider(FakeKeystore.name)

    @Test
    fun `an installation of 0_1_0 goes on where it was`() = runBlocking {
        val host = SyncHost(context, World)
        val state = host.appState

        assertFalse("still connected", state.dropOrphanedPairing())
        val pairing = checkNotNull(state.pairing())
        assertEquals("https://health.example.org/" to "token", pairing.server to pairing.token)
        val status = state.status.first()
        assertTrue(status.paired && status.agreed)
        assertFalse(DataGroup.BODY in status.groupsOff || DataGroup.ACTIVITY in status.groupsOff)
        assertTrue(state.wifiOnly())
        assertEquals(setOf("WeightRecord", "ExerciseSessionRecord"), status.usefulTypes)
        assertFalse("nobody paused anything", state.importHeld())

        val store = ScopedSyncStore(host.syncStore, pairing.id)
        val weight = store.load("WeightRecord")
        assertEquals("weight-token", weight.changesToken)
        assertTrue(weight.backfillDone)
        assertEquals(listOf(812L, 810L, 2L), listOf(weight.backfillSent, weight.stored, weight.skipped["type_not_wanted"]))
        val steps = store.load("StepsRecord")
        assertEquals("steps-token", steps.changesToken)
        assertEquals(
            listOf(1_780_000_000_000, 1_700_000_000_000, 1_779_395_200_000),
            listOf(steps.backfillCursor, steps.backfillFloor, steps.backfillWindowStart),
        )
        assertEquals("page-3", steps.backfillPageToken)
        assertFalse(steps.backfillDone)
        assertEquals(mapOf("run-1" to SentSession(17, 1_798_290_000_000)), store.load("WorkoutFollow").sessions)

        // What it sent for a day it can still take back, and only once is that read from the old file.
        val days = listOf("2026-12-24", "2026-12-25")
        val sent = host.sent(pairing.id)
        assertEquals(mapOf(days[0] to Sent("8000.0"), days[1] to Sent("6000.0", listOf("6100.0"))), sent.load("STEPS_COUNT_TOTAL", days))
        sent.save("STEPS_COUNT_TOTAL", mapOf(days[0] to Sent("7500.0")))
        assertEquals(Sent("7500.0"), host.sent(pairing.id).load("STEPS_COUNT_TOTAL", days)[days[0]])
        assertEquals("nothing of it for another pairing", emptyMap<String, Sent>(), host.sent("another").load("STEPS_COUNT_TOTAL", days))
    }
}
