package dev.healthlog.android.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import dev.healthlog.android.designsystem.HLSyncBanner
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.swiftUISpring
import dev.healthlog.android.services.HealthSyncProgress
import dev.healthlog.android.stores.DashboardStore
import dev.healthlog.android.stores.SyncStateStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/**
 * The banner of the first sync as values. It shows once per install, while the
 * first data is on its way, and again as long as the history of Health Connect
 * is read for the first time: there the phone knows how much is left.
 */
object FirstLoginSyncBanner {
    const val completedDefaultsKey = "hl.sync.firstLoginBannerCompleted"

    enum class Phase { pending, visible, done, finished }

    /** What the banner hangs on, in one reading. */
    data class Reading(val hasCompletedFirstSync: Boolean, val hasHandshake: Boolean, val isLoading: Boolean, val pendingSyncCount: Int, val health: HealthSyncProgress) {
        val importsHealth: Boolean
            get() = health.isFirstImport && health.isRunning
        val windowOpen: Boolean
            get() = importsHealth || !hasCompletedFirstSync && !hasHandshake

        /** Something arrived. A first import that only pauses is no end. */
        val landed: Boolean
            get() = hasHandshake && !health.isFirstImport
    }

    /** What is known and still out, or nothing. No percentage is made up. */
    fun text(reading: Reading): String {
        if (reading.importsHealth && reading.health.total > reading.health.done) {
            return localized("sync.status.syncingCount %lld", reading.health.total - reading.health.done)
        }
        return when {
            !reading.isLoading && !reading.importsHealth -> localized("sync.status.preparing")
            reading.pendingSyncCount > 0 -> localized("sync.status.syncingCount %lld", reading.pendingSyncCount)
            else -> localized("sync.status.syncing")
        }
    }

    /** After the grace of the start: a sync that was over within it still gets its check mark. */
    fun afterGrace(wasOpen: Boolean, now: Reading): Phase = when {
        now.windowOpen -> Phase.visible
        wasOpen && now.landed -> Phase.done
        else -> Phase.finished
    }

    fun afterChange(phase: Phase, now: Reading): Phase = when {
        // The history begins to come in while nothing was shown.
        now.windowOpen -> if (phase == Phase.pending) phase else Phase.visible
        phase == Phase.visible -> if (now.landed) Phase.done else Phase.finished
        else -> phase
    }
}

/** Above the bar, over the pages. */
@Composable
fun FirstLoginSyncBanner(syncState: SyncStateStore, dashboard: DashboardStore, health: HealthSyncProgress, defaults: UserDefaults, modifier: Modifier = Modifier) {
    var phase by remember { mutableStateOf(FirstLoginSyncBanner.Phase.pending) }
    var completed by remember { mutableStateOf(defaults.bool(forKey = FirstLoginSyncBanner.completedDefaultsKey)) }
    val reading = FirstLoginSyncBanner.Reading(
        hasCompletedFirstSync = completed,
        hasHandshake = syncState.lastHandshakeAt != null || dashboard.summary != null,
        isLoading = syncState.isLoading || dashboard.isLoading,
        pendingSyncCount = syncState.pendingSyncCount,
        health = health,
    )
    val current = remember { arrayOf(reading) }.also { it[0] = reading }
    fun move(to: FirstLoginSyncBanner.Phase) {
        phase = to
        if (to == FirstLoginSyncBanner.Phase.visible) return
        if (current[0].hasHandshake) {
            completed = true
            defaults.set(true, forKey = FirstLoginSyncBanner.completedDefaultsKey)
        }
        if (to != FirstLoginSyncBanner.Phase.done) return
        Task {
            delay(1.5.seconds)
            if (phase == FirstLoginSyncBanner.Phase.done) phase = FirstLoginSyncBanner.Phase.finished
        }
    }
    LaunchedEffect(Unit) {
        val wasOpen = reading.windowOpen
        // What lies on the phone is there before this is over, and then nothing flashes up.
        delay(450.milliseconds)
        if (phase == FirstLoginSyncBanner.Phase.pending) move(FirstLoginSyncBanner.afterGrace(wasOpen, current[0]))
    }
    OnChange(reading.windowOpen) { _, _ ->
        val next = FirstLoginSyncBanner.afterChange(phase, current[0])
        if (next != phase) move(next)
    }
    val reduceMotion = LocalAccessibilityReduceMotion.current
    AnimatedContent(
        phase,
        modifier.fillMaxWidth().animateContentSize(hlAnimation(swiftUISpring(response = 0.3, dampingFraction = 0.9))),
        transitionSpec = {
            if (reduceMotion) {
                ContentTransform(fadeIn(snap()), fadeOut(snap()), sizeTransform = null)
            } else {
                val slide = swiftUISpring<IntOffset>(response = 0.3, dampingFraction = 0.9)
                val fade = swiftUISpring(response = 0.3, dampingFraction = 0.9, visibilityThreshold = 0.01f)
                ContentTransform(slideInVertically(slide) { it } + fadeIn(fade), slideOutVertically(slide) { it } + fadeOut(fade), sizeTransform = null)
            }
        },
        label = "first sync",
    ) { shown -> shown.Banner(reading) }
}

/** What stands above the bar in this phase. */
@Composable
internal fun FirstLoginSyncBanner.Phase.Banner(reading: FirstLoginSyncBanner.Reading) = when (this) {
    FirstLoginSyncBanner.Phase.pending, FirstLoginSyncBanner.Phase.finished -> Unit
    FirstLoginSyncBanner.Phase.visible -> HLSyncBanner(FirstLoginSyncBanner.text(reading), Modifier.testTag("sync.firstLogin.banner"), showsSpinner = true)
    FirstLoginSyncBanner.Phase.done -> HLSyncBanner(localizedString("sync.banner.done"), Modifier.testTag("sync.firstLogin.done"), symbol = "checkmark.circle.fill")
}

// inlined: windowOpen, firstSyncLanded, isActivelySyncing, bannerText, markCompletedIfDataLanded, showDoneThenFinish: Reading and move above
