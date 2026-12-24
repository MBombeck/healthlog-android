package dev.healthlog.android.models

import dev.healthlog.android.util.DeviceLocale
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * The zone of the account and the one of the phone. The server cuts the days
 * in the first; when the clocks differ, the app asks once per place. Swift
 * declares it in `SettingsStore+AccountTimeZone.swift`.
 */
object AccountTimeZonePrompt {
    const val declinedDefaultsKey = "hl.settings.accountTimeZone.declinedDeviceZones.v1"

    fun shouldAsk(account: ZoneId?, device: ZoneId, declined: Set<String>, now: Instant = HLClock.now()): Boolean {
        if (account == null || account.id == device.id) return false
        if (account.rules.getOffset(now) == device.rules.getOffset(now)) return false
        return device.id !in declined
    }

    fun declined(`in`: UserDefaults): Set<String> = `in`.stringArray(forKey = declinedDefaultsKey).orEmpty().toSet()

    fun recordDeclined(identifier: String, `in`: UserDefaults) = `in`.set((declined(`in`) + identifier).sorted(), forKey = declinedDefaultsKey)

    fun forget(`in`: UserDefaults) = `in`.removeObject(forKey = declinedDefaultsKey)

    /** The zones named after a place. The others (`GMT+3`, `EST`) are no place a person lives in; iOS does not list them. */
    fun pickerZones(known: Set<String> = ZoneId.getAvailableZoneIds()): List<String> =
        known.filter { (it == "GMT" || '/' in it) && it.substringBefore('/') !in noPlaces }.sorted()

    private val noPlaces = setOf("Etc", "SystemV", "US", "Canada", "Mexico", "Brazil", "Chile")

    /** By the name of the place and by the name of the zone in the reader's language. */
    fun filter(zones: List<String>, query: String, locale: Locale = DeviceLocale.current): List<String> {
        val needle = folded(query.trimmingWhitespacesAndNewlines())
        if (needle.isEmpty()) return zones
        return zones.filter { identifier ->
            val name = LocaleFormats.current.genericZoneName(ZoneId.of(identifier), locale).orEmpty()
            needle in folded(identifier.replace('_', ' ')) || needle in folded(name)
        }
    }

    private fun folded(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT)
}
