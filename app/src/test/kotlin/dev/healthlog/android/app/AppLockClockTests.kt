package dev.healthlog.android.app

import dev.healthlog.android.models.User
import dev.healthlog.android.stores.AuthStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class AppLockClockTests {
    private val authenticated = AuthStore.Phase.Authenticated(User(id = "u1", username = "demo"))
    private val authenticating = AuthStore.Phase.Authenticating(User(id = "u1", username = "demo"))
    private val start = Instant.ofEpochSecond(1_800_000_000)

    private fun AppLockClock.scene(phase: ScenePhase, at: Long, eligible: Boolean = true, lockEnabled: Boolean = true, lockBusy: Boolean = false) =
        scenePhaseChanged(to = phase, now = start.plusSeconds(at), eligible = eligible, lockEnabled = lockEnabled, lockBusy = lockBusy)

    private fun AppLockClock.auth(phase: AuthStore.Phase, lockEnabled: Boolean = true) = authPhaseChanged(to = phase, lockEnabled = lockEnabled)

    @Test
    fun inactiveDoesNotLock() = with(AppLockClock()) {
        assertFalse(scene(ScenePhase.inactive, at = 0))
        assertFalse(scene(ScenePhase.active, at = 300))
    }

    @Test
    fun backgroundLocks() = with(AppLockClock()) {
        assertFalse(scene(ScenePhase.inactive, at = 0))
        assertFalse(scene(ScenePhase.background, at = 1))
        assertFalse(scene(ScenePhase.inactive, at = 60))
        assertTrue(scene(ScenePhase.active, at = 61))
        assertFalse(scene(ScenePhase.active, at = 62))
    }

    @Test
    fun shortBackgroundStaysUnlocked() = with(AppLockClock()) {
        assertFalse(scene(ScenePhase.background, at = 0))
        assertFalse(scene(ScenePhase.active, at = 10))
    }

    @Test
    fun lockBusyDoesNotStamp() = with(AppLockClock()) {
        assertFalse(scene(ScenePhase.background, at = 0, lockBusy = true))
        assertFalse(scene(ScenePhase.active, at = 120))
    }

    @Test
    fun settingOff() = with(AppLockClock()) {
        assertFalse(scene(ScenePhase.background, at = 0, lockEnabled = false))
        assertFalse(scene(ScenePhase.active, at = 600, lockEnabled = false))
        assertFalse(auth(authenticated, lockEnabled = false))
        assertFalse(AppLockClock.startsLocked(authenticated, lockEnabled = false))
        assertTrue(AppLockClock.startsLocked(authenticated, lockEnabled = true))
    }

    @Test
    fun noLockAfterOnboarding() = with(AppLockClock()) {
        assertFalse(auth(AuthStore.Phase.Unknown))
        assertFalse(auth(AuthStore.Phase.Unauthenticated))
        assertFalse(auth(authenticating))
        assertFalse(auth(authenticated))
    }

    @Test
    fun onboardingBackgroundDoesNotCarryOver() = with(AppLockClock()) {
        auth(authenticating)
        assertFalse(scene(ScenePhase.background, at = 0, eligible = false))
        assertFalse(scene(ScenePhase.active, at = 120, eligible = false))
        auth(authenticated)
        assertFalse(scene(ScenePhase.inactive, at = 130))
        assertFalse(scene(ScenePhase.active, at = 200))
    }

    @Test
    fun laterBackgroundStillLocks() = with(AppLockClock()) {
        auth(AuthStore.Phase.Unauthenticated)
        auth(authenticated)
        assertFalse(scene(ScenePhase.background, at = 0))
        assertTrue(scene(ScenePhase.active, at = 45))
    }

    @Test
    fun coldLaunchWithSessionLocks() = with(AppLockClock()) {
        assertFalse(auth(AuthStore.Phase.Unknown))
        assertTrue(auth(authenticated))
        assertFalse(auth(authenticated))
    }
}
