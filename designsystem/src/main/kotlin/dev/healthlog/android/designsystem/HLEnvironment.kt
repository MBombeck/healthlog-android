package dev.healthlog.android.designsystem

import android.app.UiModeManager
import android.content.ContentResolver
import android.content.Context
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.unit.sp
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.stores.SyncStateReading

/** `\.isEnabled`: `.disabled(true)` on a container reaches every control in it. */
val LocalIsEnabled = compositionLocalOf { true }

/** `.disabled(_:)` around several controls. Inside a disabled part nothing can be enabled again, as in SwiftUI. */
@Composable
fun Disabled(disabled: Boolean, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalIsEnabled provides (LocalIsEnabled.current && !disabled), content = content)

/**
 * The values SwiftUI hands down on its own. iOS reads
 * `@Environment(\.dynamicTypeSize)`, a screen here `LocalDynamicTypeSize.current`.
 * The app and the captures wrap their content in [HLEnvironment].
 */
val LocalDynamicTypeSize = compositionLocalOf { DynamicTypeSize.large }

/** `\.accessibilityReduceMotion`: "Remove animations" in the Android settings. */
val LocalAccessibilityReduceMotion = compositionLocalOf { false }

/** `@Environment(SyncStateStore.self)`. Null where no app stands behind the page: then nothing is synced and nothing is said about it. */
val LocalSyncState = staticCompositionLocalOf<SyncStateReading?> { null }

/** `\.accessibilityReduceTransparency`. Android has no such setting; devices without blur get the same opaque surface. */
val LocalAccessibilityReduceTransparency = compositionLocalOf { false }

/** [preferredColorScheme] is `.preferredColorScheme(_:)`: null follows the phone. */
@Composable
fun HLEnvironment(preferredColorScheme: ColorScheme? = null, content: @Composable () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    var reduceMotion by remember { mutableStateOf(resolver.removesAnimations()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reduceMotion = resolver.removesAnimations()
            }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    FollowsContrast(LocalContext.current)
    // Before the content below is composed, so it never sees the other scheme's colours.
    val colorScheme = preferredColorScheme ?: if (isSystemInDarkTheme()) ColorScheme.dark else ColorScheme.light
    if (HLAppearance.colorScheme != colorScheme) HLAppearance.colorScheme = colorScheme
    val uriHandler = LocalUriHandler.current
    CompositionLocalProvider(
        LocalUriHandler provides remember(uriHandler) { LenientUriHandler(uriHandler) },
        LocalOverscrollFactory provides rememberRubberBandOverscrollFactory(),
        LocalDynamicTypeSize provides DynamicTypeSize.of(bodySize = with(LocalDensity.current) { BODY_SIZE.sp.toDp().value }),
        LocalAccessibilityReduceMotion provides reduceMotion,
        content = content,
    )
}

/**
 * A link that no app of the device opens does nothing, as on an iPad without a
 * phone. Compose throws there, and a number to call must never end the app.
 */
internal class LenientUriHandler(private val system: UriHandler) : UriHandler {
    override fun openUri(uri: String) {
        try {
            system.openUri(uri)
        } catch (_: IllegalArgumentException) {
            HLLog.ui.debug("No app opens this link")
        }
    }
}

@Composable
private fun FollowsContrast(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        DisposableEffect(context) {
            val settings = context.getSystemService(UiModeManager::class.java)
            // Medium is 0.5, high is 1. iOS has the one switch.
            val listener = UiModeManager.ContrastChangeListener { HLAppearance.increasesContrast = it >= 0.5f }
            HLAppearance.increasesContrast = settings.contrast >= 0.5f
            settings.addContrastChangeListener(context.mainExecutor, listener)
            onDispose { settings.removeContrastChangeListener(listener) }
        }
    }
}

private fun ContentResolver.removesAnimations(): Boolean =
    Settings.Global.getFloat(this, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
