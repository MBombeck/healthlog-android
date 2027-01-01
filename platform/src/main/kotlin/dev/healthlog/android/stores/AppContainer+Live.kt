package dev.healthlog.android.stores

import android.content.Context
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.makeWithRecovery
import dev.healthlog.android.repositories.OutboxPayloadCipher
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.recoverOrDegradeStore
import dev.healthlog.android.services.AccessibilityReadingTime
import dev.healthlog.android.services.AndroidKeychainStore
import dev.healthlog.android.services.AndroidNetworkPathMonitor
import dev.healthlog.android.services.BiometricGate
import dev.healthlog.android.services.DeviceProfile
import dev.healthlog.android.services.DocumentUploadWorker
import dev.healthlog.android.services.DoseReminders
import dev.healthlog.android.services.HealthConnectSync
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.WhoopConnectService
import dev.healthlog.android.services.WorkManagerLabUploadGrace
import dev.healthlog.android.services.current
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.Bundle
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.SensitiveDataBackupExclusion
import dev.healthlog.android.util.SharedAccountPrefs
import dev.healthlog.android.util.SharedPreferencesUserDefaults
import dev.healthlog.android.util.UserDefaults

/**
 * The container of the running app. `AppContainer.init` of iOS takes all of
 * this from the system by itself; here the parts that only Android has come in
 * from outside. Set [bundle] up first: it says which build this is.
 */
fun makeAppContainer(context: Context, bundle: Bundle): AppContainer {
    Bundle.main = bundle
    val keychain = AndroidKeychainStore(context)
    val defaults = SharedPreferencesUserDefaults(context)
    UserDefaults.standard = defaults
    SharedAccountPrefs.live = SharedAccountPrefs(defaults, currentUserID = { keychain.getString(KeychainKey.userID) })
    ProfileTimeZoneBox.shared = ProfileTimeZoneBox(defaults, SharedAccountPrefs.live)
    val cipher = OutboxPayloadCipher(keychain)
    val browser = webAuthenticationDriver(context)
    return AppContainer(
        environment = AppEnvironment.resolve(keychain = keychain),
        keychain = keychain,
        defaults = defaults,
        networkPathMonitor = AndroidNetworkPathMonitor(context),
        openOutboxStore = { OutboxStore.recoverOrDegradeStore(context, cipher) },
        openCache = { SWRCache.makeWithRecovery(context, OutboxPayloadCipher(keychain, keyAccount = KeychainKey.storedAnswersKey)) },
        webAuthenticationDriver = browser,
        filesDirectory = SensitiveDataBackupExclusion.prepareDirectory(context),
        fileCipher = OutboxPayloadCipher(keychain, keyAccount = KeychainKey.localFilesKey),
        deviceProfile = DeviceProfile.current(),
        whoopConnector = WhoopConnectService(browser),
        lockByDefault = BiometricGate.isAvailable(context),
        readingTime = AccessibilityReadingTime(context),
    ).also {
        it.connectLocalReminders(DoseReminders.of(context))
        DocumentUploadWorker.attach(it.bodyData.documentUploads, context)
        it.bodyData.labUploadGrace = WorkManagerLabUploadGrace(context.applicationContext)
        val healthSync = HealthConnectSync.of(context)
        healthSync.join(api = it.api, browser = browser)
        it.connectHealthSync(healthSync)
    }
}
