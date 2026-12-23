package dev.healthlog.android.util

import dev.healthlog.android.models.GlucoseUnit
import dev.healthlog.android.models.HLUnitPreference
import dev.healthlog.android.models.WeightUnit
import java.time.DateTimeException
import java.time.ZoneId

/**
 * The preferences of the account that a widget or a reminder needs without the
 * app running. Stamped with the account: another account's entry reads as none.
 */
class SharedAccountPrefs(private val defaults: UserDefaults, private val currentUserID: () -> String?) {
    fun timeZone(): ZoneId? {
        val raw = value(timeZoneKey) ?: return null
        return try {
            ZoneId.of(raw)
        } catch (_: DateTimeException) {
            null
        }
    }

    fun glucoseUnit(): GlucoseUnit? = GlucoseUnit.entries.fromRawValue(value(glucoseUnitKey))
    fun unitSystem(): HLUnitPreference? = HLUnitPreference.entries.fromRawValue(value(unitSystemKey))
    fun weightUnit(): WeightUnit? = WeightUnit.entries.fromRawValue(value(weightUnitKey))

    fun setTimeZone(zone: ZoneId) = set(zone.id, timeZoneKey)
    fun setGlucoseUnit(unit: GlucoseUnit) = set(unit.rawValue, glucoseUnitKey)

    fun setAccountUnits(system: HLUnitPreference, weight: WeightUnit) {
        set(system.rawValue, unitSystemKey)
        set(weight.rawValue, weightUnitKey)
    }

    /** Logout: the entries belong to the account that leaves. */
    fun clear() {
        for (key in listOf(userIDKey, timeZoneKey, glucoseUnitKey, unitSystemKey, weightUnitKey)) defaults.removeObject(forKey = key)
    }

    private fun value(forKey: String): String? {
        val user = currentUserID()
        if (user.isNullOrEmpty() || defaults.string(forKey = userIDKey) != user) return null
        return defaults.string(forKey = forKey)
    }

    private fun set(value: String, forKey: String) {
        val user = currentUserID()
        if (user.isNullOrEmpty()) return
        // What another account left must not survive under the new stamp.
        if (defaults.string(forKey = userIDKey) != user) {
            clear()
            defaults.set(user, forKey = userIDKey)
        }
        defaults.set(value, forKey = forKey)
    }

    companion object {
        internal const val userIDKey = "hl.shared.account.userID"
        internal const val timeZoneKey = "hl.shared.account.timeZone"
        internal const val glucoseUnitKey = "hl.shared.account.glucoseUnit"
        internal const val unitSystemKey = "hl.shared.account.unitSystem"
        internal const val weightUnitKey = "hl.shared.account.weightUnit"

        /** The app sets this at start, with its stored defaults and the Keychain. */
        @Volatile
        var live: SharedAccountPrefs = SharedAccountPrefs(InMemoryUserDefaults(), currentUserID = { null })
    }
}

// omitted: appGroupIdentifier: widgets and reminders run in the app's own process space on Android
