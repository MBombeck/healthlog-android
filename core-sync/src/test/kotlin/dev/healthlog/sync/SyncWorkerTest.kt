package dev.healthlog.sync

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.changes.Change
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.response.ChangesResponse
import androidx.health.connect.client.response.ReadRecordsResponse
import androidx.health.connect.client.units.Mass
import androidx.work.ListenableWorker.Result
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import dev.healthlog.sync.api.HealthLogApi
import dev.healthlog.sync.health.DataGroup
import dev.healthlog.sync.health.HealthConnectGate
import dev.healthlog.sync.health.RecordKinds
import dev.healthlog.sync.sync.SyncWorker
import dev.healthlog.sync.sync.TypeState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.InputStream
import java.io.OutputStream
import java.lang.reflect.Proxy
import java.security.Key
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.Security
import java.security.cert.Certificate
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/** Whole runs of the worker, against a server that cannot store everything and a Health Connect that cannot read everything. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SyncWorkerTest {
    private val context = RuntimeEnvironment.getApplication()
    private val server = MockWebServer()
    private val host = SyncHost(context, World)
    private val state get() = host.appState

    @Before
    fun pairedWithItsHistoryIn() {
        Security.addProvider(FakeKeystore)
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        installHealthConnect(context)
        server.start()
        SyncHost.install(host)
        runBlocking {
            host.disconnect()
            state.savePairing(server.url("/").toString(), FakeKeystore.seal("token"))
            state.agree(DataGroup.entries.toSet(), setOf(DataGroup.BODY))
            host.syncStore.save("${state.pairingId()}/WeightRecord", TypeState(changesToken = "token", backfillDone = true, counted = true))
        }
    }

    @After
    fun leaveNothingBehind() {
        runBlocking { host.disconnect() }
        SyncHost.install(null)
        server.close()
        Security.removeProvider(FakeKeystore.name)
    }

    private fun answers(body: String) = server.enqueue(MockResponse.Builder().body(body).build())

    private fun serverWantsWeights() =
        answers("""{"data":{"wantedTypes":["WeightRecord"],"limits":{"batchesPerMinute":6000}},"error":null}""")

    private suspend fun run(attempt: Int = 0): Result =
        TestListenableWorkerBuilder<SyncWorker>(context, workDataOf(SyncWorker.KEY_TRIGGER to SyncWorker.TRIGGER_PERIODIC))
            .setRunAttemptCount(attempt).build().doWork()

    /** One run that has a weight to send, against a server that gives [answers] for it, one after the other. */
    private suspend fun runWithAWeight(attempt: Int, vararg answers: String): Pair<Result, List<String?>> {
        host.healthConnect = { healthConnect(listOf(UpsertionChange(weight))) }
        serverWantsWeights()
        for (answer in answers) answers("""{"data":{"results":[{"kind":"record","index":0,$answer}]},"error":null}""")
        val before = server.requestCount
        val result = run(attempt)
        val requests = List(server.requestCount - before) { server.takeRequest(10, TimeUnit.SECONDS)!! }
        return result to requests.mapNotNull { it.headers["Idempotency-Key"] }
    }

    private suspend fun token() = host.syncStore.load("${state.pairingId()}/WeightRecord").changesToken

    @Test
    fun `a reading the server had trouble storing is sent again under a new key`() = runBlocking {
        val (_, keys) = runWithAWeight(attempt = 0, """"status":"rejected","reason":"upsert_failed"""", """"status":"inserted"""")
        assertEquals("the server must not hand out its first answer again", 2, keys.toSet().size)
        assertEquals("next", token())
    }

    @Test
    fun `a reading the server cannot store holds the change log back for two retries, and is then counted as left out`() = runBlocking {
        val failed = """"status":"skipped","reason":"write_failed""""
        val keys = mutableListOf<String?>()
        for (attempt in 0..1) {
            val (result, sent) = runWithAWeight(attempt, failed, failed)
            assertEquals(Result.retry(), result)
            assertEquals("token", token())
            keys += sent
        }
        val (result, sent) = runWithAWeight(attempt = 2, failed, failed)
        assertEquals(Result.success(), result)
        assertEquals("next", token())
        // The first of each run is the same batch, the second asks anew each time.
        assertEquals(4, (keys + sent).toSet().size)
        val status = state.status.first()
        assertEquals(1L, status.runs.sumOf { it.skipped["write_failed"] ?: 0 })
        assertEquals("the screen does not call that all", SyncError.SERVER, status.lastError)
    }

    @Test
    fun `a server error moves nothing`() = runBlocking {
        host.healthConnect = { healthConnect(listOf(UpsertionChange(weight))) }
        for (code in listOf(500, 502, 503, 504)) {
            serverWantsWeights()
            server.enqueue(MockResponse.Builder().code(code).build())
            assertEquals(Result.retry(), run())
            assertEquals("token", token())
        }
    }

    @Test
    fun `a type Health Connect cannot read keeps its place, and the run does not pass for complete`() = runBlocking {
        host.healthConnect = { healthConnect(emptyList(), broken = IllegalArgumentException("weight must not be negative")) }
        serverWantsWeights()
        assertEquals(Result.success(), run())
        assertEquals("token", token())
        assertEquals(SyncError.HEALTH_CONNECT_BUSY, state.status.first().lastError)

        runWithAWeight(attempt = 0, """"status":"inserted"""")
        assertEquals("next", token())
        assertEquals(null, state.status.first().lastError)
    }

    @Test
    fun `a reading of which the server refused a part is sent once and stands as partly stored in the history`() = runBlocking {
        val (result, keys) = runWithAWeight(attempt = 0, """"status":"inserted","refusedRows":{"count":1,"reason":"unwritable"}""")
        assertEquals(Result.success(), result)
        assertEquals(1, keys.size)
        assertEquals("next", token())
        val run = state.status.first().runs.first()
        assertEquals(Triple(1, 0L, 1L), Triple(run.sent, run.stored, run.partial))
        assertEquals(null, state.status.first().lastError)
    }

    @Test
    fun `a reading the server's database refuses is sent once and passed over, and the run says so`() = runBlocking {
        val (result, keys) = runWithAWeight(attempt = 0, """"status":"skipped","reason":"unwritable"""")
        assertEquals(Result.success(), result)
        assertEquals(1, keys.size)
        assertEquals("next", token())
        val status = state.status.first()
        assertEquals(mapOf("unwritable" to 1L), status.runs.first().skipped)
        assertEquals(1, status.lastDropped)
        assertEquals(SyncError.SERVER, status.lastError)
    }

    @Test
    fun `what the server asks for again goes out under a new key, and a retry of it under the same one`() = runBlocking {
        host.healthConnect = { healthConnect(listOf(UpsertionChange(weight))) }
        // The same batch every time; HealthLog hands out its first answer to a key it has seen for a day.
        val keys = listOf(
            "",
            ""","rereads":{"WeightRecord":{"key":"k1","from":null}}""",
            ""","rereads":{"WeightRecord":{"key":"k1","from":"2026-11-01T00:00:00.000Z"}}""",
            ""","rereads":{"WeightRecord":{"key":"k2","from":null}}""",
        ).map { asks ->
            answers("""{"data":{"wantedTypes":["WeightRecord"],"limits":{"batchesPerMinute":6000}$asks},"error":null}""")
            answers("""{"data":{"results":[{"kind":"record","index":0,"status":"inserted"}]},"error":null}""")
            val before = server.requestCount
            run()
            List(server.requestCount - before) { server.takeRequest(10, TimeUnit.SECONDS)!! }.mapNotNull { it.headers["Idempotency-Key"] }.first()
        }
        assertEquals("the same request, moved or not", keys[1], keys[2])
        assertEquals(3, keys.toSet().size)
    }

    @Test
    fun `a code goes out without its gaps and capitals, and a mistyped one is called not valid`() = runBlocking {
        answers("""{"data":{"features":["health-connect.sync"]},"error":null}""")
        server.enqueue(MockResponse.Builder().code(422).body("""{"data":null,"error":"Invalid"}""").build())
        val before = server.requestCount
        assertEquals(SyncHost.PairResult.CodeInvalid, host.pair(server.url("/").toString(), " Hcp_ 01AB\u00a023cd "))
        val asked = List(server.requestCount - before) { server.takeRequest(10, TimeUnit.SECONDS)!! }.last()
        assertTrue(""""code":"hcp_01ab23cd"""" in asked.body!!.utf8())
    }

    @Test
    fun `a first import with a type Health Connect cannot read is not over`() = runBlocking {
        host.syncStore.save("${state.pairingId()}/WeightRecord", TypeState(changesToken = "token"))
        host.healthConnect = { healthConnect(emptyList(), broken = IllegalArgumentException("weight must not be negative")) }
        serverWantsWeights()
        run()
        assertEquals(true, state.status.first().backfillPending)
    }
}

internal fun installHealthConnect(context: Context) {
    val shadow = shadowOf(context.packageManager)
    shadow.installPackage(
        PackageInfo().apply {
            packageName = HealthConnectGate.PROVIDER
            longVersionCode = Int.MAX_VALUE.toLong()
            applicationInfo = ApplicationInfo().apply {
                packageName = HealthConnectGate.PROVIDER
                enabled = true
            }
        },
    )
    val service = ComponentName(HealthConnectGate.PROVIDER, "${HealthConnectGate.PROVIDER}.HealthDataService")
    shadow.addServiceIfNotPresent(service)
    shadow.addIntentFilterForService(service, IntentFilter("androidx.health.ACTION_BIND_HEALTH_DATA_SERVICE"))
}

/** The app around the sync, which has nothing to say here. */
internal object World : SyncEnvironment {
    override val appVersion = "1"
    override val allowsHttp = true
    override fun httpClient() = HealthLogApi.defaultClient()
    override fun mayRun() = true
    override fun historyFrom(): Instant? = null
    override suspend fun afterRun() = Unit
    override fun progressNotification(stop: PendingIntent) = Notification()
    override fun hearsProblems() = true
    override fun showProblem(code: String) = Unit
    override fun clearProblem() = Unit
}

private val weight = WeightRecord(
    time = Instant.now(), zoneOffset = ZoneOffset.UTC, weight = Mass.kilograms(80.0),
    metadata = Metadata.manualEntryWithId("6f1c1b1e-2f0a-4a4e-9c57-0d3a0f5b7a11"),
)

/** Everything is allowed, and the change log has [changes]. With [broken] it cannot be read. */
internal fun healthConnect(changes: List<Change>, broken: Exception? = null, next: String = "next", hasMore: Boolean = false): HealthConnectClient {
    val permissions = fake<PermissionController> { name ->
        if (name == "getGrantedPermissions") RecordKinds.permissions(RecordKinds.all) else error(name)
    }
    val features = fake<HealthConnectFeatures> { name ->
        if (name == "getFeatureStatus") HealthConnectFeatures.FEATURE_STATUS_AVAILABLE else error(name)
    }
    return fake { name ->
        when (name) {
            "getPermissionController" -> permissions
            "getFeatures" -> features
            "getChangesToken" -> "token"
            "getChanges" -> if (broken != null) throw broken else ChangesResponse(changes, next, hasMore = hasMore, changesTokenExpired = false)
            "aggregateGroupByDuration", "aggregateGroupByPeriod" -> emptyList<Any>()
            "readRecords" -> ReadRecordsResponse(emptyList<Record>(), null)
            else -> error(name)
        }
    }
}

private inline fun <reified T : Any> fake(crossinline answer: (String) -> Any?): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> answer(method.name) } as T

/** Robolectric has no Android keystore. This one holds the app's one key. */
internal object FakeKeystore : Provider("AndroidKeyStore", 1.0, "for tests") {
    private fun readResolve(): Any = FakeKeystore
    private val key = SecretKeySpec(ByteArray(32) { 7 }, "AES")

    init {
        put("KeyStore.AndroidKeyStore", Spi::class.java.name)
    }

    fun seal(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(plain.toByteArray()))
    }

    class Spi : KeyStoreSpi() {
        override fun engineGetKey(alias: String, password: CharArray?): Key = key
        override fun engineContainsAlias(alias: String) = true
        override fun engineIsKeyEntry(alias: String) = true
        override fun engineSize() = 1
        override fun engineLoad(stream: InputStream?, password: CharArray?) = Unit
        override fun engineDeleteEntry(alias: String) = Unit
        override fun engineAliases(): Enumeration<String> = Collections.emptyEnumeration()
        override fun engineGetCertificateChain(alias: String): Array<Certificate>? = null
        override fun engineGetCertificate(alias: String): Certificate? = null
        override fun engineGetCreationDate(alias: String): Date? = null
        override fun engineSetKeyEntry(alias: String, key: Key, password: CharArray?, chain: Array<Certificate>?) = Unit
        override fun engineSetKeyEntry(alias: String, key: ByteArray, chain: Array<Certificate>?) = Unit
        override fun engineSetCertificateEntry(alias: String, cert: Certificate) = Unit
        override fun engineIsCertificateEntry(alias: String) = false
        override fun engineGetCertificateAlias(cert: Certificate): String? = null
        override fun engineStore(stream: OutputStream?, password: CharArray?) = Unit
    }
}
