package dev.healthlog.android.models

import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.characterCount
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant

/**
 * What the form of a series holds. A new one sends all of it, a change only
 * what changed: what the app does not show, or cannot list, is never touched.
 */
data class TreatmentSeriesDraft(
    val title: String = "",
    val kind: String = "THERAPY",
    /** Null without an end. */
    val plannedSessions: Int? = 6,
    val startsOn: Instant,
    val validUntil: Instant? = null,
    val prescriberId: String? = null,
    val performerId: String? = null,
    /** For a server that takes one condition. */
    val episodeId: String? = null,
    /** For a server that takes several. */
    val episodeIds: List<String> = emptyList(),
    val note: String = "",
) {
    val trimmedTitle: String
        get() = title.trimmingWhitespacesAndNewlines()

    val isValid: Boolean
        get() = trimmedTitle.isNotEmpty() && trimmedTitle.characterCount <= titleLimit && note.characterCount <= noteLimit &&
            (plannedSessions == null || plannedSessions in plannedRange)

    /** Adds it as the last, or takes it out. */
    fun togglingCondition(id: String): TreatmentSeriesDraft = when {
        id in episodeIds -> copy(episodeIds = episodeIds - id)
        episodeIds.size < conditionLimit -> copy(episodeIds = episodeIds + id)
        else -> this
    }

    /** The conditions go as a set or as one, never as both. */
    fun createBody(calendar: Calendar = Calendar.current, multipleConditions: Boolean = false): TreatmentSeriesWrite {
        val trimmedNote = note.trimmingWhitespacesAndNewlines()
        return TreatmentSeriesWrite(
            title = RecordPatchField.Set(trimmedTitle),
            kind = RecordPatchField.Set(kind),
            plannedSessions = field(plannedSessions),
            startsOn = RecordPatchField.Set(dayKey(startsOn, calendar)),
            validUntil = given(validUntil?.let { dayKey(it, calendar) }),
            prescriberId = given(prescriberId),
            performerId = given(performerId),
            episodeId = if (multipleConditions) RecordPatchField.Unchanged else given(episodeId),
            episodeIds = if (multipleConditions) given(episodeIds.ifEmpty { null }) else RecordPatchField.Unchanged,
            note = given(trimmedNote.ifEmpty { null }),
        )
    }

    /** What differs from [against]. */
    fun patch(against: TreatmentSeriesDTO, calendar: Calendar = Calendar.current, multipleConditions: Boolean = false): TreatmentSeriesWrite {
        val before = of(editing = against, calendar = calendar)
        val startKey = dayKey(startsOn, calendar)
        val untilKey = validUntil?.let { dayKey(it, calendar) }
        val trimmedNote = note.trimmingWhitespacesAndNewlines()
        return TreatmentSeriesWrite(
            title = if (trimmedTitle != before.trimmedTitle) RecordPatchField.Set(trimmedTitle) else RecordPatchField.Unchanged,
            kind = if (kind != before.kind) RecordPatchField.Set(kind) else RecordPatchField.Unchanged,
            plannedSessions = changed(plannedSessions, before.plannedSessions),
            startsOn = if (startKey != dayKey(before.startsOn, calendar)) RecordPatchField.Set(startKey) else RecordPatchField.Unchanged,
            validUntil = changed(untilKey, before.validUntil?.let { dayKey(it, calendar) }),
            prescriberId = changed(prescriberId, before.prescriberId),
            performerId = changed(performerId, before.performerId),
            episodeId = if (multipleConditions) RecordPatchField.Unchanged else changed(episodeId, before.episodeId),
            episodeIds = if (multipleConditions) changed(episodeIds, before.episodeIds) else RecordPatchField.Unchanged,
            note = changed(trimmedNote.ifEmpty { null }, before.note.trimmingWhitespacesAndNewlines().ifEmpty { null }),
        )
    }

    companion object {
        val plannedRange = 1..500
        const val titleLimit = 200
        const val noteLimit = 4000
        const val conditionLimit = 100

        fun of(
            editing: TreatmentSeriesDTO? = null,
            today: Instant = HLClock.now(),
            calendar: Calendar = Calendar.current,
        ): TreatmentSeriesDraft {
            val start = calendar.startOfDay(today)
            val series = editing ?: return TreatmentSeriesDraft(startsOn = start)
            return TreatmentSeriesDraft(
                title = series.title.orEmpty(),
                kind = series.kind ?: "THERAPY",
                plannedSessions = series.plannedSessions,
                startsOn = series.startsOn?.let { date(it, calendar) } ?: start,
                validUntil = series.validUntil?.let { date(it, calendar) },
                prescriberId = series.prescriber?.id,
                performerId = series.performer?.id,
                episodeId = series.condition?.id,
                episodeIds = series.conditions.map { it.id },
                note = series.note.orEmpty(),
            )
        }

        /** Ends it today, or takes it up again. */
        fun endBody(ended: Boolean, today: Instant = HLClock.now(), calendar: Calendar = Calendar.current) =
            TreatmentSeriesWrite(endedOn = if (ended) RecordPatchField.Set(dayKey(today, calendar)) else RecordPatchField.Clear)

        // MARK: - Day keys

        /** The day that was picked. */
        fun dayKey(date: Instant, calendar: Calendar = Calendar.current): String = ProfileDay.key(date, calendar.timeZone)

        /** Null for what is no day. */
        fun date(key: String, calendar: Calendar = Calendar.current): Instant? = ReportWindow.day(key)?.atStartOfDay(calendar.timeZone)?.toInstant()

        private fun <T> field(value: T?): RecordPatchField<T> = if (value == null) RecordPatchField.Clear else RecordPatchField.Set(value)

        private fun <T> given(value: T?): RecordPatchField<T> = if (value == null) RecordPatchField.Unchanged else RecordPatchField.Set(value)

        private fun <T> changed(value: T?, before: T?): RecordPatchField<T> = if (value == before) RecordPatchField.Unchanged else field(value)
    }
}

/** A session: when it is, how it went and which series it belongs to. */
data class SeriesVisitDraft(val occurredAt: Instant, val status: String, val seriesId: String?) {
    fun createBody(kind: String?) = SeriesVisitCreate(occurredAt = occurredAt, status = status, kind = kind, seriesId = seriesId)

    fun patch(against: EncounterDTO): SeriesVisitUpdate {
        val before = of(editing = against)
        return SeriesVisitUpdate(
            occurredAt = if (occurredAt != before.occurredAt) RecordPatchField.Set(occurredAt) else RecordPatchField.Unchanged,
            status = if (status != before.status) RecordPatchField.Set(status) else RecordPatchField.Unchanged,
            seriesId = when (seriesId) {
                before.seriesId -> RecordPatchField.Unchanged
                null -> RecordPatchField.Clear
                else -> RecordPatchField.Set(seriesId)
            },
        )
    }

    companion object {
        /** In the order of the web. */
        val statuses = listOf("PLANNED", "DONE", "CANCELLED", "NO_SHOW")

        /** Booked when it lies ahead, done otherwise. */
        fun of(newIn: String?, at: Instant = HLClock.now(), now: Instant = HLClock.now()) =
            SeriesVisitDraft(occurredAt = at, status = if (at > now) "PLANNED" else "DONE", seriesId = newIn)

        fun of(editing: EncounterDTO) =
            SeriesVisitDraft(occurredAt = editing.occurredAt, status = editing.status ?: "DONE", seriesId = editing.series?.id)
    }
}

// inlined: toggleCondition: `togglingCondition`, a draft is a value here
