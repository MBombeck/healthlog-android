package dev.healthlog.android.app

import android.app.Application
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.designsystem.ResourceCatalogue
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Localized

/** Hands the modules without Android what they need of it, before anything is shown. */
class HealthLogApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        LocaleFormats.current = IcuFormats
        Localized.catalogue = ResourceCatalogue { resources }
    }
}
