package dev.healthlog.android.services

import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build

/** Read once at start. The name the owner gave the device is not asked for. */
fun DeviceProfile.Companion.current(configuration: Configuration = Resources.getSystem().configuration): DeviceProfile {
    val maker = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
    val model = Build.MODEL.orEmpty()
    return DeviceProfile(
        idiom = if (configuration.smallestScreenWidthDp >= 600) DeviceIdiom.pad else DeviceIdiom.phone,
        model = (if (model.startsWith(maker, ignoreCase = true)) model else "$maker $model").trim().ifEmpty { "Android" },
        systemVersion = Build.VERSION.RELEASE.orEmpty(),
    )
}
