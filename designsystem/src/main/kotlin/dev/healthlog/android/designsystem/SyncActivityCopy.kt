package dev.healthlog.android.designsystem

import android.icu.text.DisplayContext
import android.icu.text.NumberFormat
import android.icu.text.RelativeDateTimeFormatter
import android.icu.util.ULocale
import dev.healthlog.android.stores.SyncActivity
import dev.healthlog.android.stores.SyncAttention
import dev.healthlog.android.stores.SyncChannel
import dev.healthlog.android.stores.SyncSlotGlyph
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import java.util.Locale
import kotlin.math.abs

/** The sentences about the last sync, the same in the footer, the header and the panel. */
internal object SyncActivityCopy {
    /** Seconds in which a sync was "just now". */
    const val justNowWindow = 60.0

    fun lastSyncLine(activity: SyncActivity?, now: Instant, locale: Locale = Locale.getDefault()): String {
        if (activity == null) return localized("sync.activity.never")
        val relative = relativeTime(activity.at, now, RelativeDateTimeFormatter.Style.SHORT, locale)
        return when (activity.channel) {
            SyncChannel.foreground -> localized("sync.activity.lastSynced %@", relative)
            SyncChannel.background -> localized("sync.activity.lastSyncedBackground %@", relative)
        }
    }

    fun lastSyncAccessibility(activity: SyncActivity?, now: Instant, locale: Locale = Locale.getDefault()): String {
        if (activity == null) return localized("sync.activity.never")
        val relative = relativeTime(activity.at, now, RelativeDateTimeFormatter.Style.LONG, locale)
        return when (activity.channel) {
            SyncChannel.foreground -> localized("sync.activity.a11y.synced %@", relative)
            SyncChannel.background -> localized("sync.activity.a11y.syncedBackground %@", relative)
        }
    }

    fun attention(attention: SyncAttention): String = when (attention) {
        is SyncAttention.FailedWrites -> localized("sync.activity.attention.failedWrites %lld", attention.count)
        SyncAttention.Failed -> localized("sync.activity.attention.failed")
        is SyncAttention.Queued -> localized("sync.activity.attention.queued %lld", attention.count)
        is SyncAttention.Stale -> localized("sync.activity.attention.stale")
    }

    fun slot(glyph: SyncSlotGlyph): String = when (glyph) {
        SyncSlotGlyph.Syncing -> localized("sync.status.syncing")
        SyncSlotGlyph.Done -> localized("sync.activity.a11y.done")
        is SyncSlotGlyph.Attention -> attention(glyph.attention)
    }

    /** "5 min. ago", in whole units of the largest that fits. */
    fun relativeTime(date: Instant, now: Instant, style: RelativeDateTimeFormatter.Style, locale: Locale): String {
        val seconds = date.timeIntervalSince(now)
        if (abs(seconds) < justNowWindow) return localized("sync.activity.justNow")
        val (amount, unit) = units.first { abs(seconds) >= it.first }.let { (length, unit) -> (seconds / length).toLong() to unit }
        return RelativeDateTimeFormatter.getInstance(ULocale.forLocale(locale), NumberFormat.getInstance(locale), style, DisplayContext.CAPITALIZATION_NONE)
            .formatNumeric(amount.toDouble(), unit)
    }

    private val units = listOf(
        365.25 * 86400 to RelativeDateTimeFormatter.RelativeDateTimeUnit.YEAR,
        30.44 * 86400 to RelativeDateTimeFormatter.RelativeDateTimeUnit.MONTH,
        7 * 86400.0 to RelativeDateTimeFormatter.RelativeDateTimeUnit.WEEK,
        86400.0 to RelativeDateTimeFormatter.RelativeDateTimeUnit.DAY,
        3600.0 to RelativeDateTimeFormatter.RelativeDateTimeUnit.HOUR,
        60.0 to RelativeDateTimeFormatter.RelativeDateTimeUnit.MINUTE,
    )
}
