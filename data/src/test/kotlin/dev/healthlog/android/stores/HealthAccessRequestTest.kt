package dev.healthlog.android.stores

import android.content.Intent
import dev.healthlog.android.models.HealthKitBackfillWindow
import dev.healthlog.android.services.DeviceRows
import dev.healthlog.android.services.FakeHealthSync
import dev.healthlog.android.services.HealthKitBackfillWindowStorage
import dev.healthlog.android.services.HealthSync
import dev.healthlog.android.stores.HealthAccessRequest.Answer
import dev.healthlog.android.util.InMemoryUserDefaults
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From the tap on "Connect" to the first run, and how the separate sync app hands over. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HealthAccessRequestTest {
    private val sync = FakeHealthSync()
    private val defaults = InMemoryUserDefaults()

    private inner class Phone(var grants: Set<String> = setOf("steps"), private val removes: Boolean = true, private val onFront: () -> Unit = {}) : HealthAccessPhone {
        override suspend fun front() = onFront()

        override fun open(pages: List<Intent>) {
            sync.calls += "open ${pages.first().action}"
        }

        override suspend fun ask(permissions: Set<String>): Set<String> {
            sync.calls += "ask ${permissions.sorted()}"
            return grants
        }

        override suspend fun visit(page: Intent) {
            sync.calls += "visit ${page.action}"
            if (removes) sync.hasSyncApp = false
        }
    }

    private fun run(phone: Phone = Phone(), window: HealthKitBackfillWindow = HealthKitBackfillWindow.allTime): Answer =
        runBlocking { HealthAccessRequest(sync, phone, defaults).run("user-a", window, includingCycle = false) }

    @Test
    fun `the key first, then the one dialog, then the first run`() {
        assertFalse(HKReadiness.hasEverRequestedAuthorization("user-a", defaults))
        assertEquals(Answer.granted, run(window = HealthKitBackfillWindow.ninetyDays))
        assertEquals(listOf("connect user-a", "permissions cycle=false", "ask [steps, weight]", "begin"), sync.calls)
        assertEquals(HealthKitBackfillWindow.ninetyDays, HealthKitBackfillWindowStorage.load("user-a", defaults))
        assertTrue(HKReadiness.hasEverRequestedAuthorization("user-a", defaults))
        // Per account: the next person on this phone gets the question too.
        assertFalse(HKReadiness.hasEverRequestedAuthorization("user-b", defaults))
    }

    @Test
    fun `a phone that is connected already is not sent to the browser again`() {
        sync.owner = "user-a"
        assertEquals(Answer.granted, run())
        assertEquals(listOf("permissions cycle=false", "ask [steps, weight]", "begin"), sync.calls)
    }

    @Test
    fun `a phone the server took off its list gets a new key`() {
        sync.owner = "user-a"
        sync.takesKeyAway = true
        assertEquals(Answer.granted, run())
        assertEquals(listOf("permissions cycle=false", "connect user-a", "permissions cycle=false", "ask [steps, weight]", "begin"), sync.calls)
        // The browser opens once. Whoever closes it is not sent there again.
        sync.calls.clear()
        sync.takesKeyAway = true
        sync.connection = HealthSync.Connection.cancelled
        assertEquals(Answer.failed, run())
        assertEquals(listOf("permissions cycle=false", "connect user-a"), sync.calls)
    }

    @Test
    fun `whoever signs out while the app is locked is asked nothing`() {
        var signedIn = true
        val phone = Phone(onFront = { signedIn = false })
        assertEquals(Answer.failed, runBlocking { HealthAccessRequest(sync, phone, defaults).run("user-a", HealthKitBackfillWindow.allTime, includingCycle = false, isCurrent = { signedIn }) })
        assertFalse(sync.calls.any { it.startsWith("ask") || it == "begin" })
        assertFalse("nobody answered", HKReadiness.hasEverRequestedAuthorization("user-a", defaults))
    }

    @Test
    fun `a no reads nothing, counts as answered, and leaves the start unset`() {
        assertEquals(Answer.declined, run(Phone(grants = emptySet()), HealthKitBackfillWindow.sevenDays))
        assertFalse("begin" in sync.calls)
        assertTrue(HKReadiness.hasEverRequestedAuthorization("user-a", defaults))
        assertNull(HealthKitBackfillWindowStorage.load("user-a", defaults))
    }

    @Test
    fun `a browser that was closed is no answer, and the next sign-in asks again`() {
        for (connection in listOf(HealthSync.Connection.cancelled, HealthSync.Connection.notSupported, HealthSync.Connection.failed)) {
            sync.calls.clear()
            sync.connection = connection
            assertEquals(Answer.failed, run())
            assertEquals(listOf("connect user-a"), sync.calls)
        }
        assertFalse(HKReadiness.hasEverRequestedAuthorization("user-a", defaults))
    }

    @Test
    fun `without Health Connect the store opens, and a server that says nothing stops it`() {
        sync.readiness = HealthSync.Readiness.needsStore
        assertEquals(Answer.failed, run())
        assertEquals(listOf("open store"), sync.calls)
        sync.readiness = HealthSync.Readiness.ready
        sync.offered = null
        assertEquals(Answer.failed, run())
        assertFalse(sync.calls.any { it.startsWith("ask") })
    }

    @Test
    fun `the separate app goes only after this one may read, and then its row goes too`() {
        sync.hasSyncApp = true
        assertEquals(Answer.granted, run())
        assertEquals(listOf("connect user-a", "permissions cycle=false", "ask [steps, weight]", "visit remove", "forget", "begin"), sync.calls)
        // Whoever allows nothing keeps the app that works.
        sync.calls.clear()
        sync.hasSyncApp = true
        assertEquals(Answer.declined, run(Phone(grants = emptySet())))
        assertFalse(sync.calls.any { it.startsWith("visit") })
    }

    @Test
    fun `when the separate app stays, this one keeps quiet`() {
        sync.hasSyncApp = true
        assertEquals(Answer.granted, run(Phone(removes = false)))
        assertEquals(listOf("visit remove", "disconnect tellsServer=true"), sync.calls.takeLast(2))
        assertNull(sync.owner)
    }

    @Test
    fun `the row of the removed app is found only where nobody else can be meant`() {
        fun row(id: String, label: String = "Google Pixel 9", platform: String = "android", current: Boolean = false) = DeviceRows.Row(id, label, platform, current)
        val old = row("old")
        fun replaced(vararg rows: DeviceRows.Row) = DeviceRows.replaced(rows.toList(), model = "Google Pixel 9", own = "own")
        assertEquals(old, replaced(row("own"), old, row("phone", platform = "ios"), row("other", label = "Pixel 8"), row("here", current = true)))
        assertNull("a second phone of the same kind", replaced(row("own"), old, row("twin")))
        assertNull(replaced(row("own")))
    }

    @Test
    fun `the start of the import is kept per account under a key without dots`() {
        assertEquals("_anonymous", HealthKitBackfillWindowStorage.partitionToken(null))
        assertEquals("_anonymous", HealthKitBackfillWindowStorage.partitionToken("   "))
        assertEquals("abc", HealthKitBackfillWindowStorage.partitionToken("a.b.c"))
        assertEquals("hl.healthkit.backfillWindow.abc", HealthKitBackfillWindowStorage.key("abc"))
        HealthKitBackfillWindowStorage.persist(HealthKitBackfillWindow.oneYear, "user-x", defaults)
        HealthKitBackfillWindowStorage.persist(HealthKitBackfillWindow.sevenDays, "user-y", defaults)
        HealthKitBackfillWindowStorage.clear("user-x", defaults)
        assertNull(HealthKitBackfillWindowStorage.load("user-x", defaults))
        assertEquals(HealthKitBackfillWindow.sevenDays, HealthKitBackfillWindowStorage.load("user-y", defaults))
    }
}
