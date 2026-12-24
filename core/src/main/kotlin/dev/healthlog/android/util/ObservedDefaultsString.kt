package dev.healthlog.android.util

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.TreatmentSeriesCapability

/** One string of the user defaults as a value a view can watch. */
class ObservedDefaultsString(private val key: String, private val defaults: UserDefaults = UserDefaults.standard) {
    var value by mutableStateOf(defaults.string(forKey = key))
        private set

    init {
        defaults.addObserver { changed -> if (changed == key) refresh() }
    }

    /** Publishes the stored string when it is another one. */
    fun refresh() {
        val stored = defaults.string(forKey = key)
        if (stored != value) value = stored
    }
}

private val featureKeys by lazy { ObservedDefaultsString(key = ServerFeatureKeys.defaultsKey) }

/** The remembered capability keys, for views. */
val ServerFeatureKeys.observed: ObservedDefaultsString
    get() = featureKeys

private val serverVersion by lazy { ObservedDefaultsString(key = KnownServerVersion.defaultsKey) }

/** The remembered server version, for views. */
val KnownServerVersion.observed: ObservedDefaultsString
    get() = serverVersion

private val treatmentSeries by lazy { ObservedDefaultsString(key = TreatmentSeriesCapability.defaultsKey) }

/** Whether the server has series of treatments, for views. */
val TreatmentSeriesCapability.observed: ObservedDefaultsString
    get() = treatmentSeries

/** The day a calendar or a row of weekdays begins with now: the one of the account, and [fallback] while the server has said nothing. */
fun HLWeekStart.Companion.observedDisplayFirstWeekday(fallback: Int): Int = displayFirstWeekday(stored(`in` = observed.value)) ?: fallback

// omitted: token: the observer is registered in `init` and lives as long as the process
