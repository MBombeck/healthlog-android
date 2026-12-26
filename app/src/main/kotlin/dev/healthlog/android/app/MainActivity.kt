package dev.healthlog.android.app

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import dev.healthlog.android.designsystem.ColorScheme
import dev.healthlog.android.designsystem.HLEnvironment
import dev.healthlog.android.designsystem.OrientationPolicy
import dev.healthlog.android.designsystem.hourSwitch
import dev.healthlog.android.services.DoseNotification
import dev.healthlog.android.services.DoseReminders
import dev.healthlog.android.stores.AppearanceMode
import dev.healthlog.android.stores.openMedicationsList
import dev.healthlog.android.util.DeviceLocale
import dev.healthlog.android.util.Task

/** The one window. Everything in it is drawn by [RootView]. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = OrientationPolicy.mask(OrientationPolicy.isPad(resources.configuration))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(false)
        DeviceLocale.uses24HourClock = hourSwitch()
        val container = (application as HealthLogApplication).container
        openReminder(intent)
        Task { container.localReminders?.reminders?.appOpened() }
        setContent {
            // `.preferredColorScheme(settings.appearance.colorScheme)`
            val preferred = container.settingsStore.appearance.colorScheme
            val isDark = (preferred ?: if (isSystemInDarkTheme()) ColorScheme.dark else ColorScheme.light) == ColorScheme.dark
            // The app decides between light and dark, so the signs in the bars of the system follow it and not the phone.
            DisposableEffect(isDark) {
                val style = if (isDark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(style, style)
                onDispose {}
            }
            HLEnvironment(preferred) { WeekStartCalendarModifier { RootView(container) } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openReminder(intent)
    }

    /** A tap on a reminder leads to its dose, where the card has the same buttons, or to the form for the mood. */
    private fun openReminder(intent: Intent?) {
        val container = (application as HealthLogApplication).container
        if (DoseNotification.asksForMood(intent)) {
            // A button leaves its notification standing, unlike a tap on the notification itself.
            DoseReminders.of(this).withdrawMood()
            return container.appRouter.requestMoodQuickEntry()
        }
        val landing = DoseNotification.landing(intent) ?: return
        container.appRouter.openMedicationsList(landing.medicationID, landing.slot, container.medicationVisibilityStore::isHidden)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // A foldable that opens or closes. A chart on the whole screen keeps its freedom until it goes.
        val upright = OrientationPolicy.mask(isPad = false)
        val free = OrientationPolicy.mask(isPad = true)
        if (requestedOrientation == upright || requestedOrientation == free) requestedOrientation = OrientationPolicy.mask(OrientationPolicy.isPad(newConfig))
        DeviceLocale.uses24HourClock = hourSwitch()
    }

    /**
     * `PrivacyCoverPolicy.covers`: the overview of the running apps shows
     * nothing of the records, with or without a lock. From Android 13 on the
     * system leaves the picture out by itself, before that a window that is not
     * in front is marked as secret.
     */
    override fun onPause() {
        super.onPause()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onResume() {
        super.onResume()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        DeviceLocale.uses24HourClock = hourSwitch()
    }
}

private val AppearanceMode.colorScheme: ColorScheme?
    get() = when (this) {
        AppearanceMode.dark -> ColorScheme.dark
        AppearanceMode.light -> ColorScheme.light
        AppearanceMode.system -> null
    }
