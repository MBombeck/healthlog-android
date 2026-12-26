package dev.healthlog.android.screens.notifications

import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.models.EncounterSeriesRef
import dev.healthlog.android.models.TreatmentSeriesDTO
import dev.healthlog.android.models.TreatmentSeriesDraft
import dev.healthlog.android.models.TreatmentSeriesStatus
import dev.healthlog.android.models.displayName
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/** A series of treatments in words. */
object TreatmentSeriesWording {
    fun title(title: String?): String = title?.trimmingWhitespacesAndNewlines()?.ifEmpty { null } ?: localized("series.untitled")

    /** Null for a word of a newer server. */
    fun status(status: TreatmentSeriesStatus): String? = when (status) {
        TreatmentSeriesStatus.Planned -> localized("series.status.planned")
        TreatmentSeriesStatus.Active -> localized("series.status.active")
        TreatmentSeriesStatus.Completed, TreatmentSeriesStatus.Expired -> localized("series.status.completed")
        is TreatmentSeriesStatus.Unknown -> null
    }

    fun tone(status: TreatmentSeriesStatus): HLBadge.Tone = if (status == TreatmentSeriesStatus.Active) HLBadge.Tone.info else HLBadge.Tone.neutral

    fun progress(done: Int, planned: Int?): String =
        if (planned != null) localized("series.progress %lld %lld", done, planned) else localized("series.sessionsDone %lld", done)

    /** Null without an end: then there is nothing to fill. */
    fun progressFraction(done: Int, planned: Int?): Double? =
        if (planned != null && planned > 0) (done.toDouble() / planned).coerceIn(0.0, 1.0) else null

    /** "Session 3 of 6". Null for one that was called off. */
    fun session(ref: EncounterSeriesRef): String? {
        val number = ref.sessionNumber ?: return null
        return ref.plannedSessions?.let { localized("series.sessionOf %lld %lld", number, it) } ?: localized("series.session %lld", number)
    }

    /** The next session, else how long an open series holds. */
    fun meta(series: TreatmentSeriesDTO): String? {
        series.nextSessionAt?.let { return localized("series.next %@", HLDateFormat.dateTime(it)) }
        return if (series.isOpen) validUntil(series) else null
    }

    fun summary(series: TreatmentSeriesDTO): String? = HLRowDetail.text(
        series.performer?.displayName,
        series.firstSessionAt?.let { localized("series.firstSession %@", HLDateFormat.date(it)) },
        validUntil(series),
    )

    private fun validUntil(series: TreatmentSeriesDTO): String? = series.validUntil?.let { day(it) }?.let { localized("series.validUntil %@", it) }

    fun day(key: String): String? = TreatmentSeriesDraft.date(key)?.let { HLDateFormat.date(it) }

    fun visitStatus(raw: String?): String? = when (raw) {
        "PLANNED" -> localized("visit.status.planned")
        "DONE" -> localized("visit.status.done")
        "CANCELLED" -> localized("visit.status.cancelled")
        "NO_SHOW" -> localized("visit.status.noShow")
        else -> null
    }

    fun kind(raw: String): String = when (raw) {
        "ROUTINE" -> localized("series.kind.routine")
        "ACUTE" -> localized("series.kind.acute")
        "SPECIALIST" -> localized("series.kind.specialist")
        "PREVENTIVE" -> localized("series.kind.preventive")
        "EMERGENCY" -> localized("series.kind.emergency")
        "HOSPITAL" -> localized("series.kind.hospital")
        "THERAPY" -> localized("series.kind.therapy")
        "PROCEDURE" -> localized("series.kind.procedure")
        else -> localized("series.kind.other")
    }
}
