package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.DailyDigest
import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.repositories.DailyDigestRepository
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.decodeJSON
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From `DailyDigestTests.swift`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DailyDigestTests {
    @get:Rule
    val server = TestServer()

    private fun decode(json: String): DailyDigest = decodeJSON(json.encodeToByteArray())

    // MARK: - Reading

    @Test
    fun `a full day is read as it came`() {
        val digest = decode(FULL)
        assertEquals("final", digest.phase)
        assertFalse(digest.isProvisional || digest.sleepPending || digest.isEmptyDegrade)
        assertEquals(Triple(82.0, "green", 4.0), digest.score?.let { Triple(it.value, it.band, it.delta) })
        assertEquals("Resting heart rate is settling" to "−2 bpm", digest.topSignal?.let { it.headline to it.delta })
        assertTrue(digest.hasBriefingLead)
        assertEquals("You slept well and your heart is calm.", digest.lead)
        val (dose, milestone) = digest.worthALook
        assertEquals(DailyPriorityItem.Kind.doseWindow to DailyPriorityItem.Status.warning, dose.kindToken to dose.statusToken)
        assertFalse("what asks for something cannot be waved away", dose.isDismissible)
        assertEquals("dose.log" to "/medications?highlight=med_1", dose.actions.first().let { it.intent to it.href })
        assertEquals("milestone:weight:record", milestone.itemKey)
        assertTrue(milestone.isDismissible)
    }

    @Test
    fun `an account with nothing in it hides the hero, a briefing alone does not`() {
        val empty = decode(EMPTY)
        assertTrue(empty.isEmptyDegrade)
        assertFalse(empty.hasBriefingLead)
        assertEquals("Nothing needs your attention today.", empty.lead)
        val early = decode("""{"generatedAt":"x","phase":"provisional","sleepPending":true,"score":null,"topSignal":null,"briefingLead":"Still coming together.","line":"x","worthALook":[]}""")
        assertTrue(early.isProvisional && early.sleepPending && early.hasBriefingLead)
        assertFalse(early.isEmptyDegrade)
    }

    @Test
    fun `a row nobody can read is left out, at most three stand, and an unknown word stays a word`() {
        assertEquals(listOf(DailyPriorityItem.Kind.syncIssue), look("""{"kind":"sync_issue","title":"x","actions":[]},123""").worthALook.map { it.kindToken })
        val five = look(listOf("dose_window", "sync_issue", "coach_checkin", "preventive_care", "tension_window").joinToString(",") { """{"kind":"$it","title":"x","actions":[]}""" })
        assertEquals(5, five.worthALook.size)
        assertEquals(listOf("dose_window", "sync_issue", "coach_checkin"), five.rail.map { it.kind })
        val later = look("""{"kind":"future_kind","title":"x","status":"cosmic","actions":[]}""").worthALook.single()
        assertEquals("future_kind", later.kind)
        assertNull(later.kindToken)
        assertNull(later.statusToken)
    }

    @Test
    fun `only what was observed and has a key can be waved away`() {
        fun item(kind: String, key: String?) = DailyPriorityItem(kind, key, "t", null, "info", emptyList(), null).isDismissible
        assertEquals(listOf(false, false, true), listOf(item("milestone", null), item("dose_window", "dose:x"), item("tension_window", "tension:2026-07-18:morning")))
    }

    // MARK: - The store

    private var status = 200
    private var body = FULL
    private val store by lazy {
        DailyDigestStore(DailyDigestRepository(World(server).api, featureKeys = { null }), defaults = InMemoryUserDefaults()).apply { morningOffered = { false } }
    }
    private fun reads() = server.asked.count { it == "GET /api/daily/digest" }
    private fun answers() {
        server.answer = { if (status == 200) Answer.data(if (it.url.encodedPath.endsWith("/dismiss")) """{"dismissed":true}""" else body) else Answer(status, """{"data":null,"error":"no"}""") }
    }

    @Test
    fun `an answer is shown, a server without the page and an empty day hide it, a failure is said`() {
        fun shown(status: Int, body: String = FULL): DailyDigestStore.Presentation = runBlocking {
            this@DailyDigestTests.status = status
            this@DailyDigestTests.body = body
            answers()
            store.clearOnLogout()
            store.load()
            store.presentation
        }
        assertEquals(2, (shown(200) as DailyDigestStore.Presentation.Data).digest.worthALook.size)
        assertEquals(DailyDigestStore.Presentation.Hidden, shown(404))
        assertNull(store.error)
        assertEquals("the area is off", DailyDigestStore.Presentation.Hidden, shown(403))
        assertEquals(DailyDigestStore.Presentation.Hidden, shown(200, EMPTY))
        assertNotNull(store.digest)
        assertTrue(shown(500) is DailyDigestStore.Presentation.Error)
        assertNull(store.digest)
    }

    @Test
    fun `an old day is read again, that of yesterday whatever its age`() = runBlocking {
        answers()
        var clock = Instant.ofEpochSecond(1_790_000_000)
        store.now = { clock }
        store.profileTimeZoneProvider = { ZoneId.of("Europe/Berlin") }
        store.refreshIfStale()
        clock = clock.plusSeconds(60)
        store.refreshIfStale()
        assertEquals("a minute is not old", 1, reads())
        clock = clock.plusSeconds(600)
        store.refreshIfStale()
        assertEquals(2, reads())
        assertTrue(store.isReadToday)
        clock = clock.plusSeconds(86_400)
        assertFalse(store.isReadToday)
        store.refreshIfStale(minimumInterval = Double.POSITIVE_INFINITY)
        assertEquals(3, reads())
        assertNotNull(store.digest)
    }

    @Test
    fun `a card waved away goes at once`() = runBlocking {
        answers()
        store.load()
        store.dismiss(itemKey = "milestone:weight:record")
        assertEquals(listOf("dose_window"), store.digest?.worthALook?.map { it.kind })
        assertEquals(1, reads())
    }

    private fun look(items: String) =
        decode("""{"generatedAt":"x","phase":"final","sleepPending":false,"score":{"value":60,"band":"yellow","delta":0},"topSignal":null,"briefingLead":"x","line":"x","worthALook":[$items]}""")

    internal companion object {
        const val EMPTY = """{"generatedAt":"x","phase":"final","sleepPending":false,"score":null,"topSignal":null,"briefingLead":null,"line":"Nothing needs your attention today.","worthALook":[]}"""
        const val FULL = """{"generatedAt":"2026-07-18T07:00:00Z","phase":"final","sleepPending":false,"score":{"value":82,"band":"green","delta":4},
            "topSignal":{"sourceMetric":"restingHeartRate","tone":"good","headline":"Resting heart rate is settling","nudge":"Keep the evenings calm.","delta":"−2 bpm"},
            "briefingLead":"You slept well and your heart is calm.","line":"You slept well and your heart is calm.","worthALook":[
            {"kind":"dose_window","title":"Medication due","body":"x","status":"warning","actions":[{"labelKey":"daily.action.logDose","intent":"dose.log","href":"/medications?highlight=med_1"}],"moduleKey":"medications"},
            {"kind":"milestone","itemKey":"milestone:weight:record","title":"A new weight best","body":"x","status":"success","actions":[{"labelKey":"daily.action.viewMilestone","intent":"milestone.view","href":"/insights/weight"}],"moduleKey":"insights"}]}"""
    }
}
