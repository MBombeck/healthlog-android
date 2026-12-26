package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.cache.SWRState
import dev.healthlog.android.models.NotificationChannelStatus
import dev.healthlog.android.models.NotificationPreference
import dev.healthlog.android.models.NotificationPreferencesPayload
import dev.healthlog.android.models.NotificationStatusPayload
import dev.healthlog.android.models.medicationLowStockRunwayMax
import dev.healthlog.android.models.medicationLowStockRunwayMin
import dev.healthlog.android.repositories.MedicationSnooze
import dev.healthlog.android.repositories.NotificationsRepository
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The notifications page of the settings. A switch moves at once and moves back when the server refuses. */
class NotificationsStore(
    private val repo: NotificationsRepository,
    private val swr: SWRCoordinator? = null,
    private val defaults: UserDefaults = UserDefaults.standard,
    private val successHold: Duration = 3.seconds,
) : LogoutClearable {
    var payload: NotificationPreferencesPayload? by mutableStateOf(null)
        private set
    var status: NotificationStatusPayload? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
    var isShowingStaleCache by mutableStateOf(false)
        private set

    /** The channels that are being tried again. */
    var retryingChannelIds: Set<String> by mutableStateOf(emptySet())
        private set

    /** The ones where that worked, for a few seconds. */
    var lastRetrySucceededIds: Set<String> by mutableStateOf(emptySet())
        private set
    private var confirmations: List<Job> = emptyList()

    /** Null is off. Begins with what the server said last. */
    var lowStockRunwayDays: Int? by mutableStateOf(LowStockRunwayPrefStore.days(defaults))
        private set

    /** The full hour of the evening reminder. Begins with what the server said last. */
    var moodReminderHour: Int by mutableIntStateOf(MoodReminderPrefStore.hour(defaults))
        private set

    /** Told once the phone knows the new hour, before the server does. */
    var onMoodReminderHourChanged: (() -> Unit)? = null

    /** Null hides the setting: the server does not know it. */
    var snoozeMinutes: Int? by mutableStateOf(knownSnoozeMinutes())
        private set

    /** Null hides the setting, until it is loaded and on a server without it. */
    var notificationContentDetailed: Boolean? by mutableStateOf(null)
        private set

    suspend fun load() = coroutineScope {
        launch { loadStatus() }
        launch { loadPreferences() }
        launch { loadAuthNotificationPrefs() }
        Unit
    }

    /** A failure leaves what is known. */
    private suspend fun loadAuthNotificationPrefs() {
        try {
            val prefs = repo.authNotificationPrefs()
            prefs.medication?.let { medication ->
                lowStockRunwayDays = prefs.lowStockRunwayDays
                LowStockRunwayPrefStore.setDays(prefs.lowStockRunwayDays, defaults)
                LowStockRunwayPrefStore.setLeadDays(medication.reorderLeadDays, defaults)
                MedicationSnooze.record(serverMinutes = medication.snoozeMinutes, defaults = defaults)
                snoozeMinutes = knownSnoozeMinutes()
            }
            prefs.moodReminderHour?.let(::keepMoodReminderHour)
            notificationContentDetailed = prefs.contentDetailed
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            HLLog.notifications.warning("Reminder settings could not be read, the last ones stay")
        }
    }

    private suspend fun loadPreferences() {
        try {
            if (swr == null) {
                isLoading = true
                attempt { payload = repo.preferences() }
                return
            }
            swr.observe<NotificationPreferencesPayload>(CacheKey.NotificationsPreferences) { repo.preferences() }.collect { state ->
                when (state) {
                    is SWRState.Empty -> {
                        isLoading = true
                        error = null
                    }
                    is SWRState.Cached -> show(state.value, isStale = true)
                    is SWRState.Fresh -> {
                        show(state.value, isStale = false)
                        error = null
                    }
                    is SWRState.Failed -> {
                        state.lastKnown?.let { show(it, isStale = true) }
                        if (state.error.deniesData) payload = null
                        isShowingStaleCache = payload != null
                        error = state.error
                    }
                }
            }
        } finally {
            isLoading = false
        }
    }

    private fun show(value: NotificationPreferencesPayload, isStale: Boolean) {
        payload = value
        isShowingStaleCache = isStale
        isLoading = false
    }

    /** Null switches the warning off. The value stays here also when the server could not be reached. */
    suspend fun setLowStockRunwayDays(days: Int?) {
        val clamped = days?.coerceIn(medicationLowStockRunwayMin, medicationLowStockRunwayMax)
        lowStockRunwayDays = clamped
        LowStockRunwayPrefStore.setDays(clamped, defaults)
        attempt { repo.setLowStockRunwayDays(clamped) }
    }

    /** The hour stays here also when the server could not be reached. */
    suspend fun setMoodReminderHour(hour: Int) {
        keepMoodReminderHour(hour)
        attempt { repo.setMoodReminderHour(moodReminderHour) }
    }

    private fun keepMoodReminderHour(hour: Int) {
        MoodReminderPrefStore.setHour(hour, defaults)
        moodReminderHour = MoodReminderPrefStore.hour(defaults)
        onMoodReminderHourChanged?.invoke()
    }

    /** Every "remind me later" follows at once. */
    suspend fun setSnoozeMinutes(minutes: Int) {
        val previous = snoozeMinutes
        val clamped = MedicationSnooze.clamped(minutes)
        snoozeMinutes = clamped
        MedicationSnooze.record(serverMinutes = clamped, defaults = defaults)
        val landed = attempt {
            val echoed = repo.setMedicationSnoozeMinutes(clamped) ?: return@attempt
            MedicationSnooze.record(serverMinutes = echoed, defaults = defaults)
            snoozeMinutes = echoed.takeIf { it in MedicationSnooze.allowedMinutes } ?: clamped
        }
        if (landed) return
        snoozeMinutes = previous
        MedicationSnooze.record(serverMinutes = previous, defaults = defaults)
    }

    suspend fun setNotificationContentDetailed(detailed: Boolean) {
        val previous = notificationContentDetailed
        notificationContentDetailed = detailed
        if (!attempt { notificationContentDetailed = repo.setNotificationContentDetailed(detailed).contentDetailed ?: detailed }) notificationContentDetailed = previous
    }

    private suspend fun loadStatus() {
        try {
            status = repo.status()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            HLLog.notifications.warning("The state of the channels could not be read")
        }
    }

    /** Null until the server has answered. */
    fun channelStatus(id: String): NotificationChannelStatus? = status?.channels?.firstOrNull { it.id == id }

    suspend fun toggle(channelId: String, eventType: String, to: Boolean) {
        val before = payload ?: return
        val changed = NotificationPreference(channelId = channelId, eventType = eventType, enabled = to)
        val current = before.copy(
            preferences = if (before.preferences.any { it.channelId == channelId && it.eventType == eventType }) {
                before.preferences.map { if (it.channelId == channelId && it.eventType == eventType) changed else it }
            } else {
                before.preferences + changed
            },
        )
        payload = current
        if (attempt { repo.setPreference(channelId = channelId, eventType = eventType, enabled = to) }) {
            swr?.writeThrough(CacheKey.NotificationsPreferences, current)
        } else {
            payload = current.copy(preferences = before.preferences)
        }
    }

    /** A channel the server has paused or given up. A second tap while it runs does nothing. */
    suspend fun retry(channelId: String) {
        if (channelId in retryingChannelIds) return
        retryingChannelIds = retryingChannelIds + channelId
        try {
            val landed = attempt {
                repo.reEnableChannel(channelId = channelId)
                loadStatus()
            }
            if (!landed) return
            lastRetrySucceededIds = lastRetrySucceededIds + channelId
            confirmations = confirmations + Task {
                delay(successHold)
                lastRetrySucceededIds = lastRetrySucceededIds - channelId
            }
        } finally {
            retryingChannelIds = retryingChannelIds - channelId
        }
    }

    /** True when it went through; else [error] says why. */
    private suspend fun attempt(body: suspend () -> Unit): Boolean = try {
        body()
        error = null
        true
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        error = failure.asHLError()
        false
    }

    private fun knownSnoozeMinutes(): Int? =
        if (MedicationCapabilities.isOpen(MedicationCapability.snoozeSetting, defaults)) MedicationSnooze.minutes(defaults) else null

    override fun clearOnLogout() {
        payload = null
        status = null
        error = null
        isShowingStaleCache = false
        retryingChannelIds = emptySet()
        confirmations.forEach { it.cancel() }
        confirmations = emptyList()
        lastRetrySucceededIds = emptySet()
        // iOS keeps these for the next account.
        moodReminderHour = MoodReminderPrefStore.defaultHour
        lowStockRunwayDays = null
        snoozeMinutes = null
        notificationContentDetailed = null
    }
}

// inlined: mirrorMoodReminderHour, moodHourTask, loadMoodReminderHour: loadAuthNotificationPrefs reads the hour with the rest, keepMoodReminderHour keeps it
// omitted: measurementReminderClientManaged, setMeasurementReminderClientManaged, MeasurementReminderPrefStore: silences the push of the iPhone; this app gets none
// omitted: loadPreferencesDirect, statusTask, prefsTask, replacing: one function each
