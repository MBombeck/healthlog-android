package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.SetupFeature
import dev.healthlog.android.models.SetupState
import dev.healthlog.android.repositories.SetupTransport
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException

/**
 * The resolved setup state behind the "Finish setting up" card (server 1.50.0).
 * The server decides whether the card shows, which rows it lists and what each
 * says; hiding the card is a write to the server, so it holds on every device.
 * Without the feature key nothing is asked and there is no card.
 */
class SetupStore(private val transport: SetupTransport, private val isOpen: () -> Boolean = { SetupFeature.isOpen() }) : LogoutClearable {
    /** Why hiding the card did not go through. */
    enum class DismissFailure {
        /** 403 `setup.demo`: the shared account of a demo server writes nothing. */
        demo,
        failed,
    }

    var state: SetupState? by mutableStateOf(null)
        private set
    var isDismissing by mutableStateOf(false)
        private set

    /** The last refused hide, until the next attempt or read. */
    var dismissFailure: DismissFailure? by mutableStateOf(null)
        private set

    /** Set when a row led away, so the state is read again on return. */
    private var openedTask = false

    /** Whether the server resolves the setup state at all. */
    val isAvailable: Boolean
        get() = isOpen()

    /** The person half while the server says the card shows. */
    val card: SetupState.Person?
        get() = state?.person?.takeIf { it.cardShown && isOpen() }

    /** Whether the account has hidden the card, so the settings offer to show it again. */
    val canShowCardAgain: Boolean
        get() = isOpen() && state?.person?.cardDismissed == true

    /** Reads the state. A failed read keeps what was shown. */
    suspend fun refresh() {
        if (!isOpen()) {
            state = null
            return
        }
        val fresh = tryOrNull { transport.state() } ?: return
        state = fresh
        dismissFailure = null
    }

    /** A row led away: its task may be done on return. */
    fun noteTaskOpened() {
        openedTask = true
    }

    suspend fun refreshIfTaskWasOpened() {
        if (!openedTask) return
        openedTask = false
        refresh()
    }

    /** Hides the card for the account, or shows it again. A refusal leaves it standing and says why. */
    suspend fun setCardDismissed(dismissed: Boolean): Boolean {
        if (!isOpen() || isDismissing) return false
        isDismissing = true
        dismissFailure = null
        try {
            state = transport.setCardDismissed(dismissed)
            return true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            dismissFailure = dismissFailure(error)
            return false
        } finally {
            isDismissing = false
        }
    }

    override fun clearOnLogout() {
        state = null
        isDismissing = false
        dismissFailure = null
        openedTask = false
    }

    companion object {
        const val demoErrorCode = "setup.demo"

        fun dismissFailure(error: Throwable): DismissFailure = when {
            error is HLError.Server && error.status == 403 && error.code == demoErrorCode -> DismissFailure.demo
            error is HLError.RefusedWithReason && error.code == demoErrorCode -> DismissFailure.demo
            else -> DismissFailure.failed
        }
    }
}
