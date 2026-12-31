package dev.healthlog.android.app

import android.app.Activity
import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.LocaleList
import android.os.UserManager
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.designsystem.ResourceCatalogue
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.models.displayName
import dev.healthlog.android.screens.documents.DocumentIntake
import dev.healthlog.android.services.HealthConnectSync
import dev.healthlog.android.services.HealthLogHost
import dev.healthlog.android.services.NotificationChannels
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.DashboardStore
import dev.healthlog.android.stores.makeAppContainer
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.Bundle
import dev.healthlog.android.services.ai.MDRSafetyFilter
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Localized

/** `HealthLogApp.init`: hands the modules without Android what they need of it and builds the container, before anything is shown. */
class HealthLogApplication : Application(), HealthLogHost {
    /** Built at the first call, on the main thread. */
    override val container: AppContainer by lazy(LazyThreadSafetyMode.NONE) {
        makeAppContainer(this, bundle()).also {
            it.measurementsRepo.displayName = { kind -> kind.displayName }
            it.overview.dashboardStore.tileNames = { kind -> DashboardStore.TileNames(title = kind.descriptor.title, unit = kind.descriptor.unitLabel) }
            it.activateStoredSession()
            it.start()
        }
    }

    /** Outlives the window: the camera and the picker of the system lie over it. */
    val documentIntake: DocumentIntake by lazy(LazyThreadSafetyMode.NONE) { DocumentIntake(container, this) }

    override val mainActivity: Class<out Activity> = MainActivity::class.java

    override fun dosesChanged() = NextDoseWidget.refresh(this)

    override fun onCreate() {
        super.onCreate()
        LocaleFormats.current = IcuFormats
        MDRSafetyFilter.simplified = IcuFormats::simplified
        AppLanguage.deviceLocales = { LocaleList.getDefault().let { list -> List(list.size()) { list[it] } } }
        Localized.catalogue = ResourceCatalogue { resources }
        NotificationChannels.create(this)
        // Before WorkManager starts a run of the health data, which can start the process.
        HealthConnectSync.of(this)
        // A reminder may start the process before the phone was ever unlocked. The keys and the databases are closed then.
        if (getSystemService(UserManager::class.java).isUserUnlocked) container
    }

    /** What stands in the Info.plist on iOS. */
    private fun bundle(): Bundle {
        val info = packageManager.getPackageInfo(packageName, 0)
        return Bundle(
            bundleIdentifier = packageName,
            infoDictionary = mapOf(
                "CFBundleShortVersionString" to info.versionName.orEmpty(),
                "CFBundleVersion" to info.longVersionCode.toString(),
            ),
            isDebug = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
        )
    }
}

// The launch prologue of iOS has no counterpart: the Keychain outlives an app there, here an uninstall takes everything along.
