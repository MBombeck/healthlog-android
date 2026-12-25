package dev.healthlog.android.screens.measure

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.models.ReadingTimeZone
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.UserDefaults
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * The time of an entry is chosen in the zone of the account, never in that of
 * the phone. While the two clocks differ, now or at the chosen moment, the
 * field says whose time it is: the place and the time there. The rule all
 * clients share since server 1.51; iOS 1.8.0 follows it later.
 */
internal object EntryTimeZone {
    /** "New York, 12:05", or null while both clocks show the same. Two zones with one clock are one. */
    fun caption(
        chosen: Instant,
        now: Instant = HLClock.now(),
        account: ZoneId = ProfileDay.timeZone,
        device: ZoneId = HLClock.zone(),
        defaults: UserDefaults = UserDefaults.standard,
    ): String? {
        if (!ReadingTimeZone.isAway(account, at = now, device = device) && !ReadingTimeZone.isAway(account, at = chosen, device = device)) return null
        val clock = HLTimeFormat.shortTime(now, HLTimeFormat.current(defaults).formattingLocale, account)
        return HLRowDetail.text(placeName(account, now), clock)
    }

    /** A zone without a place is named by its distance: the sign in "Etc/GMT+4" is the wrong way round. */
    private fun placeName(zone: ZoneId, now: Instant): String {
        if (zone !is ZoneOffset && !zone.id.startsWith("Etc/")) return ReadingTimeZone.placeName(zone)
        val offset = zone.rules.getOffset(now)
        return if (offset == ZoneOffset.UTC) "UTC" else "UTC${offset.id}"
    }
}

/** When it was measured: not later than [latest], in the zone of the account. */
@Composable
internal fun EntryDatePicker(title: String, selection: Instant, onChange: (Instant) -> Unit, latest: Instant, identifier: String) =
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xxs)) {
        DatePicker(selection, onChange, Modifier.testTag(identifier), latest = latest, zone = ProfileDay.timeZone) { HLRowTitle(title) }
        EntryTimeZone.caption(selection)?.let { Text(it, HLTextRole.rowSubtitle, Modifier.testTag("$identifier.zone")) }
    }
