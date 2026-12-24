package dev.healthlog.android.app

import android.app.Application
import android.content.pm.ApplicationInfo
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.designsystem.ResourceCatalogue
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.DashboardStore
import dev.healthlog.android.stores.makeAppContainer
import dev.healthlog.android.util.Bundle
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Localized

/** `HealthLogApp.init`: hands the modules without Android what they need of it and builds the container, before anything is shown. */
class HealthLogApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        LocaleFormats.current = IcuFormats
        Localized.catalogue = ResourceCatalogue { resources }
        container = makeAppContainer(this, bundle())
        container.overview.dashboardStore.tileNames = { DashboardStore.TileNames(title = it.descriptor.title, unit = it.descriptor.unitLabel) }
        container.activateStoredSession()
        container.start()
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
