package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.APIRefusalDetail
import dev.healthlog.android.models.EmailChannelConfig
import dev.healthlog.android.models.NotificationChannelTestFailure
import dev.healthlog.android.repositories.EmailChannelRepository
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CancellationException

/** The card "E-mail" of the notifications. */
class EmailChannelStore(private val repo: EmailChannelRepository) : LogoutClearable {
    var config: EmailChannelConfig? by mutableStateOf(null)
        private set
    var isWorking by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var testSucceeded by mutableStateOf(false)
        private set
    var testFailure: NotificationChannelTestFailure? by mutableStateOf(null)
        private set

    /** Only on a server that can send mail at all. */
    val showsCard: Boolean
        get() = config?.smtpConfigured == true

    /** A server without the route simply has no card. */
    suspend fun load() {
        try {
            config = repo.config()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            return
        }
    }

    suspend fun save(recipient: String, enabled: Boolean) = run {
        repo.save(recipient, enabled)
        load()
    }

    suspend fun sendTest() = run { testSucceeded = repo.test().sent }

    /** Holds an address. The page is gone by then, an answer still on its way may not be. */
    override fun clearOnLogout() {
        config = null
        isWorking = false
        error = null
        testSucceeded = false
        testFailure = null
    }

    private suspend fun run(action: suspend () -> Unit) {
        isWorking = true
        error = null
        testSucceeded = false
        testFailure = null
        try {
            action()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (refusal: APIRefusalDetail) {
            testFailure = NotificationChannelTestFailure(refusal)
        } catch (failure: Exception) {
            error = failure.asHLError()
            // The operator may have taken the sending away since: the card goes with it.
            if ((failure as? HLError.Server)?.refuses(400) == true) load()
        } finally {
            isWorking = false
        }
    }
}

// omitted: DemoNotice, intercept: the public demo refuses a test itself
