package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.SetupAnswer
import dev.healthlog.android.models.SetupLedger
import dev.healthlog.android.models.SetupState
import dev.healthlog.android.repositories.SetupTransport
import dev.healthlog.android.screens.onboarding.SetupFlowPlan
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException

/**
 * One walk through the setup flow the server resolved (server 1.50.0). It holds
 * the screen on display, sends each answer and reads the state again after every
 * write, so "where next" is what the server answered and never what the app
 * thinks it did. Confirming the flow is the server's own step.
 */
class SetupFlowModel(private val transport: SetupTransport, val includesHealthKit: Boolean) {
    /** The screen on display. Null before the walk began and after it ended. */
    var screen: SetupFlowPlan.NativeScreen? by mutableStateOf(null)
        private set
    var state: SetupState? by mutableStateOf(null)
        private set
    var ledger by mutableStateOf(SetupLedger())
        private set
    var isWorking by mutableStateOf(false)
        private set
    var isFinished by mutableStateOf(false)
        private set

    /** The last write's failure, until the next attempt. */
    var error: HLError? by mutableStateOf(null)
        private set

    /** Starts the walk on the resolved state. False when no native screen is left to show. */
    suspend fun begin(state: SetupState, owesDeviceScreens: Boolean): Boolean {
        this.state = state
        isFinished = false
        error = null
        screen = SetupFlowPlan.entryScreen(state.person, includesHealthKit = includesHealthKit, owesDeviceScreens = owesDeviceScreens)
        if (screen == null) return false
        // The answers given so far, for the screens that build on them. A failed read leaves them empty.
        tryOrNull { transport.ledger() }?.let { ledger = it }
        return true
    }

    val canGoBack: Boolean
        get() = previousScreen != null

    fun goBack() {
        if (isWorking) return
        val previous = previousScreen ?: return
        error = null
        screen = previous
    }

    private val previousScreen: SetupFlowPlan.NativeScreen?
        get() {
            val screen = screen ?: return null
            val person = state?.person ?: return null
            return SetupFlowPlan.previousScreen(before = screen, person = person, includesHealthKit = includesHealthKit)
        }

    /** The progress display for the screen on show. */
    val progress: List<SetupFlowPlan.SegmentProgress>
        get() = state?.person?.let { SetupFlowPlan.progress(person = it, current = screen) }.orEmpty()

    /** Records the answer of the screen on display and moves on. */
    suspend fun submit(answer: SetupAnswer) {
        val current = screen
        if (isWorking || current == null) return
        isWorking = true
        error = null
        try {
            ledger = transport.answer(answer)
            var fresh = transport.state()
            // A known question this device cannot ask is passed on the way.
            val passed = SetupFlowPlan.passedScreens(after = current, person = fresh.person, includesHealthKit = includesHealthKit)
            for (step in passed) ledger = transport.answer(SetupAnswer.Skipped(step))
            if (passed.isNotEmpty()) fresh = transport.state()
            state = fresh
            advance(from = current, person = fresh.person)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure as? HLError ?: HLError.Unknown(failure.message.orEmpty())
        } finally {
            isWorking = false
        }
    }

    /**
     * The server confirms the flow itself once the last owed step is answered.
     * A flow that still owes a screen this build does not have stays open there
     * and shows as "Continue setting up".
     */
    private fun advance(from: SetupFlowPlan.NativeScreen, person: SetupState.Person) {
        val next = SetupFlowPlan.nextScreen(after = from, person = person, includesHealthKit = includesHealthKit)
        screen = next
        if (next == null) isFinished = true
    }
}
