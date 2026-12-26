package dev.healthlog.android.util

import java.time.DateTimeException
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The time zone of the account, remembered over a restart. The server cuts
 * every day in it; the phone may be somewhere else.
 */
class ProfileTimeZoneBox(private val defaults: UserDefaults, private val sharedPrefs: SharedAccountPrefs? = null) {
    @Volatile
    private var stored: ZoneId? = null

    private fun seed(): ZoneId? = sharedPrefs?.timeZone() ?: zone(defaults.string(forKey = defaultsKey))

    /** What [current] stays at while a form is open, and how many are. */
    @Volatile
    private var held: ZoneId? = null
    private var holders = 0

    /**
     * True while an account without a zone is being given the one of this phone.
     * What asks for a time opens after that, see [HLClock.zone].
     */
    val isBeingNamed = MutableStateFlow(false)

    /** The zone everything is asked for and shown in. */
    val current: ZoneId
        get() = held ?: account

    /**
     * The zone the account has now, whatever form is open: what the reminders go by.
     * The zone of the phone until the account has named one. That one is not kept: the phone may travel meanwhile.
     */
    val account: ZoneId
        get() = stored ?: synchronized(this) { stored ?: seed()?.also { stored = it } } ?: HLClock.deviceZone()

    fun update(timeZone: ZoneId) {
        synchronized(this) { stored = timeZone }
        defaults.set(timeZone.id, forKey = defaultsKey)
        sharedPrefs?.setTimeZone(timeZone)
    }

    /**
     * Agreed with the server and the web: a form keeps the zone it was opened in,
     * for its text, its limits, its note and what it sends. Another one of the
     * account counts from the next form on. Answers what lets go of it again.
     */
    fun hold(): () -> Unit {
        synchronized(this) {
            if (holders++ == 0) held = account
        }
        var isHeld = true
        return {
            synchronized(this) {
                if (isHeld && --holders == 0) held = null
                isHeld = false
            }
        }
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
