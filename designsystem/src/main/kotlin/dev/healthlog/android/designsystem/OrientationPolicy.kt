package dev.healthlog.android.designsystem

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.core.content.ContextCompat

/**
 * From `HLSceneDelegate.swift`: a phone stays upright, only the chart on the
 * whole screen lets it turn; a tablet turns as it likes.
 */
object OrientationPolicy {
    fun mask(isPad: Boolean, allowsLandscape: Boolean = false): Int = when {
        isPad -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        // The person's own lock of the direction still counts.
        allowsLandscape -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    /** Android's own line between a phone and a tablet. An open foldable is on the side of the tablet. */
    fun isPad(configuration: Configuration): Boolean = configuration.smallestScreenWidthDp >= TABLET

    /**
     * For what the window asks of the phone. A closed foldable asked to stay
     * upright, and opened it gives such a window only an upright part of its
     * screen. Measured by that part it stayed a phone for good, so an open
     * foldable is known by the screen itself: large, and nearly square. No
     * phone has that shape, so a screen that runs below its own resolution is
     * not taken for a tablet.
     */
    fun isPad(context: Context): Boolean {
        val configuration = context.resources.configuration
        val mode = ContextCompat.getDisplayOrDefault(context).mode
        return isPad(configuration) || isOpenFoldable(mode.physicalWidth, mode.physicalHeight, configuration.densityDpi)
    }

    internal fun isOpenFoldable(width: Int, height: Int, densityDpi: Int): Boolean =
        minOf(width, height) * 160f / densityDpi >= TABLET && maxOf(width, height) < minOf(width, height) * 1.5f

    private const val TABLET = 600
}

// omitted: opensAcross, deviceIsPad, retry, requestRotation, geometryErrorHandler, maskAnswered: the timeline turns itself across; Android has no request that can be refused
