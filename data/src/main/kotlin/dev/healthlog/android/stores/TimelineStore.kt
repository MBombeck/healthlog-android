package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.TimelineDay
import dev.healthlog.android.models.TimelineLaneKey
import dev.healthlog.android.models.TimelineRead
import dev.healthlog.android.models.TimelineZoom
import dev.healthlog.android.repositories.TimelineRepository
import dev.healthlog.android.screens.timeline.TimelinePeriod
import dev.healthlog.android.screens.timeline.TimelineSummary
import dev.healthlog.android.screens.timeline.TimelineWindow
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.LoadFreshness
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.fromRawValue
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException

/** What the timeline shows, remembered on this phone: the lines and the hidden lanes. */
class TimelinePreferences(private val defaults: UserDefaults = UserDefaults.standard) {
    var values: List<String>
        get() = defaults.stringArray(forKey = valuesKey) ?: defaultValues
        set(value) = defaults.set(value, forKey = valuesKey)

    var hiddenLanes: Set<TimelineLaneKey>
        get() = defaults.stringArray(forKey = hiddenLanesKey).orEmpty().mapNotNull { TimelineLaneKey.entries.fromRawValue(it) }.toSet()
        set(value) = defaults.set(value.map { it.rawValue }.sorted(), forKey = hiddenLanesKey)

    companion object {
        /** The first choice of the web: blood pressure, weight, resting pulse. */
        val defaultValues: List<String> = listOf("BLOOD_PRESSURE_SYS", "WEIGHT", "RESTING_HEART_RATE")
        const val valuesKey = "timeline.values"
        const val hiddenLanesKey = "timeline.hiddenLanes"
    }
}

/**
 * The timeline: its period, its answer, the chosen lines, lanes and day. The
 * module decides whether anything is read at all. A refusal, no right to the
 * whole record or a server without the route, ends the visit without an error.
 */
class TimelineStore(
    private val preferences: TimelinePreferences = TimelinePreferences(),
    private val todayProvider: () -> Int = { TimelineStore.today(at = HLClock.now()) },
    /** The life events of the person and the hints on empty lanes. */
    val lifeEvents: TimelineLifeEvents? = null,
    private val fetch: suspend (zoom: TimelineZoom, from: String?, to: String?, values: List<String>) -> TimelineRead,
) : LogoutClearable {
    constructor(repository: TimelineRepository, preferences: TimelinePreferences = TimelinePreferences(), lifeEvents: TimelineLifeEvents? = null) :
        this(preferences, lifeEvents = lifeEvents, fetch = { zoom, from, to, values -> repository.fetchTimeline(zoom = zoom, from = from, to = to, values = values) })

    sealed interface Phase {
        data object Idle : Phase
        data object Loading : Phase
        data class Loaded(val read: TimelineRead) : Phase

        /** Nothing is read. */
        data object ModuleOff : Phase

        /** 403 or 404. */
        data object Refused : Phase
        data object Failed : Phase
    }

    var phase: Phase by mutableStateOf(Phase.Idle)
        private set

    /** A newer answer is on its way while the last one stays. */
    var isRefreshing by mutableStateOf(false)
        private set
    var period: TimelinePeriod by mutableStateOf(TimelinePeriod.standard)
        private set

    /** The days on the axis. A finger moves them all the time; the request follows once it rests. */
    var window: TimelineWindow by mutableStateOf(TimelinePeriod.standard.window(today = todayProvider(), dataFrom = null))
        private set
    var values: List<String> by mutableStateOf(preferences.values)
        private set
    var hiddenLanes: Set<TimelineLaneKey> by mutableStateOf(preferences.hiddenLanes)
        private set

    /** Null shows the newest day with data. */
    var selectedDay: Int? by mutableStateOf(null)

    /** Then an empty quarter no longer widens itself. */
    private var userChosePeriod = false

    /** The first day of the record, once an answer named it. */
    private var dataFrom: Int? = null

    val today: Int
        get() = todayProvider()

    val read: TimelineRead?
        get() = (phase as? Phase.Loaded)?.read

    /** What the axis shows now asks the server for. */
    val request: TimelinePeriod.Request
        get() = TimelinePeriod.request(`for` = window, period = period, today = today)

    /** A tap on the bar. */
    fun choose(choice: TimelinePeriod) {
        if (choice == TimelinePeriod.custom) return
        userChosePeriod = true
        period = choice
        window = choice.window(today = today, dataFrom = dataFrom)
    }

    /** Two fingers apart ([scale] above 1) or together, from the window the gesture began with. */
    fun zoom(from: TimelineWindow, scale: Double, anchor: Double) =
        moveTo(from.zoomed(by = scale, anchor = anchor, maximumDays = maximumDays, latestEnd = latestEnd))

    fun pan(from: TimelineWindow, days: Int) = moveTo(from.panned(by = days, latestEnd = latestEnd))

    private fun moveTo(next: TimelineWindow) {
        if (next == window) return
        userChosePeriod = true
        period = TimelinePeriod.custom
        window = next
    }

    /** The record and a little room, fifteen years at most. */
    private val maximumDays: Int
        get() {
            val first = dataFrom ?: (today - TimelineWindow.maximumSpan)
            return minOf(TimelineWindow.maximumSpan, maxOf(TimelineWindow.minimumSpan, today - first + 1 + 31))
        }

    /** A twelfth of the span past today. */
    private val latestEnd: Int
        get() = today + maxOf(1, window.span / 12)

    /**
     * Reads what the axis shows. Only an explicit "off" of the module keeps it
     * from reading: while nobody knows, it asks, and a server with the module
     * off says so. False: a newer window overtook this read, or it failed in a
     * way that is worth another one.
     */
    suspend fun load(moduleOn: Boolean?): Boolean {
        if (!reads(moduleOn)) {
            phase = Phase.ModuleOff
            return true
        }
        if (read != null) isRefreshing = true else phase = Phase.Loading
        val request = request
        try {
            val answer = fetch(request.zoom, request.from, request.to, values)
            if (request != this.request) return false
            isRefreshing = false
            dataFrom = answer.range.dataFrom?.let { TimelineDay.number(it) }
            if (shouldOpenOnAll(answer)) {
                // The page reads again for the new window, still by its own choice.
                period = TimelinePeriod.all
                window = TimelinePeriod.all.window(today = today, dataFrom = dataFrom)
                return true
            }
            if (period == TimelinePeriod.all) window = TimelinePeriod.all.window(today = today, dataFrom = dataFrom)
            phase = Phase.Loaded(answer)
            if (selectedDay?.let { window.contains(it) } == false) selectedDay = null
            return true
        } catch (cancellation: CancellationException) {
            isRefreshing = false
            throw cancellation
        } catch (failure: Exception) {
            isRefreshing = false
            if (failure is HLError.Canceled) return false
            phase = TimelineStore.phase(`for` = failure)
            return LoadFreshness.arrived(despite = failure)
        }
    }

    /** The switch on the page: [enable] turns the module on, and the page reads at once. Nothing else would make it read again. */
    suspend fun switchOn(enable: suspend () -> Boolean): Boolean {
        if (!enable()) return false
        load(moduleOn = true)
        return true
    }

    /** Three months that hold nothing of a record with older entries open on everything, until the person picks a period. */
    private fun shouldOpenOnAll(answer: TimelineRead): Boolean {
        val dataFrom = answer.range.dataFrom?.let { TimelineDay.number(it) } ?: return false
        return !userChosePeriod && period == TimelinePeriod.quarter && dataFrom < window.from && isEmpty(answer)
    }

    // MARK: - Choices

    /** Remembered on this phone. */
    fun setValue(key: String, shown: Boolean) {
        val next = values.filter { it != key } + listOfNotNull(key.takeIf { shown })
        if (next == values) return
        values = next
        preferences.values = next
    }

    fun isShown(key: String): Boolean = key in values

    /** Remembered on this phone. */
    fun setLane(key: TimelineLaneKey, shown: Boolean) {
        val next = if (shown) hiddenLanes - key else hiddenLanes + key
        if (next == hiddenLanes) return
        hiddenLanes = next
        preferences.hiddenLanes = next
    }

    /** The day under the board: the picked one, else the newest with data. */
    val summaryDay: Int?
        get() {
            selectedDay?.let { return it }
            val read = read ?: return null
            return TimelineSummary.latestDataDay(read = read, window = window, today = today) ?: minOf(window.to, today)
        }

    /** The lines and lanes stay, they are about the phone. */
    override fun clearOnLogout() {
        phase = Phase.Idle
        isRefreshing = false
        period = TimelinePeriod.standard
        window = TimelinePeriod.standard.window(today = today, dataFrom = null)
        selectedDay = null
        userChosePeriod = false
        dataFrom = null
    }

    companion object {
        /** Today in the zone of the account, in which the server cuts the days. */
        fun today(at: Instant, timeZone: ZoneId = ProfileDay.timeZone): Int =
            TimelineDay.number(TimelineDay.key(of = at, calendar = ProfileDay.calendar(timeZone))) ?: 0

        /** Unless somebody says that it is off. */
        fun reads(moduleOn: Boolean?): Boolean = moduleOn != false

        /** Nothing to draw. */
        fun isEmpty(read: TimelineRead): Boolean = read.lanes.all { it.items.isEmpty() } && read.series.all { it.points.isEmpty() } &&
            read.labSeries.all { it.points.isEmpty() } && read.symptomSeries.all { it.points.isEmpty() }

        internal fun phase(`for`: Exception): Phase = when {
            `for` is HLError.ModuleDisabled -> Phase.ModuleOff
            `for` is HLError.Server && (`for`.status == 403 || `for`.status == 404) -> Phase.Refused
            else -> Phase.Failed
        }
    }
}

/** The visit to the timeline, held by the router: the page finds its period again after it was taken down, and tells a tap of the person from being drawn anew. */
class TimelineSession {
    /** Made by the first page that needs it. */
    var store: TimelineStore? by mutableStateOf(null)

    /** The person opened the page: a row, the link in Insights, a link from outside. */
    var openRequests by mutableIntStateOf(0)
        private set

    /** The turned full screen is up. Only an opening and its X change that. */
    var showsAcross by mutableStateOf(false)
        private set

    /** With the X the page under it leaves as well. */
    var closeRequests by mutableIntStateOf(0)
        private set

    /** The board alone on the whole screen. */
    var showsFullChart by mutableStateOf(false)
        private set
    var turns: TimelineTurns = TimelineTurns.inert
    private var takenRequests = 0

    fun noteOpened() {
        openRequests += 1
    }

    /** Whether an opening is still to be answered. It is answered with this. */
    fun takeOpenRequest(): Boolean {
        if (takenRequests == openRequests) return false
        takenRequests = openRequests
        return true
    }

    /** The phone may turn as long as the full screen is up. */
    fun openAcross() {
        if (showsAcross) return
        HLLog.ui.notice("Timeline: full screen across requested")
        turns.allow(true)
        showsAcross = true
        turns.requestAcross()
    }

    fun openFullChart() {
        if (showsFullChart) return
        HLLog.ui.notice("Timeline: full chart opened")
        showsFullChart = true
    }

    /** What it came from stays. */
    fun closeFullChart() {
        showsFullChart = false
    }

    /** Upright first, then the permission goes, then the page under it. */
    fun closeAcross() {
        if (!showsAcross) return
        showsFullChart = false
        showsAcross = false
        turns.requestUpright()
        turns.allow(false)
        closeRequests += 1
    }

    /** A link from outside takes the full screen down and leaves the page to its own way. */
    fun leaveAcrossForLink() {
        closeFullChart()
        if (!showsAcross) return
        HLLog.ui.notice("Timeline: full screen closed by a link")
        showsAcross = false
        turns.requestUpright()
        turns.allow(false)
    }

    /** A new sign-in begins without the timeline of the last account. */
    fun reset() {
        store = null
        leaveAcrossForLink()
        takenRequests = openRequests
    }

    companion object {
        /** On top of the turned full screen when that is up, else on the page. Never both. */
        fun presentsFullChart(shown: Boolean, acrossIsUp: Boolean, fromAcross: Boolean): Boolean = shown && acrossIsUp == fromAcross
    }
}

/** How the phone is turned. The page hands it in. */
class TimelineTurns(val allow: (Boolean) -> Unit, val requestAcross: () -> Unit, val requestUpright: () -> Unit) {
    companion object {
        val inert = TimelineTurns(allow = {}, requestAcross = {}, requestUpright = {})
    }
}

// omitted: coverPresentationChanged: SwiftUI takes a cover down by itself and says so; here only the page does
// inlined: isCancellation: the first two ways out of load
