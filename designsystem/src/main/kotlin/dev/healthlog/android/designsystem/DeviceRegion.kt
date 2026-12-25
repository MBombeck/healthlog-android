package dev.healthlog.android.designsystem

import android.content.Context
import android.content.res.Resources
import android.icu.util.TimeZone
import android.telephony.TelephonyManager
import dev.healthlog.android.util.HLClock
import java.util.Locale

/**
 * The country the phone is in, for what depends on the place and not on the
 * language: the number of the ambulance. iOS has a setting of its own for the
 * region. Android has none, the region there is a part of the language: a phone
 * in "English (United States)" says US wherever it is. So the network is asked
 * first, then the SIM card.
 */
object DeviceRegion {
    /** An upper case ISO code, null where nothing says it for certain. */
    fun current(context: Context): String? {
        val telephony = context.getSystemService(TelephonyManager::class.java)
        return resolve(
            // Some devices without a phone answer with an exception.
            network = runCatching { telephony?.networkCountryIso }.getOrNull(),
            sim = runCatching { telephony?.simCountryIso }.getOrNull(),
            language = Resources.getSystem().configuration.locales[0]?.country,
            clock = runCatching { TimeZone.getRegion(HLClock.deviceZone().id) }.getOrNull(),
        )
    }

    /** Without a network and a card the region of the [language] counts, but not against the zone of the [clock]: then nobody knows. */
    internal fun resolve(network: String?, sim: String?, language: String?, clock: String?): String? {
        (country(network) ?: country(sim))?.let { return it }
        val zone = country(clock)
        return country(language)?.takeIf { zone == null || zone == it }
    }

    /** "001" is the world, and an empty text is no answer. */
    private fun country(code: String?): String? = code?.uppercase(Locale.ROOT)?.takeIf { it.length == 2 && it.all { letter -> letter in 'A'..'Z' } }
}
