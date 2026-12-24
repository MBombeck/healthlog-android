package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.TimelineLabMarker
import dev.healthlog.android.models.TimelineLabRead
import dev.healthlog.android.models.TimelineLabSeries
import dev.healthlog.android.repositories.TimelineRepository
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localizedStandardCompare
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import kotlinx.coroutines.CancellationException

/**
 * The lab value under the chart of a metric. It belongs to the page of the
 * metric and never outlives it. The timeline is asked only when there is
 * something to show: once a value is chosen, or when the person opens the choice.
 *
 * A refusal (the timeline off, a grant that does not reach it, a server without
 * it) hides the choice for the rest of the visit; any other failure keeps it and
 * offers to try again.
 */
class ChartLabOverlayModel(
    private val kind: MetricKind,
    private val preference: ChartLabOverlayPreference = ChartLabOverlayPreference(),
    private val fetch: suspend (from: String, to: String, markerKey: String?) -> TimelineLabRead,
) {
    constructor(kind: MetricKind, repository: TimelineRepository, preference: ChartLabOverlayPreference = ChartLabOverlayPreference()) :
        this(kind, preference, { from, to, key -> repository.fetchLabs(from = from, to = to, markerKey = key) })

    sealed interface Phase {
        /** None chosen: nothing under the chart. */
        data object Idle : Phase
        data object Loading : Phase
        data class Loaded(val series: TimelineLabSeries) : Phase

        /** The chosen one is not in the record: nothing under the chart, and nothing said. */
        data object Missing : Phase
        data object Failed : Phase
    }

    sealed interface Choices {
        data object NotLoaded : Choices
        data object Loading : Choices
        data class Loaded(val markers: List<TimelineLabMarker>) : Choices
        data object Failed : Choices
    }

    var phase: Phase by mutableStateOf(Phase.Idle)
        private set
    var choices: Choices by mutableStateOf(Choices.NotLoaded)
        private set

    /** The server refused the timeline for this visit. */
    var isRefused by mutableStateOf(false)
        private set

    /** A loaded one stands while a newer window is on its way. */
    var isRefreshing by mutableStateOf(false)
        private set
    var selectedKey: String? by mutableStateOf(preference.markerKey(kind))
        private set

    /** The chosen one over the window of the chart, and with it every one the record has. */
    suspend fun load(days: Int, now: Instant = HLClock.now(), calendar: Calendar = Calendar.current) {
        val key = selectedKey
        if (isRefused || key == null) {
            phase = Phase.Idle
            return
        }
        if (phase is Phase.Loaded) isRefreshing = true else phase = Phase.Loading
        val (from, to) = labWindow(days = days, now = now, calendar = calendar)
        try {
            val read = fetch(from, to, key)
            if (key != selectedKey) return
            choices = Choices.Loaded(read.availableLabs)
            phase = read.series(key)?.let { Phase.Loaded(it) } ?: Phase.Missing
            isRefreshing = false
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (error == HLError.Canceled) return
            isRefreshing = false
            isRefused = isRefusal(error)
            phase = if (isRefused) Phase.Idle else Phase.Failed
        }
    }

    /** The values the record has, for the choice. A window of one day keeps the answer small; the values do not depend on it. */
    suspend fun loadChoices(now: Instant = HLClock.now(), calendar: Calendar = Calendar.current) {
        if (isRefused || choices is Choices.Loaded) return
        choices = Choices.Loading
        val today = TimelineRepository.dayKey(now, calendar = calendar)
        try {
            choices = Choices.Loaded(fetch(today, today, null).availableLabs)
        } catch (cancellation: CancellationException) {
            choices = Choices.NotLoaded
            throw cancellation
        } catch (error: Exception) {
            choices = Choices.NotLoaded
            if (error == HLError.Canceled) return
            isRefused = isRefusal(error)
            if (isRefused) phase = Phase.Idle else choices = Choices.Failed
        }
    }

    /** Lets the choice be read again after a failure. */
    fun retryChoices() {
        if (choices == Choices.Failed) choices = Choices.NotLoaded
    }

    /** One for a metric, or none, and it is remembered. Never two, so the chart stays calm. */
    fun select(key: String?) {
        if (key == selectedKey) return
        selectedKey = key
        preference.setMarkerKey(key, kind)
        isRefreshing = false
        phase = if (key == null) Phase.Idle else Phase.Loading
    }

    /** The values of one panel. [panel] is null for "Other". */
    data class MarkerGroup(val panel: String?, val markers: List<TimelineLabMarker>)

    companion object {
        /** The record is closed here: the area is off, no right, no route. */
        fun isRefusal(error: Exception): Boolean =
            error is HLError.ModuleDisabled || error is HLError.Server && (error.status == 403 || error.status == 404)

        /** By panel, the panels by name and those without one last. */
        fun groups(markers: List<TimelineLabMarker>): List<MarkerGroup> {
            val byName = Comparator<TimelineLabMarker> { one, other -> localizedStandardCompare(one.name, other.name) }
            val (other, named) = markers.partition { it.panel.orEmpty().trimmingWhitespacesAndNewlines().isEmpty() }
            val groups = named.groupBy { it.panel.orEmpty().trimmingWhitespacesAndNewlines() }.toList()
                .sortedWith { one, next -> localizedStandardCompare(one.first, next.first) }
                .map { (panel, list) -> MarkerGroup(panel, list.sortedWith(byName)) }
            return if (other.isEmpty()) groups else groups + MarkerGroup(panel = null, markers = other.sortedWith(byName))
        }

        /** The window of the chart as the timeline reads it: whole days up to today, no more than the server takes. */
        internal fun labWindow(days: Int, now: Instant, calendar: Calendar): Pair<String, String> {
            val span = days.coerceIn(1, TimelineRepository.maximumWindowDays)
            val start = calendar.dateByAddingDays(-(span - 1), to = now)
            return TimelineRepository.dayKey(start, calendar = calendar) to TimelineRepository.dayKey(now, calendar = calendar)
        }
    }
}

/** Which lab value was chosen for each metric, on this phone. Only its key is kept, never a reading. */
class ChartLabOverlayPreference(private val defaults: UserDefaults = UserDefaults.standard) {
    fun markerKey(`for`: MetricKind): String? = defaults.string(forKey = defaultsKey(`for`))?.takeIf(TimelineRepository::isMarkerKey)

    fun setMarkerKey(key: String?, `for`: MetricKind) {
        if (key != null && TimelineRepository.isMarkerKey(key)) defaults.set(key, forKey = defaultsKey(`for`)) else defaults.removeObject(forKey = defaultsKey(`for`))
    }

    companion object {
        fun defaultsKey(`for`: MetricKind): String = "insights.labOverlay.${`for`.rawValue}"
    }
}

// inlined: isCancellation: the two catches of load and loadChoices
// omitted: id: a data class is its own identity
