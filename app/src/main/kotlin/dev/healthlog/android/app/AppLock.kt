package dev.healthlog.android.app

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import dev.healthlog.android.designsystem.HlLogoutConfirmation
import dev.healthlog.android.designsystem.LogoutConfirmationState
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.services.BiometricGate
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.util.HLClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The lock as `RootView` keeps it in its `@State`. */
internal class AppLock(private val container: AppContainer) {
    private val phase: AuthStore.Phase get() = container.authStore.phase
    private val lockEnabled: Boolean get() = container.settingsStore.biometricLockEnabled
    var locked by mutableStateOf(AppLockClock.startsLocked(phase, lockEnabled))
        private set
    private var unlockInFlight = false
    private val clock = AppLockClock()

    fun authPhaseChanged(): Boolean {
        val locks = clock.authPhaseChanged(to = phase, lockEnabled = lockEnabled)
        if (locks) locked = true
        // Nobody is signed in: there is nothing to lock, and the sign-in must be there.
        if (!phase.isUnlockEligible) locked = false
        return locks
    }

    /** Whether the phone has to ask now. */
    fun scenePhaseChanged(to: ScenePhase): Boolean {
        val eligible = phase.isUnlockEligible
        if (to == ScenePhase.active && !(eligible && lockEnabled)) locked = false
        val locks = clock.scenePhaseChanged(to, now = HLClock.now(), eligible = eligible, lockEnabled = lockEnabled, lockBusy = locked || unlockInFlight)
        if (locks) locked = true
        return locks
    }

    /**
     * Until the app is in front and open. Whether a return locks is decided
     * before the app is in front, so it is known by then; the page of the
     * system that opens the lock covers the app once more.
     */
    suspend fun awaitOpen(lifecycle: Lifecycle) {
        do {
            snapshotFlow { locked }.first { !it }
            lifecycle.withResumed {}
        } while (locked)
    }

    suspend fun tryUnlock(ask: suspend () -> BiometricGate.Result) {
        // The page of the lock can still be tapped while it fades away.
        if (unlockInFlight || !locked) return
        unlockInFlight = true
        try {
            locked = ask() != BiometricGate.Result.Success
            if (!locked) clock.didUnlock()
        } finally {
            unlockInFlight = false
        }
    }
}

/**
 * Shows the lock in the place of [content] while the app is locked. Nothing of
 * the records is drawn behind it, no sheet either. Where the pages stood comes
 * back with the app, and what they keep with `rememberSaveable`; a form that
 * was open starts anew, as on iOS.
 */
@Composable
internal fun LockedContent(container: AppContainer, lock: AppLock, content: @Composable () -> Unit) {
    val ask = rememberDeviceQuestion()
    val signOut = remember { LogoutConfirmationState() }
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current
    // The phone only asks over an app that is in front.
    val unlock: () -> Unit = {
        scope.launch {
            lifecycle.withResumed {}
            lock.tryUnlock(ask)
        }
    }
    LaunchedEffect(lock) { if (lock.locked) unlock() }
    OnChange(container.authStore.phase::class) { _, _ -> if (lock.authPhaseChanged()) unlock() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { lock.scenePhaseChanged(to = ScenePhase.background) }
    // Decided before the first picture after a return. iOS covers its window until then, here the page itself would show.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { if (lock.scenePhaseChanged(to = ScenePhase.active)) unlock() }
    val states = rememberSaveableStateHolder()
    val fade = hlAnimation(tween<Float>(200, easing = EaseInOut))
    Box(Modifier.fillMaxSize()) {
        if (!lock.locked) states.SaveableStateProvider("content", content)
        // It stands there at once and only fades to show the app: what fades in shows the records behind it.
        AnimatedVisibility(lock.locked, enter = EnterTransition.None, exit = fadeOut(fade), label = "lock") {
            RootPrivacyShield(rememberUnavailabilityHint(), onUnlock = unlock, onSignOut = signOut::request)
        }
    }
    HlLogoutConfirmation(signOut) { container.authStore.logout() }
}

/** Asked anew each time the page comes up: a lock of the phone may have been set or removed meanwhile. */
@Composable
private fun rememberUnavailabilityHint(): String? {
    val activity = LocalActivity.current
    val hint = localizedString("Face ID, Touch ID or device passcode are unavailable on this device. Please enable them in the iPhone Settings or sign out here.")
    var isAvailable by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { isAvailable = activity == null || BiometricGate.isAvailable(activity) }
    return if (isAvailable) null else hint
}

@Composable
private fun rememberDeviceQuestion(): suspend () -> BiometricGate.Result {
    val activity = LocalActivity.current
    val answer = remember { arrayOfNulls<CompletableDeferred<Boolean>>(1) }
    val page = rememberLauncherForActivityResult(StartActivityForResult()) { result -> answer[0]?.complete(result.resultCode == Activity.RESULT_OK) }
    return {
        if (activity == null) {
            BiometricGate.Result.Unavailable("no window")
        } else {
            BiometricGate.evaluate(activity) { intent ->
                val given = CompletableDeferred<Boolean>()
                answer[0] = given
                page.launch(intent)
                given.await()
            }
        }
    }
}
