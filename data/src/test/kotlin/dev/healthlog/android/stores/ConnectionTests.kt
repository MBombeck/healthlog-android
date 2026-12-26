package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.ConnectionDetails
import dev.healthlog.android.models.ConnectionHealth
import dev.healthlog.android.models.ConnectionProvider
import dev.healthlog.android.models.ConnectionStage
import dev.healthlog.android.models.FitbitConsolidatedState
import dev.healthlog.android.models.FitbitRetirement
import dev.healthlog.android.models.IntegrationsRetirementPayload
import dev.healthlog.android.models.ManualSyncOutcome
import dev.healthlog.android.models.ManualSyncState
import dev.healthlog.android.repositories.ConnectionRepository
import dev.healthlog.android.repositories.ConnectionUnsupported
import dev.healthlog.android.repositories.IntegrationOverviewRepository
import dev.healthlog.android.thrownBy
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.url
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val CONNECTED = """{"connected":true,"configured":true}"""
private const val EMPTY = """{"connected":false,"configured":false,"available":false}"""
private const val HOME_7 = """{"homePlaceId":7,"homeCountry":null}"""
private const val RECONNECT = """{"connected":true,"health":{"state":"action_required","reason":"reauth_required","action":"reconnect","unavailable":[]}}"""
private const val PAUSED = """{"connected":true,"health":{"state":"action_required","reason":"paused_after_errors","action":"resume","unavailable":[]}}"""

/** A path with several answers gives them one after another and keeps the last. */
abstract class ConnectionTest : StoreTest() {
    private val answers = ConcurrentHashMap<String, List<Answer>>()

    /** Runs before an answer goes back, while the request is on its way. */
    @Volatile
    protected var beforeAnswer: (String) -> Unit = {}

    @Before
    fun answer() {
        server.answer = { request ->
            val path = request.url.encodedPath
            beforeAnswer(path)
            val queue = answers[path] ?: listOf(Answer.data("{}"))
            if (queue.size > 1) answers[path] = queue.drop(1)
            queue.first()
        }
    }

    protected fun on(path: String, vararg given: Any) {
        answers[path] = given.map { it as? Answer ?: Answer.data(it as String) }
    }

    protected fun repo(provider: ConnectionProvider) = ConnectionRepository(world.api, provider)
    protected fun store(provider: ConnectionProvider) = ConnectionStore(repo(provider))
    protected fun sent(path: String) = server.requests.filter { it.url.encodedPath == path }
    protected fun keys(body: String): List<String> = Json.parseToJsonElement(body).jsonObject.keys.sorted()
}

/** What goes to the server, source by source. */
class ConnectionContractTests : ConnectionTest() {
    @Test
    fun `the status is read and a disconnect is a POST, for every source`() = runBlocking {
        for (provider in ConnectionProvider.entries) {
            server.requests.clear()
            val base = "/api/${provider.rawValue}"
            on("$base/status", CONNECTED)
            assertTrue(repo(provider).status().connected)
            repo(provider).disconnect()
            assertEquals(listOf("GET $base/status", "POST $base/disconnect"), server.asked)
        }
    }

    @Test
    fun `the keys are those of the server, and each leads to its page`() {
        for (provider in ConnectionProvider.entries - ConnectionProvider.fitbit) assertEquals(provider, IntegrationRoute.of(provider.rawValue)?.provider)
        assertNull(IntegrationRoute.of("fitbit"))
        assertEquals(IntegrationRoute.whoop, IntegrationRoute.of("whoop"))
        assertNull(IntegrationRoute.of("telegram"))
    }

    @Test
    fun `the live test asks the route of the source, once`() = runBlocking {
        val paths = mapOf(
            ConnectionProvider.withings to "/api/integrations/withings/test", ConnectionProvider.googleHealth to "/api/integrations/google-health/test",
            ConnectionProvider.garmin to "/api/garmin/test", ConnectionProvider.oura to "/api/oura/test", ConnectionProvider.polar to "/api/polar/test",
            ConnectionProvider.strava to "/api/strava/test", ConnectionProvider.nightscout to "/api/nightscout/test", ConnectionProvider.dawarich to "/api/dawarich/test",
        )
        for ((provider, path) in paths) {
            on(path, """{"ok":true,"latencyMs":42,"lastSyncedAt":null}""")
            val result = repo(provider).test()
            assertEquals(true to 42, result.ok to result.latencyMs)
            // Five a minute per account: a retry would spend them on one tap.
            on(path, Answer(502))
            server.requests.clear()
            thrownBy { repo(provider).test() }
            assertEquals(listOf("POST $path"), server.asked)
        }
        assertTrue(thrownBy { repo(ConnectionProvider.fitbit).test() } is ConnectionUnsupported)
    }

    @Test
    fun `only Withings and Google Health have a route to resume`() = runBlocking {
        assertEquals(listOf(ConnectionProvider.withings, ConnectionProvider.googleHealth), ConnectionProvider.entries.filter { it.resumePath != null })
        on("/api/integrations/withings/resume", """{"resumed":true,"wasParked":true}""")
        repo(ConnectionProvider.withings).resume()
        repo(ConnectionProvider.oura).resume()
        assertEquals(listOf("POST /api/integrations/withings/resume"), server.asked)
    }

    /** That of Dawarich is closed: one field more is a 422. Nightscout goes without `allowPrivateHost`, which the server ignores. */
    @Test
    fun `connect sends exactly the fields of the schema, trimmed`() = runBlocking {
        val wanted = mapOf(
            ConnectionProvider.garmin to listOf("apiKey", "region", "validityDays"), ConnectionProvider.dawarich to listOf("apiKey", "url"),
            ConnectionProvider.nightscout to listOf("token", "url"),
        )
        for ((provider, fields) in wanted) {
            repo(provider).connect(ConnectionDetails(" https://place.example.org ", "abcdefghijklmnop\n", validityDays = 90))
            val request = sent("/api/${provider.rawValue}/connect").single()
            val body = checkNotNull(request.body).utf8()
            val json = Json.parseToJsonElement(body).jsonObject
            assertEquals("POST", request.method)
            assertEquals(fields, keys(body))
            assertEquals("abcdefghijklmnop", (json["apiKey"] ?: json["token"])?.jsonPrimitive?.content)
            json["url"]?.let { assertEquals("https://place.example.org", it.jsonPrimitive.content) }
        }
        repo(ConnectionProvider.garmin).connect(ConnectionDetails(key = "abcdefghijklmnop"))
        assertEquals("a validity nobody knows is left out", listOf("apiKey", "region"), keys(checkNotNull(sent("/api/garmin/connect").last().body).utf8()))
    }

    @Test
    fun `a source with a sign-in takes no key`() = runBlocking {
        for (provider in ConnectionProvider.entries.filter { it.usesSignIn }) {
            assertTrue(thrownBy { repo(provider).connect(ConnectionDetails(key = "x")) } is ConnectionUnsupported)
        }
        assertEquals(emptyList<String>(), server.asked)
    }

    @Test
    fun `an app of one's own is PUT with both parts and deleted to forget`() = runBlocking {
        for (provider in listOf(ConnectionProvider.withings, ConnectionProvider.googleHealth, ConnectionProvider.oura, ConnectionProvider.polar, ConnectionProvider.strava)) {
            server.requests.clear()
            repo(provider).saveCredentials("id-1", "part-2")
            repo(provider).deleteCredentials()
            val path = "/api/${provider.rawValue}/credentials"
            assertEquals(listOf("PUT $path", "DELETE $path"), server.asked)
            assertEquals("""{"clientId":"id-1","clientSecret":"part-2"}""", server.requests.first().body?.utf8())
        }
    }

    @Test
    fun `the places are read and the home place is patched as an id`() = runBlocking {
        on("/api/dawarich/places", """{"places":[{"id":7,"name":"Home"},{"id":9,"name":"Work"}]}""")
        on("/api/dawarich/settings", HOME_7)
        val repo = repo(ConnectionProvider.dawarich)
        assertEquals(listOf(7, 9), repo.places().map { it.id })
        assertEquals(7, repo.saveHome(placeID = 7))
        assertEquals("PATCH" to """{"homePlaceId":7}""", sent("/api/dawarich/settings").single().let { it.method to it.body?.utf8() })
    }

    @Test
    fun `a sign-in starts on the settings page, never on the connect route`() {
        val base = checkNotNull(url("https://health.example.org/app"))
        assertEquals("https://health.example.org/app/settings/integrations#google-health", ConnectionProvider.googleHealth.signInPage(on = base)?.absoluteString)
        assertEquals("https://health.example.org/app/api/google-health/callback", ConnectionProvider.googleHealth.returnAddress(on = base)?.absoluteString)
        assertNull(ConnectionProvider.garmin.signInPage(on = base))
        assertNull(ConnectionProvider.garmin.returnAddress(on = base))
    }

    @Test
    fun `an older server lists what it names, and a broken entry is skipped`() = runBlocking {
        on(
            "/api/integrations/status",
            """{"threshold":3,"integrations":[{"integration":"withings","connected":true},{"integration":"somethingNew","connected":"maybe"},
            {"integration":"dawarich","connected":true,"health":{"state":"degraded","reason":"no_new_data","since":"2026-11-01T08:00:00.000Z","action":null,"unavailable":[]}}]}""",
        )
        val listed = IntegrationOverviewRepository(world.api).listedConnections()
        assertEquals(true, listed.entry(ConnectionProvider.dawarich)?.connected)
        assertEquals(ConnectionHealth.Reason.noNewData, listed.entry(ConnectionProvider.dawarich)?.health?.reason)
        assertNull(listed.entry(ConnectionProvider.garmin))
    }
}

class ConnectionStoreTests : ConnectionTest() {
    private val base = url("https://health.example.org")
    private fun code(error: HLError?): String? = (error as? HLError.Server)?.code

    @Test
    fun `connect, then the state is read again`() = onMain {
        on("/api/garmin/status", EMPTY, CONNECTED)
        val store = store(ConnectionProvider.garmin)
        store.loadStatus()
        assertEquals(ConnectionStage.details, store.stage)
        assertTrue(store.connect(ConnectionDetails(key = "abcdefghijklmnop")))
        assertEquals(ConnectionStage.connected, store.stage)
        assertNull(store.error)
        assertFalse(store.isWorking)
    }

    @Test
    fun `a refused key stays on the form`() = onMain {
        on("/api/garmin/status", EMPTY)
        on("/api/garmin/connect", Answer.refusal(422, "garmin.key_refused"))
        val store = store(ConnectionProvider.garmin)
        store.loadStatus()
        assertFalse(store.connect(ConnectionDetails(key = "abcdefghijklmnop")))
        assertEquals(ConnectionStage.details, store.stage)
        assertEquals("garmin.key_refused", code(store.error))
        assertFalse(store.isWorking)
    }

    @Test
    fun `the sign-in opens its page once and reads the state when it is closed`() = onMain {
        on("/api/oura/status", CONNECTED)
        val opened = mutableListOf<String>()
        val store = ConnectionStore(repo(ConnectionProvider.oura)) { opened += it.absoluteString }
        store.signIn(base)
        assertEquals(listOf("https://health.example.org/settings/integrations#oura"), opened)
        assertEquals(true, store.isConnected)
        store.signIn(null)
        assertEquals(1, opened.size)
    }

    @Test
    fun `after disconnecting nothing of the old connection is said any more`() = onMain {
        on("/api/dawarich/status", CONNECTED, EMPTY)
        on("/api/dawarich/test", """{"ok":true}""")
        on("/api/dawarich/places", """{"places":[{"id":7,"name":"Home"}]}""")
        val store = store(ConnectionProvider.dawarich)
        store.loadStatus()
        store.testConnection()
        store.loadPlaces()
        assertEquals(true to 1, store.lastTestResult?.ok to store.places?.size)
        store.disconnect()
        assertEquals(ConnectionStage.details, store.stage)
        assertNull(store.lastTestResult)
        assertNull(store.places)
        assertEquals(ManualSyncState.Idle, store.syncState)
    }

    @Test
    fun `a failed test leaves its reason and the state stays`() = onMain {
        on("/api/withings/status", CONNECTED)
        on("/api/integrations/withings/test", Answer.refusal(502, "timeout"))
        val store = store(ConnectionProvider.withings)
        store.loadStatus()
        store.testConnection()
        assertEquals("timeout", code(store.error))
        assertNull(store.lastTestResult)
        assertEquals(ConnectionStage.connected, store.stage)
        assertFalse(store.isWorking)
    }

    @Test
    fun `queued and already on its way are two answers, and a running fetch is no failure`() = onMain {
        on("/api/dawarich/status", CONNECTED)
        on("/api/dawarich/sync", """{"enqueued":true}""", """{"enqueued":false}""")
        val dawarich = store(ConnectionProvider.dawarich)
        dawarich.syncNow()
        assertEquals(ManualSyncState.Queued, dawarich.syncState)
        dawarich.syncNow()
        assertEquals(ManualSyncState.AlreadyRunning, dawarich.syncState)
        assertNull(dawarich.error)
        on("/api/google-health/sync", Answer.refusal(409, "sync_in_progress"))
        val google = store(ConnectionProvider.googleHealth)
        google.syncNow()
        assertEquals(ManualSyncState.AlreadyRunning, google.syncState)
        assertNull(google.error)
    }

    @Test
    fun `a home place that was not saved goes back to the one before`() = onMain {
        on("/api/dawarich/status", CONNECTED)
        on("/api/dawarich/settings", HOME_7, Answer.refusal(502, "dawarich.unreachable"))
        val store = store(ConnectionProvider.dawarich)
        store.loadStatus()
        store.saveHome(placeID = 7)
        assertEquals(7, store.chosenHomeID)
        store.saveHome(placeID = 9)
        assertEquals(7, store.chosenHomeID)
        assertEquals("dawarich.unreachable", code(store.error))
    }

    /** A place id means nothing on another instance. */
    @Test
    fun `with other details the old places and home are gone and the new places are read at once`() = onMain {
        on("/api/dawarich/status", CONNECTED)
        on("/api/dawarich/settings", HOME_7)
        on("/api/dawarich/places", """{"places":[{"id":7,"name":"Home"}]}""", """{"places":[{"id":7,"name":"Elsewhere"}]}""")
        val store = store(ConnectionProvider.dawarich)
        store.loadStatus()
        store.loadPlaces()
        store.saveHome(placeID = 7)
        assertTrue(store.connect(ConnectionDetails("https://b.example.org", "k")))
        assertNull(store.chosenHomeID)
        assertEquals(listOf("Elsewhere"), store.places?.map { it.name })
        store.saveHome(placeID = 7)
        assertEquals(2, sent("/api/dawarich/settings").size)
    }

    @Test
    fun `a home place taken away elsewhere is not shown any more`() = onMain {
        on("/api/dawarich/status", CONNECTED, """{"connected":true,"homePlaceSet":false}""")
        on("/api/dawarich/settings", HOME_7)
        val store = store(ConnectionProvider.dawarich)
        store.saveHome(placeID = 7)
        assertEquals(7, store.chosenHomeID)
        store.loadStatus()
        assertNull(store.chosenHomeID)
    }

    @Test
    fun `what the server took is taken, also when only the read after it fails`() = onMain {
        on("/api/dawarich/status", CONNECTED, CONNECTED, Answer.refusal(422, "broken"))
        on("/api/dawarich/settings", HOME_7)
        val store = store(ConnectionProvider.dawarich)
        store.loadStatus()
        store.saveHome(placeID = 7)
        store.draft = store.draft.copy(address = "https://b.example.org")
        assertTrue(store.connect(ConnectionDetails(store.draft, "k")))
        assertNull(store.chosenHomeID)
        assertTrue(store.draft.isEmpty)
        assertNotNull(store.error)
        on("/api/dawarich/status", Answer.refusal(422, "broken"))
        store.saveHome(placeID = 7)
        assertEquals("a saved home stays", 7, store.chosenHomeID)
        assertNotNull(store.error)
        assertFalse(store.isWorking)
    }

    @Test
    fun `signing out while the home is saved leaves no place behind, saved or refused`() {
        for (answer in listOf(HOME_7, Answer.refusal(502, "dawarich.unreachable"))) onMain {
            beforeAnswer = {}
            on("/api/dawarich/status", CONNECTED)
            on("/api/dawarich/settings", HOME_7, answer)
            val stores = ConnectionStores(world.api)
            val store = stores[ConnectionProvider.dawarich]
            store.saveHome(placeID = 7)
            assertEquals(7, store.chosenHomeID)
            beforeAnswer = { path -> if (path == "/api/dawarich/settings") runBlocking(Dispatchers.Main) { stores.clearOnLogout() } }
            store.saveHome(placeID = 9)
            assertNull(store.chosenHomeID)
            assertNull(store.status)
            assertNull(store.error)
            assertFalse(store.isWorking)
        }
    }

    @Test
    fun `a key refused while fetching asks for the form it needs`() = onMain {
        on("/api/garmin/status", CONNECTED, RECONNECT)
        on("/api/garmin/sync", Answer.refusal(422, "garmin.key_refused"))
        val store = store(ConnectionProvider.garmin)
        store.loadStatus()
        assertFalse(store.needsNewDetails)
        store.syncNow()
        assertFalse(store.syncState.hasMessage)
        assertEquals("garmin.key_refused", code(store.error))
        assertTrue(store.needsNewDetails)
        assertFalse(store.isWorking)
    }

    @Test
    fun `too soon, nothing ran, so nothing is read again`() = onMain {
        on("/api/garmin/sync", Answer.refusal(429, "rate_limited_self"))
        val store = store(ConnectionProvider.garmin)
        store.syncNow()
        assertTrue(store.syncState is ManualSyncState.RateLimited)
        assertNull(store.error)
        assertEquals(listOf("POST /api/garmin/sync"), server.asked)
    }

    /** The server says resume for every parked source and has the route for some. Either the page has a button, or the form is open. */
    @Test
    fun `every paused source has a step it can take`() = onMain {
        for (provider in ConnectionProvider.entries - ConnectionProvider.fitbit) {
            on("/api/${provider.rawValue}/status", PAUSED)
            val store = store(provider)
            store.loadStatus()
            assertEquals(if (provider.resumePath == null) ConnectionHealth.Action.reconnect else ConnectionHealth.Action.resume, store.nextStep)
            assertEquals(!provider.usesSignIn, store.needsNewDetails)
            assertEquals(provider.usesSignIn && provider.resumePath == null, store.needsSignIn)
        }
    }

    @Test
    fun `a closed sign-in that connected nothing is said, a new attempt starts clean`() = onMain {
        on("/api/oura/status", """{"connected":false,"available":true}""", CONNECTED, """{"connected":true,"health":{"state":"limited","reason":"permission_limited","action":"reconnect","unavailable":[]}}""")
        val store = store(ConnectionProvider.oura)
        store.signIn(base)
        assertTrue(store.signInLeftNothing)
        store.signIn(base)
        assertEquals(true, store.isConnected)
        assertFalse(store.signInLeftNothing)
        store.signIn(base)
        assertTrue(store.needsSignIn)
        assertFalse("a permission left out on purpose did arrive", store.signInLeftNothing)
    }

    @Test
    fun `what is no secret waits for the key, and is gone once taken or signed out`() = onMain {
        on("/api/dawarich/status", CONNECTED)
        on("/api/dawarich/connect", Answer.refusal(422, "dawarich.credentials_rejected"), "{}")
        val store = store(ConnectionProvider.dawarich)
        store.draft = store.draft.copy(address = "https://a.example.org")
        assertFalse(store.connect(ConnectionDetails(store.draft, "k")))
        assertEquals("https://a.example.org", store.draft.address)
        assertTrue(store.connect(ConnectionDetails(store.draft, "k")))
        assertTrue(store.draft.isEmpty)
        store.draft = store.draft.copy(clientID = "id-1")
        assertFalse(store.draft.isEmpty)
        store.clearOnLogout()
        assertTrue(store.draft.isEmpty)
    }

    @Test
    fun `new details are asked for by a reconnect or a key that ends, a sign-in has its own button`() = onMain {
        on("/api/garmin/status", CONNECTED, """{"connected":true,"keyExpiry":{"state":"expired","expiresAt":"2026-12-01T12:00:00.000Z"}}""")
        val garmin = store(ConnectionProvider.garmin)
        garmin.loadStatus()
        assertFalse(garmin.needsNewDetails)
        garmin.loadStatus()
        assertTrue(garmin.needsNewDetails)
        for ((provider, needs) in listOf(ConnectionProvider.nightscout to true, ConnectionProvider.oura to false)) {
            on("/api/${provider.rawValue}/status", RECONNECT)
            val store = store(provider)
            store.loadStatus()
            assertEquals(needs, store.needsNewDetails)
        }
    }

    @Test
    fun `an answer that arrives after signing out is dropped`() = onMain {
        on("/api/garmin/status", CONNECTED)
        val stores = ConnectionStores(world.api)
        val garmin = stores[ConnectionProvider.garmin]
        beforeAnswer = { runBlocking(Dispatchers.Main) { stores.clearOnLogout() } }
        garmin.loadStatus()
        assertNull(garmin.status)
        garmin.syncNow()
        assertEquals(ManualSyncState.Idle, garmin.syncState)
        assertFalse(garmin.connect(ConnectionDetails(key = "k")))
        assertNull(garmin.status)
        assertNull(garmin.error)
        assertFalse(garmin.isWorking)
    }

    @Test
    fun `one store per source, the same one every time`() {
        val stores = ConnectionStores(world.api)
        for (provider in ConnectionProvider.entries) {
            assertEquals(provider, stores[provider].provider)
            assertSame(stores[provider], stores[provider])
        }
    }
}

/** Server 1.48.0 removed Fitbit; an older one still lists it. */
class FitbitRemovalTests : ConnectionTest() {
    private val listed = """{"integrations":[{"integration":"fitbit","connected":true,"retirement":{"endsOn":"2026-10-30","ended":true,"successor":"google-health","offered":true}}]}"""
    private fun removed(notice: Boolean) = """{"integrations":[{"integration":"withings","connected":false}],"fitbitRemovalNotice":$notice}"""
    private val consolidated = "/api/integrations/status"
    private val dismiss = "/api/integrations/fitbit-removal-notice/dismiss"

    @Test
    fun `without an entry the row is hidden and nothing offers to connect`() = onMain {
        on(consolidated, removed(notice = false))
        on("/api/fitbit/status", EMPTY)
        val store = store(ConnectionProvider.fitbit)
        assertFalse("no flash of a dead row before the read", store.isOffered)
        store.loadStatus()
        assertEquals(false, store.fitbitListed)
        assertFalse(store.isOffered)
        assertTrue(store.isRetired)
        assertFalse(store.showsRemovalNotice)
        assertNull(store.error)
    }

    @Test
    fun `an older server keeps the row with the dated notice`() = onMain {
        on(consolidated, listed)
        on("/api/fitbit/status", CONNECTED)
        val store = store(ConnectionProvider.fitbit)
        store.loadStatus()
        assertEquals(true, store.fitbitListed)
        assertTrue(store.isOffered && store.isRetired)
        assertFalse(store.showsRemovalNotice)
        assertEquals("2026-10-30", store.retirement?.endsOn)
    }

    @Test
    fun `listed without a date it is retired as well`() = onMain {
        on(consolidated, """{"integrations":[{"integration":"fitbit","connected":false}]}""")
        val store = store(ConnectionProvider.fitbit)
        store.loadStatus()
        assertTrue(store.isOffered && store.isRetired)
        assertEquals(FitbitRetirement.retiredByRefusal, store.retirement)
    }

    @Test
    fun `the others are untouched and never read the consolidated status`() = onMain {
        on(consolidated, removed(notice = true))
        val oura = store(ConnectionProvider.oura)
        oura.loadStatus()
        assertTrue(oura.isOffered)
        assertFalse(oura.isRetired || oura.showsRemovalNotice)
        assertEquals(emptyList<Any>(), sent(consolidated))
    }

    @Test
    fun `the note is dismissed once, and comes back when the server did not hear of it`() = onMain {
        on(consolidated, removed(notice = true))
        on("/api/fitbit/status", EMPTY)
        val store = store(ConnectionProvider.fitbit)
        store.loadStatus()
        assertTrue(store.showsRemovalNotice)
        assertFalse("the note replaces the row", store.isOffered)
        store.dismissRemovalNotice()
        store.dismissRemovalNotice()
        assertFalse(store.showsRemovalNotice)
        assertEquals(listOf("POST"), sent(dismiss).map { it.method })
        store.loadStatus()
        on(dismiss, Answer.refusal(422, "boom"))
        store.dismissRemovalNotice()
        assertFalse(store.showsRemovalNotice)
        assertNull("the note is not the connection", store.error)
        store.loadStatus()
        assertTrue(store.showsRemovalNotice)
        store.clearOnLogout()
        assertFalse(store.showsRemovalNotice)
        assertNull(store.fitbitListed)
    }

    @Test
    fun `the note is read only when the server sends a yes or a no`() {
        fun decode(json: String) = decodeJSON<IntegrationsRetirementPayload>(json.encodeToByteArray()).fitbitState
        assertEquals(FitbitConsolidatedState(listed = false, retirement = null, removalNotice = true), decode(removed(notice = true)))
        assertEquals(true to null, decode("""{"integrations":[{"integration":"fitbit"}]}""").let { it.listed to it.removalNotice })
        assertNull(decode("""{"integrations":[],"fitbitRemovalNotice":"yes"}""").removalNotice)
    }

    @Test
    fun `a retired route is the end of the service, no error, for Fitbit alone`() = onMain {
        for (code in listOf("route.retired", "provider_retired", null)) assertTrue(FitbitRetirement.isRetiredRefusal(HLError.Server(410, code, "")))
        assertFalse(FitbitRetirement.isRetiredRefusal(HLError.Server(404, null, "")))
        assertFalse(FitbitRetirement.isRetiredRefusal(HLError.Server(410, "glp1.doseChange.deleted", "")))
        val retired = Answer.refusal(410, "route.retired")
        on(consolidated, listed)
        on("/api/fitbit/status", CONNECTED)
        for (path in listOf("disconnect", "sync", "credentials")) on("/api/fitbit/$path", retired)
        val store = store(ConnectionProvider.fitbit)
        store.loadStatus()
        store.disconnect()
        store.resume()
        store.syncNow()
        store.testConnection()
        assertFalse(store.saveCredentials("id", "secret"))
        store.deleteCredentials()
        assertNull(store.error)
        assertEquals(ManualSyncState.Idle, store.syncState)
        on("/api/oura/disconnect", retired)
        val oura = store(ConnectionProvider.oura)
        oura.disconnect()
        assertNotNull(oura.error)
    }
}

class ManualSyncTriggerTests : ConnectionTest() {
    @Test
    fun `a sync is a POST without a query, for every source`() = runBlocking {
        for (provider in ConnectionProvider.entries) {
            val path = "/api/${provider.rawValue}/sync"
            on(path, """{"imported":3,"failed":false,"outcome":"success","fullSync":false}""")
            val result = repo(provider).sync()
            assertEquals(3 to ManualSyncOutcome.success, result.imported to result.outcome)
            assertEquals("POST" to null, sent(path).single().let { it.method to it.url.query })
        }
    }

    @Test
    fun `the verdict of the server is taken as it is, an unknown word follows its own rule`() = runBlocking {
        val cases = listOf(
            Triple(0, false, "empty") to ManualSyncOutcome.empty, Triple(0, true, "failed") to ManualSyncOutcome.failed,
            Triple(7, true, "partial") to ManualSyncOutcome.partial, Triple(7, false, "success") to ManualSyncOutcome.success,
            // Nothing written and one refused is no quiet night.
            Triple(0, true, "quarantined") to ManualSyncOutcome.failed, Triple(0, false, "quarantined") to ManualSyncOutcome.empty,
        )
        for ((sent, outcome) in cases) {
            val (imported, failed, word) = sent
            on("/api/oura/sync", """{"imported":$imported,"failed":$failed,"outcome":"$word"}""")
            assertEquals(outcome, repo(ConnectionProvider.oura).sync().outcome)
        }
        assertEquals(listOf(ManualSyncOutcome.failed, ManualSyncOutcome.partial), ManualSyncOutcome.entries.filter { it.isSetback })
    }

    @Test
    fun `too soon and a silent service are answers of the button, not errors, and neither is sent twice`() = onMain {
        on("/api/strava/sync", Answer.refusal(429, "rate_limited_self"))
        val strava = store(ConnectionProvider.strava)
        strava.syncNow()
        assertTrue(strava.syncState is ManualSyncState.RateLimited)
        assertNull(strava.error)
        assertEquals(1, sent("/api/strava/sync").size)
        on("/api/oura/sync", Answer(502, """{"data":null,"error":"Oura sync failed"}"""))
        on("/api/oura/status", CONNECTED)
        val oura = store(ConnectionProvider.oura)
        oura.syncNow()
        assertEquals(ManualSyncState.UpstreamUnavailable, oura.syncState)
        assertNull(oura.error)
        assertEquals(1, sent("/api/oura/sync").size)
        assertEquals(ManualSyncState.RateLimited(42.0), ManualSyncState.classify(HLError.RateLimited(42.0)))
    }

    @Test
    fun `anything else is a failure and stands in the error line alone`() = onMain {
        for (error in listOf(HLError.Server(500, null, "boom"), HLError.Server(422, "garmin.key_refused", "boom"), HLError.Canceled, CancellationException())) {
            assertNull(ManualSyncState.classify(error))
        }
        on("/api/polar/sync", Answer(500, """{"data":null,"error":"boom"}"""))
        on("/api/polar/status", CONNECTED)
        val store = store(ConnectionProvider.polar)
        store.syncNow()
        assertEquals(ManualSyncState.Idle, store.syncState)
        assertNotNull(store.error)
    }
}
