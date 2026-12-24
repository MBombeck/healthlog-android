package dev.healthlog.android.app

import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant

/** Where the app is. Swift: `ScenePhase`. */
enum class ScenePhase { active, inactive, background }

/**
 * When the app locks: at a start with a stored session, and after more than
 * half a minute out of sight. Not after someone signed in just now.
 */
class AppLockClock(val gracePeriod: Double = defaultGracePeriod) {
    var backgroundedAt: Instant? = null
        private set
    var sawSignInFlow = false
        private set
    var initialDecisionTaken = false
        private set

    /** Whether the app locks now. */
    fun authPhaseChanged(to: AuthStore.Phase, lockEnabled: Boolean): Boolean = when (to) {
        is AuthStore.Phase.Unauthenticated, is AuthStore.Phase.Authenticating -> {
            sawSignInFlow = true
            false
        }
        is AuthStore.Phase.Unknown -> false
        is AuthStore.Phase.Authenticated -> if (!lockEnabled || initialDecisionTaken) {
            false
        } else {
            initialDecisionTaken = true
            !sawSignInFlow
        }
    }

    /** Whether the app locks now. [lockBusy]: it is locked already, or the phone is asking. */
    fun scenePhaseChanged(to: ScenePhase, now: Instant, eligible: Boolean, lockEnabled: Boolean, lockBusy: Boolean): Boolean {
        when (to) {
            ScenePhase.background -> if (eligible && lockEnabled && !lockBusy) backgroundedAt = now
            ScenePhase.inactive -> Unit
            ScenePhase.active -> {
                val since = backgroundedAt
                backgroundedAt = null
                return eligible && lockEnabled && since != null && now.timeIntervalSince(since) > gracePeriod
            }
        }
        return false
    }

    fun didUnlock() {
        backgroundedAt = null
    }

    companion object {
        const val defaultGracePeriod = 30.0

        /** The first picture of the app is already the lock. */
        fun startsLocked(phase: AuthStore.Phase, lockEnabled: Boolean): Boolean = lockEnabled && phase is AuthStore.Phase.Authenticated
    }
}
