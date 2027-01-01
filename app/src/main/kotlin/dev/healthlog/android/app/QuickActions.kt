package dev.healthlog.android.app

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import androidx.compose.ui.graphics.Color
import dev.healthlog.android.designsystem.symbolBitmap
import dev.healthlog.android.screens.capture.CapturePickerSheet.CaptureAction
import dev.healthlog.android.screens.measure.MeasureSheetView
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.localized
import kotlin.math.roundToInt

/** Three things to log from the icon of the app, by a long press. Words and symbols are those of [CaptureAction]. */
enum class HLQuickAction(private val capture: CaptureAction) {
    measurement(CaptureAction.measurement),
    medication(CaptureAction.medication),
    mood(CaptureAction.mood),
    ;

    /** Stays as it is: the launcher keeps a shortcut somebody placed under this name. */
    val shortcutType: String get() = "$prefix$name"

    /** The form lies over the first page. With the app lock on it waits until the app is open. */
    fun open(container: AppContainer) = when (this) {
        measurement -> container.appRouter.requestMeasure(prefill = MeasureSheetView.lastKind(container.defaults))
        medication -> container.appRouter.requestMedicationQuickIntake()
        mood -> container.appRouter.requestMoodQuickEntry()
    }

    private fun shortcut(context: Context): ShortcutInfo = ShortcutInfo.Builder(context, shortcutType)
        .setShortLabel(localized(capture.titleKey))
        .setIcon(icon(context))
        .setRank(ordinal)
        .setIntent(Intent(context, MainActivity::class.java).setAction(shortcutType).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        .build()

    private fun icon(context: Context): Icon {
        val side = (iconSide * context.resources.displayMetrics.density).roundToInt()
        return Icon.createWithAdaptiveBitmap(symbolBitmap(context.resources, capture.systemImage, side, symbolShare, ink, ground))
    }

    companion object {
        private const val prefix = "dev.healthlog.app.quickaction."

        /** An adaptive icon is 108 dp wide, and the launcher shows the 72 dp in the middle. */
        private const val iconSide = 108
        private const val symbolShare = 0.3f

        // The launcher keeps the picture, so it is the same by day and by night: the colours of the app's own icon.
        private val ground = Color(0xFF0F1011)
        private val ink = Color.White

        /** Null for any other way the app was opened. Read once: a window that is drawn anew must not lead there again. */
        fun of(intent: Intent?): HLQuickAction? {
            val name = intent?.action?.takeIf { it.startsWith(prefix) }?.removePrefix(prefix) ?: return null
            intent.action = Intent.ACTION_MAIN
            return entries.firstOrNull { it.name == name }
        }

        /** Again in the language that is chosen now. */
        fun register(context: Context) {
            context.getSystemService(ShortcutManager::class.java)?.dynamicShortcuts = entries.map { it.shortcut(context) }
        }
    }
}

// inlined: init, systemImageName, localizedTitle, capture_picker_measurement_title, capture_picker_medication_title, capture_picker_mood_title: of, and the capture of each
// inlined: captureSurface, Surface, handle: open; the router keeps the wish until the shell is there, so no mark on the disk is needed
// inlined: shortcutItem: shortcut
// omitted: HLQuickActions: register stands with the actions
