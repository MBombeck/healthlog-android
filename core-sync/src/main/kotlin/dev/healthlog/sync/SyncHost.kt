package dev.healthlog.sync

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.health.connect.client.HealthConnectClient
import dev.healthlog.sync.api.ApiException
import dev.healthlog.sync.api.HealthLogApi
import dev.healthlog.sync.api.PairRequest
import dev.healthlog.sync.api.VersionInfo
import dev.healthlog.sync.api.WireRoutePoint
import dev.healthlog.sync.auth.TokenVault
import dev.healthlog.sync.health.DataGroup
import dev.healthlog.sync.health.RecordKind
import dev.healthlog.sync.health.RecordKinds
import dev.healthlog.sync.sync.Connectivity
import dev.healthlog.sync.sync.DataStoreSyncStore
import dev.healthlog.sync.sync.ImportProgress
import dev.healthlog.sync.sync.Notifier
import dev.healthlog.sync.sync.ScopedSyncStore
import dev.healthlog.sync.sync.EarlierTotals
import dev.healthlog.sync.sync.SentDatabase
import dev.healthlog.sync.sync.SentLedger
import dev.healthlog.sync.sync.SyncStore
import dev.healthlog.sync.sync.SyncWorker
import dev.healthlog.sync.sync.TypeProgress
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/** What the sync needs of the app around it. */
interface SyncEnvironment {
    val appVersion: String

    /** Plain HTTP is for a debug build and a server on the desk. */
    val allowsHttp: Boolean

    /** The client of every call, with the headers a server behind a proxy asks for. */
    fun httpClient(): OkHttpClient

    /** False while another app on this phone sends the same values. */
    fun mayRun(): Boolean

    /** The earliest day the person wants to have read. Null: all of it. */
    fun historyFrom(): Instant?

    /** After every run, also one that failed. */
    suspend fun afterRun()

    /** The quiet notification of a first import at work. */
    fun progressNotification(stop: PendingIntent): Notification

    /** Whether [showProblem] shows anything: the person can switch off the notifications of the app, or these alone. */
    fun hearsProblems(): Boolean
    fun showProblem(code: String)
    fun clearProblem()
}

/** The few shared objects of the sync, created once. In the separate sync app this is its `Application`. */
class SyncHost(private val context: Context, val environment: SyncEnvironment) {
    val appState = AppState(context)
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val dataStoreSyncStore = DataStoreSyncStore(context)
    val syncStore: SyncStore get() = dataStoreSyncStore

    private val sentDatabase by lazy { SentDatabase(context) }
    private val earlierTotals = EarlierTotals(context)

    /** What this phone sent for the pairing [id], cleared with [syncStore]. */
    internal suspend fun sent(id: String): SentLedger {
        earlierTotals.moveTo(sentDatabase)
        return sentDatabase.of(id)
    }

    private suspend fun forgetSent() {
        sentDatabase.clear()
        earlierTotals.clear()
    }
    val api: HealthLogApi get() = HealthLogApi(environment.httpClient())

    /** What a run reads from. A test puts its own in here. */
    internal var healthConnect: () -> HealthConnectClient = { HealthConnectClient.getOrCreate(context) }

    /** GPS tracks somebody gave for a single workout. This app does not ask for one yet. */
    val sharedRoutes: MutableMap<String, List<WireRoutePoint>> = ConcurrentHashMap()

    /** The rows of the first import. Empty when there is nothing to show. */
    val importProgress: Flow<List<TypeProgress>> = combine(appState.importScope, dataStoreSyncStore.states()) { scope, states ->
        val id = scope.pairingId ?: return@combine emptyList()
        ImportProgress.rows(scope.types, ScopedSyncStore.of(states, id))
    }.distinctUntilChanged()

    sealed interface PairResult {
        /** [deviceId] is the row of this phone on the server. */
        data class Ok(val deviceId: String?) : PairResult

        /** The server answers but does not offer the sync: older than 1.50, or switched off. */
        data object NotSupported : PairResult

        /** The code is unknown, expired or used. */
        data object CodeInvalid : PairResult

        /** No whole answer; [code] is one of [SyncError.forConnection]. */
        data class NoConnection(val code: String) : PairResult

        /** The server is there but answered with an error of its own. */
        data class ServerError(val status: Int) : PairResult

        /** Something on the phone, the keystore for instance. */
        data object Failed : PairResult
    }

    /** Storing a pairing and forgetting one take several steps each, and never mix. */
    private val storing = Mutex()

    /** Exchanges the one-time code for a token. Nothing is read before [choose]. */
    suspend fun pair(serverInput: String, code: String): PairResult {
        val server = HealthLogApi.parseServer(serverInput, allowHttp = environment.allowsHttp) ?: return PairResult.NotSupported
        return try {
            if (VersionInfo.SYNC_FEATURE !in api.version(server).features) return PairResult.NotSupported
            fun request(installId: String) = PairRequest(
                // HealthLog shows it in groups, and a server before 1.51 takes only the bare code.
                code = code.filterNot(Char::isWhitespace).lowercase(),
                installId = installId, deviceModel = deviceModel, appVersion = environment.appVersion.take(32),
            )
            val response = try {
                api.pair(server, request(appState.installId()))
            } catch (e: ApiException.Failed) {
                // This install is paired with another account on that server: a new id, and the same code again.
                if (e.code != 409) throw e
                api.pair(server, request(appState.renewInstallId()))
            }
            storing.withLock {
                // First, because the keystore can fail: until here the old connection is untouched.
                val sealed = TokenVault.encrypt(response.token)
                // A run of the previous pairing must not carry on under the new one.
                SyncWorker.cancelAll(context)
                syncStore.clear()
                forgetSent()
                sharedRoutes.clear()
                appState.savePairing(server.toString(), sealed)
                Notifier.clearProblem(context)
            }
            PairResult.Ok(response.deviceId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: ApiException.Unauthorized) {
            PairResult.CodeInvalid
        } catch (e: ApiException.Failed) {
            when (e.code) {
                // 2xx: something answers there, but not HealthLog.
                403, 404, in 200..299 -> PairResult.NotSupported
                // Everything else in the request is the app's own, so it is the code that has another form.
                422 -> PairResult.CodeInvalid
                else -> PairResult.ServerError(e.code)
            }
        } catch (e: ApiException.RetryLater) {
            // An address without a HealthLog, for instance.
            if (e.foreign && (e.code == 403 || e.code == 404)) PairResult.NotSupported else PairResult.ServerError(e.code)
        } catch (e: ApiException.Offline) {
            PairResult.NoConnection(SyncError.forConnection(e.certificate, Connectivity.now(context).online))
        } catch (_: Exception) {
            PairResult.Failed
        }
    }

    /** Asks the server what it takes. Null when it has answered, else the problem, one of [SyncError]. */
    suspend fun offer(): String? {
        val pairing = appState.pairing() ?: return SyncError.RESTORED
        return try {
            val state = api.state(pairing.server.toHttpUrl(), pairing.token)
            appState.recordOffer(pairing.id, state)
            if (RecordKinds.useful(state).isEmpty()) SyncError.SERVER_REFUSED else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SyncWorker.problem(e, Connectivity.now(context).online) ?: SyncError.SERVER_REFUSED
        }
    }

    /** What the person agreed to: the groups that are [on] of those in [offered]. From now on runs may read. */
    suspend fun choose(offered: List<RecordKind>, on: Set<DataGroup>) {
        appState.agree(offered.map { it.group }.toSet(), on)
        SyncWorker.schedulePeriodic(context)
        // Expedited: it gets going even if the person leaves the app now.
        SyncWorker.syncAfterChange(context, expedited = true)
    }

    /** The app came to the front: the schedule is there again after an update or a forced stop, and the moment is used. */
    suspend fun appOpened() {
        appState.dropOrphanedPairing()
        val status = appState.status.first()
        if (!status.paired || !status.agreed) return
        SyncWorker.schedulePeriodic(context)
        SyncWorker.syncOnOpen(context)
    }

    /** Forgets the connection. Data on the server stays. */
    suspend fun disconnect() = storing.withLock {
        SyncWorker.cancelAll(context)
        Notifier.clearProblem(context)
        syncStore.clear()
        forgetSent()
        sharedRoutes.clear()
        appState.clear()
    }

    companion object {
        /** How the server names this phone. */
        val deviceModel: String get() = "${Build.MANUFACTURER} ${Build.MODEL}".take(128)

        @SuppressLint("StaticFieldLeak") // Holds the application, which lives as long as the process.
        @Volatile
        private var current: SyncHost? = null

        /** Set once when the process starts, before WorkManager runs anything. */
        fun install(host: SyncHost?) {
            current = host
        }

        @Suppress("UNUSED_PARAMETER") // Every caller has one, and the separate app asks its own application here.
        fun of(context: Context): SyncHost? = current
    }
}
