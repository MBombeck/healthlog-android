package dev.healthlog.android.util

import java.time.DateTimeException
import java.time.ZoneId

/**
 * The time zone of the account, remembered over a restart. The server cuts
 * every day in it; the phone may be somewhere else.
 */
class ProfileTimeZoneBox(private val defaults: UserDefaults, private val sharedPrefs: SharedAccountPrefs? = null) {
    @Volatile
    private var stored: ZoneId? = null

    private fun seed(): ZoneId? = sharedPrefs?.timeZone() ?: zone(defaults.string(forKey = defaultsKey))

    /** The zone of the phone until the account has named one. That one is not kept: the phone may travel meanwhile. */
    val current: ZoneId
        get() = stored ?: synchronized(this) { stored ?: seed()?.also { stored = it } } ?: HLClock.deviceZone()

    fun update(timeZone: ZoneId) {
        synchronized(this) { stored = timeZone }
        defaults.set(timeZone.id, forKey = defaultsKey)
        sharedPrefs?.setTimeZone(timeZone)
    }

    /** What the server sends as text. One this device does not know changes nothing. */
    fun updateIfResolved(identifier: String?) {
        zone(identifier)?.let(::update)
    }

    companion object {
        internal const val defaultsKey = "hl.profile.timeZoneIdentifier"

        /** The app sets this at start, with its stored defaults. */
        @Volatile
        var shared: ProfileTimeZoneBox = ProfileTimeZoneBox(InMemoryUserDefaults())

        fun seedZone(identifier: String?): ZoneId = zone(identifier) ?: HLClock.deviceZone()

        private fun zone(identifier: String?): ZoneId? = try {
            identifier?.let(ZoneId::of)
        } catch (_: DateTimeException) {
            null
        }
    }
}

// omitted: mirrorIntoSharedIfUnset: brings a value of iOS 1.6 into the shared container
