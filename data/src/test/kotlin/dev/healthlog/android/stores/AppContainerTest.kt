package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.context
import dev.healthlog.android.environment
import dev.healthlog.android.keychain
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.documents.DocumentUploadDraft
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.repositories.recoverOrDegradeStore
import dev.healthlog.android.repositories.runOnce
import dev.healthlog.android.services.CredentialHostBinding
import dev.healthlog.android.services.DocumentUploads
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.KeychainRead
import dev.healthlog.android.services.KeychainStoring
import dev.healthlog.android.services.MfaMethod
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.services.OidcAuthOutcome
import dev.healthlog.android.services.OidcAuthenticating
import dev.healthlog.android.services.OidcPKCE
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.OutlivingLoads
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.queryItems
import dev.healthlog.android.util.url
import dev.healthlog.android.widgetshared.ExternalTakeLog
import dev.healthlog.android.widgetshared.MedicationIntakeOutcome
import dev.healthlog.android.widgetshared.ResolvedDose
import dev.healthlog.android.widgetshared.ResolvedDoseLedger
import java.io.File
import java.time.Instant
import java.util.concurrent.Executors
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.RecordedRequest
import okio.ByteString.Companion.encodeUtf8
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Signing in, changing the account and signing out, with everything that is wired together. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppContainerTest {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val otherServer = TestServer()

    @get:Rule
    val folder = TemporaryFolder()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val defaults = InMemoryUserDefaults()
    private val shelf = SWRCache.makeInMemory(context)
    private val rows = OutboxStore.makeInMemory(context, PlainOutboxPayloads())

    /** Set: the server takes no writes. */
    private var isDown = false

    /** Set: the server refuses every write for good. */
    private var refuses = false

    /** Set: somebody took every dose before. */
    private var wasTakenElsewhere = false

    @Before
    fun useMain() {
        Dispatchers.setMain(main)
        ProfileTimeZoneBox.shared = ProfileTimeZoneBox(defaults)
        server.answer = ::answer
    }

    @After
    fun releaseMain() {
        letGoOfMain()
        main.close()
    }

    /** One server, two accounts: whoever holds `bearer-a` is "user-a". */
    private fun answer(request: RecordedRequest): Answer {
        val body = request.body?.utf8().orEmpty()
        val who = if (request.headers["Authorization"] == "Bearer bearer-b" || "b@example.org" in body) "b" else "a"
        val path = request.url.encodedPath
        return when {
            path == "/api/auth/login" || path == "/api/auth/native/token" -> session(who)
            path == "/api/version" -> Answer.data("""{"version":"1.51.0","features":["medication.bulk-already-taken"]}""")
            path == "/api/medications" ->
                Answer.data("""[{"id":"med-$who","name":"Medication of $who","dose":"10 mg","active":true,"schedules":[]}]""")
            path == "/api/medications/intake" && request.method == "GET" ->
                Answer.data("""[{"id":"intake-$who","medicationId":"med-$who","scheduledAt":"2026-12-23T06:00:00.000Z","status":"pending"}]""")
            // Read before a dose while the server has not said yet what it can do.
            request.method == "GET" && path.endsWith("/intake") -> Answer.data("""{"events":[],"meta":{}}""")
            request.method == "POST" && isDown -> Answer(503)
            request.method == "POST" && wasTakenElsewhere && path == "/api/medications/intake/bulk" ->
                Answer.data("""{"entries":[{"index":0,"status":"alreadyTaken","id":"intake-$who","takenAt":"2026-12-23T06:30:00.000Z","takenVia":"WEB"}]}""")
            request.method == "POST" && wasTakenElsewhere && path == "/api/medications/med-$who/intake" -> Answer.data(
                """{"id":"intake-2","medicationId":"med-$who","scheduledFor":"2026-12-23T11:00:00.000Z","takenAt":"2026-12-23T11:30:00.000Z","skipped":false,"alreadyTaken":true,"takenVia":"TELEGRAM"}""",
            )
            request.method == "POST" && refuses && path.startsWith("/api/medications") -> Answer.refusal(422, "medications.intake.invalid")
            path == "/api/auth/me/locale" -> Answer.data(request.body?.utf8().orEmpty())
            path == "/api/medications/intake/bulk" -> Answer.data("""{"entries":[{"index":0,"status":"updated","id":"intake-$who"}]}""")
            path == "/api/user/profile" -> Answer.data("""{"username":"user-$who","displayName":"Person $who","timezone":"Asia/Seoul"}""")
            path == "/api/auth/me" -> Answer.data("""{"id":"user-$who","modules":{"labs":false},"unitPreference":"imperial","glucoseUnit":"mmol/L"}""")
            else -> Answer.data("{}")
        }
    }

    private fun session(who: String) = Answer.data(
        """{"token":"bearer-$who","refreshToken":"refresh-$who","user":{"id":"user-$who","username":"user-$who","displayName":"Person $who"}}""",
    )

    private fun container(keychain: InMemoryKeychain, browser: OidcAuthenticating? = null, files: File? = null, isOnline: Boolean = true, store: OutboxStore = rows) = AppContainer(
        environment = environment(server),
        keychain = keychain,
        defaults = defaults,
        networkPathMonitor = { onUpdate -> onUpdate(NetworkPath(isOnline)) },
        openOutboxStore = { store },
        openCache = { shelf },
        webAuthenticationDriver = browser,
        filesDirectory = files,
        fileCipher = PlainOutboxPayloads(),
    )

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    private suspend fun waitUntil(what: String, condition: suspend () -> Boolean) {
        repeat(500) {
            if (condition()) return
            delay(10)
        }
        throw AssertionError("Waited in vain: $what")
    }

    private suspend fun AppContainer.signIn(who: String) {
        authStore.login("$who@example.org", "correct horse")
        assertNull(authStore.lastError)
        authStore.completeOnboarding()
        assertEquals("user-$who", (authStore.phase as AuthStore.Phase.Authenticated).user.id)
    }

    private suspend fun AppContainer.loadEverything() {
        medicationsStore.load(force = true)
        settingsStore.load()
        moduleGate.load()
    }

    @Test
    fun `signing out leaves nothing of the account`() = onMain {
        val keychain = keychain(server, signedIn = false)
        val container = container(keychain)
        container.signIn("a")
        container.loadEverything()
        assertEquals(listOf("Medication of a"), container.medicationsStore.medications.map { it.name })
        assertEquals("Person a", container.settingsStore.profile?.displayName)
        assertFalse(container.moduleGate.isEnabled("labs"))
        assertEquals("Asia/Seoul", ProfileTimeZoneBox.shared.current.id)
        waitUntil("the answers are stored") { shelf.rowCount() > 0 }
        keychain.setString("key", KeychainKey.storedAnswersKey)

        container.authStore.logout()
        container.auth.revokeTask?.join()

        assertEquals(AuthStore.Phase.Unauthenticated, container.authStore.phase)
        assertEquals(setOf(KeychainKey.serverURL, KeychainKey.deviceID, KeychainKey.lastSessionUserID), keychain.keys)
        assertEquals(0, shelf.rowCount())
        assertTrue(container.medicationsStore.medications.isEmpty() && container.medicationsStore.todayIntakes.isEmpty())
        assertNull(container.settingsStore.profile)
        assertNull(container.moduleGate.modules)
        val left = defaults.keys.associateWith { defaults.string(it) ?: defaults.stringArray(it)?.toString().orEmpty() }
        assertEquals("$left", emptyMap<String, String>(), left.filter { (key, value) -> "user-a" in key + value || "of a" in value })
    }

    @Test
    fun `the next account neither sees nor sends what the first one left`() = onMain {
        val container = container(keychain(server, signedIn = false))
        container.signIn("a")
        container.loadEverything()
        isDown = true
        container.medicationsStore.mark("intake-a", IntakeStatus.taken)
        assertEquals(1, container.outbox.pendingCount())
        container.authStore.logout()
        isDown = false
        assertEquals("a sign-out keeps what waits for its owner", 1, container.outbox.pendingCount())

        server.requests.clear()
        container.signIn("b")
        container.loadEverything()
        assertEquals(listOf("Medication of b"), container.medicationsStore.medications.map { it.name })
        assertEquals("Person b", container.settingsStore.profile?.displayName)
        delay(300)
        assertEquals(emptyList<String>(), server.asked.filter { it.startsWith("POST /api/medications") })
        assertEquals(1, container.outbox.pendingCount())
        container.authStore.logout()

        server.requests.clear()
        container.signIn("a")
        waitUntil("the dose goes out") { container.outbox.pendingCount() == 0 }
        val late = server.requests.single { it.method == "POST" && it.url.encodedPath == "/api/medications/intake/bulk" }
        assertEquals("Bearer bearer-a", late.headers["Authorization"])
        assertTrue("med-a" in late.body?.utf8().orEmpty())
    }

    /** As `LogoutCompletenessTests.swift`: whatever the container holds of an account is on the list. */
    @Test
    fun `every store of the container is on the list of the sign-out`() {
        val container = container(keychain(server))
        val held = listOf(container, container.bodyData, container.overview).flatMap { holder ->
            holder.javaClass.declaredFields.filter { LogoutClearable::class.java.isAssignableFrom(it.type) }
                .map { it.isAccessible = true; it.get(holder) as LogoutClearable }
        }.distinct()
        assertTrue("$held", held.size >= 12)
        assertEquals(held.map { it.javaClass.simpleName }.sorted(), container.logoutClearables.map { it.javaClass.simpleName }.sorted())
    }

    @Test
    fun `a dose the server refuses later is not gone without a word`() = onMain {
        val container = container(keychain(server, signedIn = false))
        container.start()
        container.signIn("a")
        container.loadEverything()
        isDown = true
        container.medicationsStore.mark("intake-a", IntakeStatus.taken)
        waitUntil("it waits") { container.syncStateStore.pendingOutboxCount == 1 }
        isDown = false
        refuses = true
        container.outboxReplay.runOnce()
        waitUntil("the loss is told") { container.syncStateStore.showsFailedDrop }
        assertEquals(SyncAttention.FailedWrites(1), container.syncStateStore.attention(HLClock.now()))
        assertFalse(container.syncStateStore.showsDrainConfirmation)
        assertTrue("told by the shell", container.outboxReplay.alreadyTakenNotifier != null)
    }

    @Test
    fun `a dose that lay in a broken file is told at the start, also without a network`() = onMain {
        val files = folder.newFolder()
        val slot = Instant.parse("2026-12-23T06:00:00Z")
        val ledger = ResolvedDoseLedger(files.resolve(ResolvedDoseLedger.filename))
        ledger.record(
            ResolvedDose(
                medicationId = "med-a", slotAt = slot, takenAt = HLClock.now(), source = "ANDROID", outcome = MedicationIntakeOutcome.taken,
                origin = ResolvedDose.ownWriteOrigin, writeKey = "key-1", awaitsUpload = true,
            ),
        )
        val file = context.getDatabasePath(OutboxStore.storeName).also { it.parentFile!!.mkdirs() }
        file.writeBytes(ByteArray(8192) { 7 })
        val store = OutboxStore.recoverOrDegradeStore(context, PlainOutboxPayloads())
        val container = container(keychain(server), files = files, isOnline = false, store = store)
        container.start()
        waitUntil("the loss is told") { container.syncStateStore.showsFailedDrop }
        assertEquals(SyncAttention.FailedWrites(1), container.syncStateStore.attention(HLClock.now()))
        assertFalse(ledger.contains("med-a", slot))
    }

    @Test
    fun `every dose taken elsewhere is told, one after the other and while somebody can see it`() = onMain {
        val container = container(keychain(server, signedIn = false))
        val notice = container.alreadyTakenNotice.also { it.hold = 200.milliseconds }
        container.start()
        container.signIn("a")
        container.loadEverything()
        isDown = true
        container.medicationsStore.mark("intake-a", IntakeStatus.taken)
        container.medicationsStore.logIntakeFree("med-a", takenAt = HLClock.now(), skipped = false, scheduledFor = Instant.parse("2026-12-23T11:00:00Z"))
        assertEquals(2, container.outbox.pendingCount())
        isDown = false
        wasTakenElsewhere = true
        val before = container.medicationsStore.dosesSettledByOutbox
        container.outboxReplay.runOnce()
        waitUntil("both are told, and an open page reads again") { container.medicationsStore.dosesSettledByOutbox > before }
        assertEquals(0, container.outbox.pendingCount())

        // The connection came back with the app in a pocket.
        val first = checkNotNull(notice.current)
        delay(500)
        assertEquals("nobody has seen it", first, notice.current)
        assertEquals("nor when the process ends", first, AlreadyTakenNoticeStore(defaults).current)

        val told = mutableListOf<MedicationAlreadyTaken>()
        notice.isVisible = true
        waitUntil("both have had their time") {
            notice.current?.let { if (it != told.lastOrNull()) told += it }
            notice.current == null
        }
        assertEquals(listOf("2026-12-23T06:30:00Z", "2026-12-23T11:30:00Z"), told.map { it.takenAt.toString() }.sorted())
        assertNull(AlreadyTakenNoticeStore(defaults).current)
    }

    @Test
    fun `a document given up while nobody looked is told at the next opening, once`() = onMain {
        val files = folder.root
        val keychain = keychain(server)
        val survivors = folder.newFolder("survivors")
        val draft = DocumentUploadDraft("PDF".encodeUtf8(), filename = "scan.pdf", mimeType = "application/pdf")
        container(keychain, files = files).bodyData.documentUploads.keeping(draft) { File(files, "uploads").copyRecursively(survivors) }
        survivors.copyRecursively(File(files, "uploads"), overwrite = true)

        val answers = server.answer
        server.answer = { if (it.url.encodedPath.startsWith("/api/documents")) Answer.refusal(422, "documents.inbound.invalid") else answers(it) }
        // A process the system started for the job. No page is ever there.
        assertTrue(container(keychain, files = files).bodyData.documentUploads.resume())
        assertEquals(1, server.asked.count { it == "POST /api/documents/inbound" })

        val opened = container(keychain, files = files)
        opened.noteGivenUpUploads(isInFront = true)
        assertEquals(listOf(DocumentUploads.discardKind), opened.syncStateStore.discardedWrites.map { it.kind })
        assertEquals(SyncAttention.FailedWrites(1), opened.syncStateStore.attention(HLClock.now()))
        opened.noteGivenUpUploads(isInFront = true)
        val again = container(keychain, files = files)
        again.noteGivenUpUploads(isInFront = true)
        assertEquals(1 to 0, opened.syncStateStore.discardedWrites.size to again.syncStateStore.discardedWrites.size)
    }

    @Test
    fun `after all data is deleted nothing that waited here comes back, and the account stays`() = onMain {
        val files = folder.root
        val container = container(keychain(server, signedIn = false), files = files)
        container.signIn("a")
        container.loadEverything()
        val now = HLClock.now()
        container.externalTakeLog.record("med-a", now, ExternalTakeLog.Source.notification, ExternalTakeLog.Binding("row-1", "key-1"), takenAt = now, now = now)
        val survivors = folder.newFolder("survivors")
        val draft = DocumentUploadDraft("PDF".encodeUtf8(), filename = "scan.pdf", mimeType = "application/pdf")
        container.bodyData.documentUploads.keeping(draft) { File(files, "uploads").copyRecursively(survivors) }
        survivors.copyRecursively(File(files, "uploads"), overwrite = true)
        assertTrue("a file waits", File(files, "uploads").listFiles().orEmpty().isNotEmpty())

        container.wipeLocalDataAfterServerReset()

        assertTrue(container.medicationsStore.medications.isEmpty())
        assertEquals("no file", emptyList<File>(), File(files, "uploads").listFiles().orEmpty().toList())
        container.bodyData.documentUploads.resume()
        assertEquals("and none is sent", 0, server.asked.count { it == "POST /api/documents/inbound" })
        assertFalse("no undo for a dose that is gone", File(files, ExternalTakeLog.filename).exists())
        assertEquals("user-a", (container.authStore.phase as AuthStore.Phase.Authenticated).user.id)
    }

    @Test
    fun `an account without a language gets the one of this device, once`() = onMain {
        val container = container(keychain(server, signedIn = false))
        container.signIn("a")
        container.settingsStore.load()
        assertEquals("en", container.settingsStore.profile?.locale)
        container.settingsStore.load()
        assertEquals(1, server.asked.count { it == "PUT /api/auth/me/locale" })
        container.authStore.logout()
        assertFalse(defaults.bool(SettingsStore.accountLanguageBackfillSettledKey))
    }

    @Test
    fun `the formats of the account are there for every page, and go with it`() = onMain {
        val answers = server.answer
        server.answer = {
            if (it.url.encodedPath == "/api/user/profile") {
                Answer.data("""{"username":"user-a","locale":"de","timeFormat":"H12","dateFormat":"YMD"}""")
            } else {
                answers(it)
            }
        }
        val container = container(keychain(server, signedIn = false))
        container.signIn("a")
        container.settingsStore.load()
        assertEquals("H12", defaults.string("hl.settings.timeFormat"))
        assertEquals("YMD", defaults.string("hl.settings.dateFormat"))
        assertEquals("a language that is set stays", 0, server.asked.count { it == "PUT /api/auth/me/locale" })
        container.authStore.logout()
        assertEquals(null to null, defaults.string("hl.settings.timeFormat") to defaults.string("hl.settings.dateFormat"))
    }

    @Test
    fun `the date format is read as chosen, and an unknown one as the server names it for older apps`() = onMain {
        val answers = server.answer
        var formats = ""
        server.answer = { if (it.url.encodedPath == "/api/user/profile") Answer.data("""{"username":"user-a","locale":"de",$formats}""") else answers(it) }
        for ((answer, shown) in listOf(
            """"dateFormat":"DMY","dateFormatExact":"DMY_SLASH"""" to "DMY_SLASH",
            """"dateFormat":"DMY","dateFormatExact":"DMY_DASH"""" to "DMY",
            """"dateFormat":"MDY"""" to "MDY",
            """"dateFormat":"QUARTERS"""" to "QUARTERS",
        )) {
            formats = answer
            val container = container(keychain(server, signedIn = false))
            container.signIn("a")
            container.settingsStore.load()
            assertEquals(answer, shown, defaults.string("hl.settings.dateFormat"))
            container.authStore.logout()
        }
    }

    @Test
    fun `slashes go out as the date format, and dots leave them again`() = onMain {
        val answers = server.answer
        val sent = mutableListOf<String>()
        var stored = "DMY_SLASH"
        server.answer = {
            if (it.url.encodedPath == "/api/user/profile") {
                if (it.method == "PATCH") {
                    sent += it.body?.utf8().orEmpty()
                    stored = Json.parseToJsonElement(sent.last()).jsonObject.getValue("dateFormat").jsonPrimitive.content
                }
                Answer.data("""{"username":"user-a","locale":"de","dateFormat":"DMY","dateFormatExact":"$stored"}""")
            } else {
                answers(it)
            }
        }
        val container = container(keychain(server, signedIn = false))
        container.signIn("a")
        container.settingsStore.load()
        assertTrue(container.settingsStore.setDateFormat("DMY"))
        assertEquals("DMY", defaults.string("hl.settings.dateFormat"))
        assertTrue(container.settingsStore.setDateFormat("DMY_SLASH"))
        assertEquals("DMY_SLASH", defaults.string("hl.settings.dateFormat"))
        assertEquals(listOf("""{"dateFormat":"DMY"}""", """{"dateFormat":"DMY_SLASH"}"""), sent)
    }

    @Test
    fun `a new install is dark, whatever the phone says`() {
        assertEquals(AppearanceMode.dark, container(keychain(server)).settingsStore.appearance)
        defaults.set("system", "hl.settings.appearance")
        assertEquals(AppearanceMode.system, container(keychain(server)).settingsStore.appearance)
    }

    @Test
    fun `a session the server ended is taken down`() = onMain {
        val keychain = keychain(server, signedIn = false)
        val container = container(keychain)
        container.signIn("a")
        container.loadEverything()
        server.answer = { Answer.refusal(401, if (it.url.encodedPath == "/api/auth/refresh") "auth.refresh.revoked" else "auth.token.expired") }
        container.medicationsStore.load(force = true)
        waitUntil("the sign-in page") { container.authStore.phase is AuthStore.Phase.Unauthenticated }
        assertTrue(container.medicationsStore.medications.isEmpty())
        assertNull(keychain.getString(KeychainKey.authToken))
        assertNull(keychain.getString(KeychainKey.refreshToken))
        assertEquals(0, shelf.rowCount())
    }

    /**
     * The list of medications comes through the cache, and the sign-out stops
     * what is fetched for it. The request for the list itself is the one that
     * reports the end: it must not be stopped half way through the sign-out it
     * started.
     */
    @Test
    fun `a session that ends under a stored list is taken down as well`() = onMain {
        val keychain = keychain(server, signedIn = false)
        val container = container(keychain)
        val answers = server.answer
        for (who in listOf("a", "b")) {
            server.answer = answers
            container.signIn(who)
            container.loadEverything()
            server.answer = {
                when (it.url.encodedPath) {
                    "/api/medications" -> Answer.refusal(401, "auth.token.expired")
                    "/api/auth/refresh" -> Answer.refusal(401, "auth.refresh.revoked")
                    else -> answers(it)
                }
            }
            container.medicationsStore.load(force = true)
            waitUntil("the sign-in page after $who") { container.authStore.phase is AuthStore.Phase.Unauthenticated }
            assertNull(keychain.getString(KeychainKey.authToken))
            assertTrue(container.medicationsStore.medications.isEmpty())
            assertEquals(0, shelf.rowCount())
        }
    }

    // MARK: - The address could not be read at the start

    /** As the app is built when the Keystore gives no answer: no address, though the session is there. */
    private fun containerWithoutAddress(keychain: KeychainStoring, isSealed: Boolean = false) = AppContainer(
        environment = AppEnvironment(baseURL = null, bundleID = "dev.healthlog.app", appVersion = "1.7.0", buildNumber = "1", isAddressSealed = isSealed),
        keychain = keychain,
        defaults = defaults,
        networkPathMonitor = { onUpdate -> onUpdate(NetworkPath(true)) },
        openOutboxStore = { rows },
        openCache = { shelf },
        webAuthenticationDriver = null,
    )

    private suspend fun AppContainer.leaveOneWaiting() =
        outbox.enqueue(OutboxQueue.Operation(kind = OutboxKind.updateMedication, payload = OutboxQueue.Payloads.encode(OutboxQueue.Payloads.DeleteMedication("med-1"))))

    @Test
    fun `the same address typed again keeps the session and what waits`() = onMain {
        val keychain = keychain(server)
        val container = containerWithoutAddress(keychain)
        container.leaveOneWaiting()
        container.adoptServerAddressFromSignIn(server.baseURL)
        assertEquals(1, container.outbox.pendingCount())
        assertEquals("bearer-1", keychain.getString(KeychainKey.authToken))
        assertEquals(server.baseURL, container.environment.baseURL)
    }

    @Test
    fun `without a stored address the session itself says which server it belongs to`() = onMain {
        val keychain = keychain(server)
        keychain.remove(KeychainKey.serverURL)
        keychain.setString(checkNotNull(CredentialHostBinding.fingerprint(server.baseURL)), KeychainKey.credentialHostFingerprint)
        val container = containerWithoutAddress(keychain)
        container.leaveOneWaiting()
        container.adoptServerAddressFromSignIn(server.baseURL)
        assertEquals(1, container.outbox.pendingCount())
        assertEquals("bearer-1", keychain.getString(KeychainKey.authToken))
    }

    @Test
    fun `another address is still another server`() = onMain {
        val keychain = keychain(server)
        val container = containerWithoutAddress(keychain)
        container.leaveOneWaiting()
        container.adoptServerAddressFromSignIn(otherServer.baseURL)
        assertEquals(0, container.outbox.pendingCount())
        assertNull(keychain.getString(KeychainKey.authToken))
        assertEquals(otherServer.baseURL, container.environment.baseURL)
    }

    /** The Keystore gives no answer: whose session it is cannot be known, so nothing is thrown away. */
    @Test
    fun `an address that cannot be compared throws nothing away`() = onMain {
        val inner = keychain(server)
        val sealed = object : KeychainStoring by inner {
            override fun getData(forKey: String) = if (forKey == KeychainKey.serverURL) null else inner.getData(forKey)
            override fun getString(forKey: String) = if (forKey == KeychainKey.serverURL) null else inner.getString(forKey)
            override fun readData(forKey: String) =
                if (forKey == KeychainKey.serverURL) KeychainRead.Unavailable("no answer") else inner.readData(forKey)
        }
        val container = containerWithoutAddress(sealed)
        container.leaveOneWaiting()
        val error = try {
            container.adoptServerAddressFromSignIn(server.baseURL)
            null
        } catch (error: HLError) {
            error
        }
        assertTrue("$error", error != null)
        assertEquals(1, container.outbox.pendingCount())
        assertEquals("bearer-1", inner.getString(KeychainKey.authToken))
    }

    /** The phone has not been unlocked since it started: the address is there and cannot be read. */
    @Test
    fun `an address the Keystore holds back is read again and not asked for`() = onMain {
        val inner = keychain(server)
        var isSealed = true
        val sealed = object : KeychainStoring by inner {
            override fun getData(forKey: String) = if (isSealed) null else inner.getData(forKey)
            override fun getString(forKey: String) = if (isSealed) null else inner.getString(forKey)
            override fun readData(forKey: String) = if (isSealed) KeychainRead.Unavailable("locked") else inner.readData(forKey)
        }
        val container = containerWithoutAddress(sealed, isSealed = true)
        assertTrue("it is there, it could not be read", container.backendAvailability.hasServerAddress)
        assertFalse(container.resolveSealedEnvironment())
        assertNull(container.environment.baseURL)
        isSealed = false
        assertTrue(container.resolveSealedEnvironment())
        assertEquals(server.baseURL, container.environment.baseURL)
        assertFalse(container.environment.isAddressSealed)
        assertTrue(container.backendAvailability.hasServerAddress)
    }

    /** A load that outlives its page finds the token refused. The wipe ends that load, and must not end with it. */
    @Test
    fun `a wipe begun by a load it ends goes through`() = onMain {
        val container = container(keychain(server))
        container.authStore.bootstrap()
        container.loadEverything()
        assertTrue(container.medicationsStore.medications.isNotEmpty())
        OutlivingLoads.shared.start { container.performFullLocalLogout(LogoutReason.tokenExpired) }.join()
        assertEquals(emptyList<Any>(), container.medicationsStore.medications)
        assertEquals(0, shelf.rowCount())
        assertTrue(OutlivingLoads.shared.isIdle)
    }

    @Test
    fun `another server begins with nothing`() = onMain {
        val keychain = keychain(server, signedIn = false)
        val container = container(keychain)
        container.signIn("a")
        container.loadEverything()
        isDown = true
        container.medicationsStore.mark("intake-a", IntakeStatus.taken)
        waitUntil("the answers are stored") { shelf.rowCount() > 0 }
        keychain.setString("key", KeychainKey.storedAnswersKey)
        container.switchServer(to = otherServer.baseURL)
        assertEquals(0, container.outbox.pendingCount())
        assertEquals(0, shelf.rowCount())
        assertEquals(otherServer.baseURL.absoluteString, keychain.getString(KeychainKey.serverURL))
        assertEquals(setOf(KeychainKey.serverURL, KeychainKey.serverURLExplicitHostFingerprint), keychain.keys)
        assertEquals(AuthStore.Phase.Unauthenticated, container.authStore.phase)
        assertEquals("no word about the old session", emptyList<String>(), otherServer.asked)
    }

    @Test
    fun `a stored session is there before anything is asked`() = onMain {
        val container = container(keychain(server))
        container.authStore.bootstrap()
        assertEquals("hermetic-user", (container.authStore.phase as AuthStore.Phase.Authenticated).user.id)
        assertEquals(emptyList<String>(), server.asked)
    }

    // MARK: - The browser

    private class Browser(val answer: (URL) -> OidcAuthOutcome) : OidcAuthenticating {
        var opened: URL? = null

        override suspend fun authenticate(loginURL: URL, callbackScheme: String): OidcAuthOutcome {
            opened = loginURL
            assertEquals("healthlog", callbackScheme)
            return answer(loginURL)
        }
    }

    private fun callback(address: String) = OidcAuthOutcome.Callback(checkNotNull(url(address)))

    @Test
    fun `signing in through the browser proves with PKCE who began`() = onMain {
        val browser = Browser { callback("healthlog://login-callback?code=hlh_1") }
        val container = container(keychain(server, signedIn = false), browser)
        container.authStore.loginWithWebLogin()
        assertNull(container.authStore.lastError)
        assertTrue(container.authStore.phase is AuthStore.Phase.Authenticating)

        val opened = checkNotNull(browser.opened)
        assertEquals("/api/auth/native/login", opened.path)
        val exchange = Json.parseToJsonElement(server.requests.single().body?.utf8().orEmpty()).jsonObject
        assertEquals("hlh_1", exchange.getValue("code").jsonPrimitive.content)
        val verifier = exchange.getValue("codeVerifier").jsonPrimitive.content
        assertEquals(listOf("code_challenge" to OidcPKCE.s256Challenge(verifier)), opened.queryItems)
    }

    @Test
    fun `a closed browser shows the password form and no error`() = onMain {
        val container = container(keychain(server, signedIn = false), Browser { OidcAuthOutcome.Canceled })
        container.authStore.loginWithWebLogin()
        assertNull(container.authStore.lastError)
        assertTrue(container.authStore.passwordFallbackRevealed)
        assertFalse(container.authStore.isWorking)
        assertEquals(emptyList<String>(), server.asked)
    }

    @Test
    fun `an answer of the browser without a code says why`() = onMain {
        val browser = Browser { callback("healthlog://login-callback?error=no_session") }
        val container = container(keychain(server, signedIn = false), browser)
        container.authStore.loginWithWebLogin()
        assertEquals(HLError.Unknown("onboarding.webLogin.error.noSession"), container.authStore.lastError)
        assertTrue(container.authStore.passwordFallbackRevealed)
        assertEquals(emptyList<String>(), server.asked)
    }

    @Test
    fun `a wrong password is no expired session`() = onMain {
        server.answer = { Answer.refusal(401, "auth.invalid_credentials") }
        val container = container(keychain(server, signedIn = false))
        container.authStore.login("a@example.org", "wrong horse")
        val error = container.authStore.lastError as HLError.Server
        assertEquals(401, error.status)
        assertEquals("onboarding.auth.error.invalidCredentials", error.message)
        assertEquals(1, server.requests.size)
    }

    @Test
    fun `a proxy's 401 is no wrong password`() = onMain {
        server.answer = { Answer(401, "<html>sign in to the proxy</html>") }
        val container = container(keychain(server, signedIn = false))
        container.authStore.login("a@example.org", "correct horse")
        assertEquals("Server error. We're looking into it.", container.authStore.lastError?.userFacingDescription)
    }

    @Test
    fun `a second factor is asked for and a wrong code asks again`() = onMain {
        server.answer = {
            when {
                it.url.encodedPath == "/api/auth/login" ->
                    Answer(200, """{"data":null,"error":null,"meta":{"mfaRequired":true,"mfaTicket":"ticket-1","methods":["totp","recovery","later"]}}""")
                "123456" in it.body?.utf8().orEmpty() -> session("a")
                else -> Answer(401, """{"data":null,"error":"Invalid code"}""")
            }
        }
        val store = container(keychain(server, signedIn = false)).authStore
        store.login("a@example.org", "correct horse")
        assertTrue(store.mfaChallenge?.offersRecovery == true && store.mfaChallenge?.offersWebAuthn == false)
        store.verifyMFA(MfaMethod.totp, "000000")
        assertTrue("still asking", store.mfaChallenge != null && store.lastError != null)
        store.verifyMFA(MfaMethod.totp, "123456")
        assertNull(store.mfaChallenge)
        assertTrue(store.phase is AuthStore.Phase.Authenticating)
    }
}
