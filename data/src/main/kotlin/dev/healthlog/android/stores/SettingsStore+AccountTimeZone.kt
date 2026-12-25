package dev.healthlog.android.stores

import dev.healthlog.android.models.AccountTimeZonePrompt
import dev.healthlog.android.models.ReadingTimeZone
import dev.healthlog.android.util.HLClock
import java.time.Instant
import java.time.ZoneId

/** Null while nothing names one: then there is nothing to compare the phone with. */
val SettingsStore.knownAccountTimeZone: ZoneId?
    get() = listOf(accountTimeZoneIdentifier, profile?.timezone).firstNotNullOfOrNull { ReadingTimeZone.zone(it) }

fun SettingsStore.asksToFollowDeviceTimeZone(device: ZoneId = HLClock.deviceZone(), now: Instant = HLClock.now()): Boolean =
    AccountTimeZonePrompt.shouldAsk(knownAccountTimeZone, device, AccountTimeZonePrompt.declined(`in` = defaults), now)

/** Not asked again for this place. */
fun SettingsStore.declineDeviceTimeZone(device: ZoneId = HLClock.deviceZone()) = AccountTimeZonePrompt.recordDeclined(device.id, `in` = defaults)

/** From `SettingsStore+ServerPrefs.swift`: the days of the whole account move with it. */
suspend fun SettingsStore.setAccountTimeZone(identifier: String): Boolean {
    if (zone(identifier) == null) return false
    if (knownAccountTimeZone?.id == identifier) return true
    return changeAccount<String?>(
        identifier, accountTimeZoneIdentifier,
        adopt = {
            accountTimeZoneIdentifier = it
            onProfileTimeZoneChange?.invoke(resolvedProfileTimeZone)
        },
    ) { repo.setAccountTimeZone(identifier).takeIf { zone(it) != null } ?: identifier }
}
