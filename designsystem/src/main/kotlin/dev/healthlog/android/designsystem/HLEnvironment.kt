package dev.healthlog.android.designsystem

import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp

/**
 * The values SwiftUI hands down on its own. iOS reads
 * `@Environment(\.dynamicTypeSize)`, a screen here `LocalDynamicTypeSize.current`.
 * The app and the captures wrap their content in [HLEnvironment].
 */
val LocalDynamicTypeSize = compositionLocalOf { DynamicTypeSize.large }

/** `\.accessibilityReduceMotion`: "Remove animations" in the Android settings. */
val LocalAccessibilityReduceMotion = compositionLocalOf { false }

/** `\.accessibilityReduceTransparency`. Android has no such setting; devices without blur get the same opaque surface. */
val LocalAccessibilityReduceTransparency = compositionLocalOf { false }

@Composable
fun HLEnvironment(content: @Composable () -> Unit) {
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
    CompositionLocalProvider(
        LocalDynamicTypeSize provides DynamicTypeSize.of(bodySize = with(LocalDensity.current) { BODY_SIZE.sp.toDp().value }),
        LocalAccessibilityReduceMotion provides reduceMotion,
        content = content,
    )
}

private fun ContentResolver.removesAnimations(): Boolean =
    Settings.Global.getFloat(this, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
