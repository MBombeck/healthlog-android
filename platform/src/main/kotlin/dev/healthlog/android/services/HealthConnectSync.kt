package dev.healthlog.android.services

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContract
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import dev.healthlog.android.cache.ReminderLog
import dev.healthlog.android.models.HealthKitBackfillWindow
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.SharedPreferencesUserDefaults
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.util.url
import dev.healthlog.sync.Status
import dev.healthlog.sync.SyncEnvironment
import dev.healthlog.sync.SyncError
import dev.healthlog.sync.SyncHost
import dev.healthlog.sync.api.HealthLogApi
import dev.healthlog.sync.api.PairingLink
import dev.healthlog.sync.api.VersionInfo
import dev.healthlog.sync.health.DataGroup
import dev.healthlog.sync.health.HealthConnectGate
import dev.healthlog.sync.health.Readiness
import dev.healthlog.sync.health.RecordKind
import dev.healthlog.sync.health.RecordKinds
import dev.healthlog.sync.sync.SyncWorker
import dev.healthlog.sync.sync.Work
import dev.healthlog.sync.ui.Background
import dev.healthlog.sync.ui.Fix
import dev.healthlog.sync.ui.Hold
import dev.healthlog.sync.ui.Vendor
import dev.healthlog.sync.ui.VendorSettings
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient

/**
 * [HealthSync] with Health Connect behind it. The runs themselves are those of
 * the separate sync app, module `:core-sync`; here they get the account, the
 * server and the words of this app. A run can start the process, so this one
 * needs no container: what a run asks for lies in the keychain and the defaults.
 */
class HealthConnectSync private constructor(private val context: Context) : HealthSync {
    // Both files are closed until the phone was unlocked once.
    private val keychain by lazy { AndroidKeychainStore(context) }
    private val defaults: UserDefaults by lazy { SharedPreferencesUserDefaults(context) }
    private val notification = HealthSyncNotification(context)
    private val host = SyncHost(context, environment = Environment())
    private var api: APIClientProtocol? = null
    private var browser: OidcAuthenticating? = null

    /** What the running app brings along: its own session, and the browser. */
    fun join(api: APIClientProtocol, browser: OidcAuthenticating?) {
        this.api = api
        this.browser = browser
    }

    // MARK: - HealthSync

    override fun readiness(): HealthSync.Readiness = when (val readiness = HealthConnectGate.check(context)) {
        Readiness.READY -> HealthSync.Readiness.ready
        // From Android 14 on it is part of the system, and its update comes from there, see [storePages].
        Readiness.INSTALL_OR_UPDATE, Readiness.FEATURES_MISSING -> HealthSync.Readiness.needsStore
        Readiness.UNSUPPORTED -> HealthSync.Readiness.unsupported
    }

    override fun storePages(): List<Intent> = HealthConnectGate.updateIntents(context)

    override suspend fun isConnected(ownerID: String?): Boolean =
        ownerID != null && defaults.string(forKey = ownerKey) == ownerID && host.appState.pairing()?.server == server()?.toString() && isKeyTaken(host.appState.lastError())

    override suspend fun connect(ownerID: String): HealthSync.Connection {
        val base = AppEnvironment.resolve(keychain = keychain).baseURL ?: return HealthSync.Connection.failed
        val server = server() ?: return HealthSync.Connection.failed
        try {
            // Asked first, so nobody is sent to a page that has nothing to offer.
            if (!offersConnection(host.api.version(server).features)) return HealthSync.Connection.notSupported
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            HLLog.api.warning("health sync: no version of the server, ${error.javaClass.simpleName}")
            return HealthSync.Connection.failed
        }
        val page = url(base.absoluteString.trimEnd('/') + connectPath) ?: return HealthSync.Connection.failed
        val answer = when (val outcome = browser?.authenticate(page, callbackScheme = PairingLink.SCHEME)) {
            is OidcAuthOutcome.Callback -> outcome.url
            OidcAuthOutcome.Canceled -> return HealthSync.Connection.cancelled
            OidcAuthOutcome.Failed, null -> return HealthSync.Connection.failed
        }
        val link = PairingLink.parse(answer.absoluteString)
        // A link of another server could send the values of this phone to somebody else.
        if (link == null || HealthLogApi.parseServer(link.server, allowHttp = plainHttp) != server) return HealthSync.Connection.failed
        return when (val result = host.pair(server.toString(), link.code)) {
            is SyncHost.PairResult.Ok -> {
                defaults.set(ownerID, forKey = ownerKey)
                defaults.set(result.deviceId, forKey = deviceKey)
                HealthSync.Connection.connected
            }
            SyncHost.PairResult.NotSupported -> HealthSync.Connection.notSupported
            SyncHost.PairResult.CodeInvalid, is SyncHost.PairResult.NoConnection, is SyncHost.PairResult.ServerError, SyncHost.PairResult.Failed ->
                HealthSync.Connection.failed
        }
    }

    override suspend fun permissions(includingCycle: Boolean): Set<String>? {
        val problem = host.offer()
        if (problem != null) {
            HLLog.api.warning("health sync: the server does not say what it takes, $problem")
            // Written down as a run would, so [isConnected] knows it from here on. No notification: the person is looking.
            if (problem == SyncError.UNAUTHORIZED) host.appState.recordError(problem, host.appState.pairingId())
            return null
        }
        val off = off(includingCycle)
        return RecordKinds.permissions(offered().filter { it.group !in off })
    }

    override val permissionContract: ActivityResultContract<Set<String>, Set<String>> = PermissionController.createRequestPermissionResultContract()

    override suspend fun grantedPermissions(): Set<String> = HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions()

    override fun readsAnything(granted: Set<String>): Boolean = RecordKinds.anyAllowed(granted, RecordKinds.all)

    override fun readsInBackground(granted: Set<String>): Boolean = RecordKinds.BACKGROUND in granted

    override fun settingsPage(): Intent = HealthConnectGate.settingsIntent()

    override suspend fun begin(includingCycle: Boolean) {
        val offered = offered()
        host.choose(offered, on = offered.map { it.group }.toSet() - off(includingCycle))
    }

    /** What stays away: at first the cycle, unless the account keeps one. Whoever has chosen since keeps that choice when Health Connect is asked anew. */
    private suspend fun off(includingCycle: Boolean): Set<DataGroup> {
        val status = host.appState.status.first()
        return if (status.agreed) status.groupsOff else DataGroup.entries.filter { it.sensitive && !includingCycle }.toSet()
    }

    override suspend fun syncNow() = SyncWorker.syncNow(context)

    override suspend fun stop() = SyncWorker.pauseImport(context)

    override suspend fun groups(): List<HealthSync.Group> {
        val status = host.appState.status.first()
        if (!status.paired || !status.agreed || readiness() != HealthSync.Readiness.ready) return emptyList()
        val granted = grantedPermissions()
        return offered().groupBy { it.group }.map { (group, kinds) ->
            HealthSync.Group(kind(group), isOn = group !in status.groupsOff, isAllowed = RecordKinds.anyAllowed(granted, kinds))
        }
    }

    override suspend fun isHistoryLimited(): Boolean {
        val granted = if (readiness() == HealthSync.Readiness.ready) grantedPermissions() else return false
        return readsAnything(granted) && RecordKinds.HISTORY !in granted
    }

    override suspend fun setGroup(kind: HealthSync.Group.Kind, isOn: Boolean) {
        val offered = offered()
        val all = offered.map { it.group }.toSet()
        val on = switched(all - host.appState.status.first().groupsOff, all, kind, isOn)
        if (isOn) host.appState.agree(all, on) else host.choose(offered, on)
    }

    override suspend fun sessionBegan(ownerID: String) {
        val known = defaults.string(forKey = ownerKey) ?: return
        if (known == ownerID) host.appOpened() else disconnect(tellsServer = false)
    }

    override fun sessionEnded() = SyncWorker.cancelAll(context)

    override suspend fun disconnect(tellsServer: Boolean) {
        val row = defaults.string(forKey = deviceKey).takeIf { tellsServer }
        host.disconnect()
        defaults.removeObject(forKey = ownerKey)
        defaults.removeObject(forKey = deviceKey)
        if (row != null) api?.let { tryOrNull { DeviceRows.delete(row, it) } }
    }

    override suspend fun appOpened() = host.appOpened()

    // Late, because WorkManager cannot be asked before the phone was unlocked.
    override val progress: Flow<HealthSyncProgress> by lazy {
        combine(host.appState.status, SyncWorker.work(context)) { status, work -> reading(status, work) }.distinctUntilChanged()
    }

    private suspend fun offered(): List<RecordKind> {
        val features = HealthConnectClient.getOrCreate(context).features
        return RecordKinds.chosen(host.appState.status.first().usefulTypes, off = emptySet()).filter { RecordKinds.isAvailable(it, features) }
    }

    private fun server() = AppEnvironment.resolve(keychain = keychain).baseURL?.let { HealthLogApi.parseServer(it.absoluteString, allowHttp = plainHttp) }

    // MARK: - The separate sync app

    override fun isSyncAppInstalled(): Boolean = isInstalled(syncAppID)

    override fun removeSyncAppPage(): Intent = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", syncAppID, null))

    override suspend fun forgetSyncApp() {
        val api = api ?: return
        tryOrNull {
            val row = DeviceRows.replaced(DeviceRows.fetch(api).devices, model = SyncHost.deviceModel, own = defaults.string(forKey = deviceKey))
            if (row != null) DeviceRows.delete(row.id, api)
        }
    }

    private fun isInstalled(id: String): Boolean = try {
        context.packageManager.getPackageInfo(id, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    // MARK: - What holds the app back in the background

    override suspend fun obstacle(): HealthSync.Obstacle? {
        val status = host.appState.status.first()
        // Not before the history is in: until then the app is busy, and so is the person.
        if (!status.paired || !status.agreed || status.lastSuccessAt == null || status.backfillPending) return null
        val paused = Background.pausedHours(status.lastSuccessAt, status.lastRunAt, now = HLClock.now().toEpochMilli())
        val vendor = VendorSettings.fix(Vendor.of(Build.MANUFACTURER), ::isInstalled)
        val card = Background.card(
            // Put off counts as settled, until the app does stop.
            exempt = isExempt || (paused == null && Hold.OPTIMISED.name in status.putOff),
            bucket = status.standbyBucket,
            restricted = isRestricted,
            pausedHours = paused,
            directDialog = ReminderAccessReader(context).mayAskForExemption,
            vendor = vendor,
            hibernates = hibernates,
            putOff = status.putOff,
            accessLost = progressProblem(status.lastError) == HealthSyncProgress.Problem.notAllowed,
        )
        return when (card?.hold) {
            null -> null
            Hold.BLOCKED -> HealthSync.Obstacle.blocked
            Hold.OPTIMISED, Hold.RARE -> HealthSync.Obstacle.optimised
            Hold.MAKER -> HealthSync.Obstacle.samsung
            Hold.UNUSED -> HealthSync.Obstacle.unused
            Hold.NONE -> when (vendor) {
                Fix.AUTOSTART -> HealthSync.Obstacle.autostart
                Fix.NEVER_SLEEPING -> HealthSync.Obstacle.samsung
                else -> null
            }
        }
    }

    override fun fix(obstacle: HealthSync.Obstacle): List<Intent> {
        val appInfo = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, page)
        val battery = if (ReminderAccessReader(context).mayAskForExemption) {
            exemptionDialog()
        } else {
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        }
        val best = when (obstacle) {
            // "Restricted" is undone on the page of the app, not in the list of the battery saving.
            HealthSync.Obstacle.blocked -> if (isRestricted) emptyList() else listOf(battery)
            HealthSync.Obstacle.optimised -> listOf(battery)
            HealthSync.Obstacle.samsung -> VendorSettings.targets(Vendor.SAMSUNG).map { it.intent() }
            HealthSync.Obstacle.autostart -> VendorSettings.targets(Vendor.XIAOMI).map { it.intent() }
            HealthSync.Obstacle.unused ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) listOf(Intent(Intent.ACTION_AUTO_REVOKE_PERMISSIONS, page)) else emptyList()
        }
        return best + appInfo
    }

    override suspend fun putOff(obstacle: HealthSync.Obstacle) = when (obstacle) {
        HealthSync.Obstacle.blocked -> Unit
        HealthSync.Obstacle.optimised -> host.appState.putOff(Hold.OPTIMISED.name)
        HealthSync.Obstacle.samsung, HealthSync.Obstacle.autostart -> host.appState.putOff(Hold.MAKER.name)
        HealthSync.Obstacle.unused -> host.appState.putOff(Hold.UNUSED.name)
    }

    @SuppressLint("BatteryLife") // Its manifest line is taken out of the build for Google Play, and this is not asked for there.
    private fun exemptionDialog() = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, page)

    private val page: Uri
        get() = Uri.fromParts("package", context.packageName, null)

    private val isExempt: Boolean
        get() = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    private val isRestricted: Boolean
        get() = context.getSystemService(ActivityManager::class.java).isBackgroundRestricted

    /** Android 11 and later take the permissions of an app nobody opens. */
    private val hibernates: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !context.packageManager.isAutoRevokeWhitelisted

    /** What a run asks of the app around it. */
    private inner class Environment : SyncEnvironment {
        override val appVersion: String
            get() = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

        override val allowsHttp: Boolean = plainHttp

        override fun httpClient(): OkHttpClient {
            val headers = AppEnvironment.resolve(keychain = keychain).accessHeaders
            if (headers.isEmpty()) return HealthLogApi.defaultClient()
            return HealthLogApi.defaultClient().newBuilder().addNetworkInterceptor { chain ->
                val request = chain.request()
                val asked = chain.call().request().url
                // A redirect that leads elsewhere does not get them.
                if (request.url.scheme != asked.scheme || request.url.host != asked.host || request.url.port != asked.port) return@addNetworkInterceptor chain.proceed(request)
                chain.proceed(headers.fold(request.newBuilder()) { builder, header -> builder.header(header.name, header.value) }.build())
            }.build()
        }

        /** Only for the account that connected the phone, and only while it is signed in. */
        override fun mayRun(): Boolean {
            val owner = defaults.string(forKey = ownerKey) ?: return false
            return owner == keychain.getString(forKey = KeychainKey.userID) && !isSyncAppInstalled()
        }

        override fun historyFrom(): Instant? {
            val window = HealthKitBackfillWindowStorage.load(defaults.string(forKey = ownerKey), defaults = defaults) ?: HealthKitBackfillWindow.default
            return if (window == HealthKitBackfillWindow.allTime) null else window.lowerBound()
        }

        /** Whoever takes back "Alarms & reminders" deletes the alarms, and nothing tells the app. Every run sets them anew. */
        override suspend fun afterRun() {
            DoseReminders.of(context).rearm(ReminderLog.Cause.refresh)
        }

        override fun hearsProblems(): Boolean = notification.isHeard

        override fun progressNotification(stop: PendingIntent): Notification = notification.progress(stop)

        override fun showProblem(code: String) {
            progressProblem(code)?.let(notification::show)
        }

        override fun clearProblem() = notification.withdraw()
    }

    companion object {
        /** The app this one takes over from. */
        private const val syncAppID = "dev.healthlog.sync"

        /** The page of the server where a phone is connected, down to its section. */
        private const val connectPath = "/settings/integrations#health-connect-app"

        /** Only ever for the server this app itself talks to, and the sign-in decided about that one. */
        private const val plainHttp = true
        private const val ownerKey = "hl.healthsync.owner"
        private const val deviceKey = "hl.healthsync.deviceId"

        @SuppressLint("StaticFieldLeak") // Holds the application, which lives as long as the process.
        private var shared: HealthConnectSync? = null

        /** Called when the process starts: a run of the background finds it then. */
        @Synchronized
        fun of(context: Context): HealthConnectSync = shared ?: HealthConnectSync(context.applicationContext).also {
            shared = it
            SyncHost.install(it.host)
        }

        /** What stops the sync until a person does something. Everything else it gets past by itself. */
        internal fun progressProblem(code: String?): HealthSyncProgress.Problem? = when (code) {
            SyncError.UNAUTHORIZED, SyncError.RESTORED -> HealthSyncProgress.Problem.disconnected
            SyncError.NO_PERMISSION -> HealthSyncProgress.Problem.notAllowed
            SyncError.NO_BACKGROUND -> HealthSyncProgress.Problem.noBackground
            SyncError.HEALTH_CONNECT_UNAVAILABLE, SyncError.HEALTH_CONNECT_OUTDATED, SyncError.HEALTH_CONNECT_UNSUPPORTED ->
                HealthSyncProgress.Problem.healthConnectMissing
            SyncError.APP_TOO_OLD -> HealthSyncProgress.Problem.appTooOld
            else -> null
        }

        /** The server still takes the key of this phone, as far as the last run or question knows. A new key begins without an error. */
        internal fun isKeyTaken(lastError: String?): Boolean = lastError != SyncError.UNAUTHORIZED

        /** The server takes the data, and its page leads back into the app. */
        internal fun offersConnection(features: Collection<String>): Boolean = VersionInfo.SYNC_FEATURE in features && HealthSync.connectFeature in features

        internal fun kind(group: DataGroup): HealthSync.Group.Kind = when (group) {
            DataGroup.ACTIVITY -> HealthSync.Group.Kind.activity
            DataGroup.BODY -> HealthSync.Group.Kind.body
            DataGroup.SLEEP -> HealthSync.Group.Kind.sleep
            DataGroup.NUTRITION -> HealthSync.Group.Kind.nutrition
            DataGroup.CYCLE -> HealthSync.Group.Kind.cycle
        }

        /** The groups that are on after [which] was switched, of [all] there are. */
        internal fun switched(on: Set<DataGroup>, all: Set<DataGroup>, which: HealthSync.Group.Kind, isOn: Boolean): Set<DataGroup> {
            val meant = all.filter { kind(it) == which }.toSet()
            return if (isOn) on + meant else on - meant
        }

        internal fun reading(status: Status, work: Work) = HealthSyncProgress(
            // A key alone sends nothing: until somebody has answered Health Connect the way on is still "Connect".
            isConnected = status.paired && status.agreed,
            isPaired = status.paired,
            isRunning = work.running || work.startsNow,
            isFirstImport = status.paired && status.agreed && status.backfillPending,
            done = status.backfillDone,
            total = status.backfillTotal,
            lastSuccessAt = status.lastSuccessAt?.let(Instant::ofEpochMilli),
            problem = progressProblem(status.lastError),
            isHeldUp = status.lastError in SyncError.transient,
        )
    }
}
