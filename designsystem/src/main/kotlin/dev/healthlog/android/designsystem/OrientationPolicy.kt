package dev.healthlog.android.designsystem

import android.content.pm.ActivityInfo
import android.content.res.Configuration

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
    fun isPad(configuration: Configuration): Boolean = configuration.smallestScreenWidthDp >= 600
}

// omitted: opensAcross, deviceIsPad, retry, requestRotation, geometryErrorHandler, maskAnswered: the timeline turns itself across; Android has no request that can be refused
