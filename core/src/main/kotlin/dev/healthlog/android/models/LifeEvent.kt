package dev.healthlog.android.models

import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.models.records.encode
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.decodeRaw
import dev.healthlog.android.util.decodeRawIfPresent
import dev.healthlog.android.util.encodeRawIfPresent
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** What a life event is about. */
enum class LifeEventCategory(override val rawValue: String) : RawRepresentable {
    family("FAMILY"),
    home("HOME"),
    work("WORK"),
    loss("LOSS"),
    other("OTHER"),
    ;

    val id: String
        get() = rawValue

    val label: String
        get() = localized(
            when (this) {
                family -> "lifeEvents.category.FAMILY"
                home -> "lifeEvents.category.HOME"
                work -> "lifeEvents.category.WORK"
                loss -> "lifeEvents.category.LOSS"
                other -> "lifeEvents.category.OTHER"
            },
        )
}

/** How exactly a life event is dated. It holds for both ends: at a month the date is its first day, at a year the first of January. */
enum class LifeEventPrecision(override val rawValue: String) : RawRepresentable {
    day("DAY"),
    month("MONTH"),
    year("YEAR"),
    ;

    val id: String
        get() = rawValue

    /** [key] moved to the first day of its month or year, the one spelling the server accepts. */
    fun aligned(key: String): String {
        if (TimelineDay.number(key) == null) return key
        return when (this) {
            day -> key
            month -> "${key.take(7)}-01"
            year -> "${key.take(4)}-01-01"
        }
    }
}

/**
 * One life event. Title and note are the person's most private words: they stay
 * in memory, never in a cache or a log. A category this app does not know reads
 * as none, so an edit asks for one instead of changing it silently.
 */
@Serializable(with = LifeEvent.Serializer::class)
data class LifeEvent(
    val id: String,
    val category: LifeEventCategory?,
    /** Days, `YYYY-MM-DD`, aligned to [precision]. */
    val startDate: String,
    val endDate: String? = null,
    val precision: LifeEventPrecision = LifeEventPrecision.day,
    /** Null when the server could not read the stored title. */
    val title: String?,
    val note: String? = null,
) {
    internal object Serializer : HandWrittenCodable<LifeEvent>("LifeEvent") {
        override fun init(c: KeyedDecodingContainer) = LifeEvent(
            id = c.decode<String>("id"),
            category = tryOrNull { c.decodeRawIfPresent<LifeEventCategory>("category") },
            startDate = c.decode<String>("startDate"),
            endDate = c.tryDecode<String>("endDate"),
            precision = c.decodeRaw<LifeEventPrecision>("precision"),
            title = c.tryDecode<String>("title"),
            note = c.tryDecode<String>("note"),
        )
    }
}

/** A row the app cannot read is left out on its own. */
@Serializable(with = LifeEventList.Serializer::class)
data class LifeEventList(val events: List<LifeEvent>) {
    internal object Serializer : HandWrittenCodable<LifeEventList>("LifeEventList") {
        override fun init(c: KeyedDecodingContainer) = LifeEventList(c.decodeLossyArray<LifeEvent>("events"))
    }
}

/** The body of a create (every required field set) or of an edit (only what changed). Null clears the end or the note. */
@Serializable(with = LifeEventWrite.Serializer::class)
data class LifeEventWrite(
    val category: LifeEventCategory? = null,
    val precision: LifeEventPrecision? = null,
    val startDate: String? = null,
    val endDate: RecordPatchField<String> = RecordPatchField.Unchanged,
    val title: String? = null,
    val note: RecordPatchField<String> = RecordPatchField.Unchanged,
) {
    /** Nothing to send; the server refuses an empty edit. */
    val isEmpty: Boolean
        get() = this == LifeEventWrite()

    internal object Serializer : HandWrittenCodable<LifeEventWrite>("LifeEventWrite") {
        override fun init(c: KeyedDecodingContainer): LifeEventWrite = error("only sent")

        override fun encode(value: LifeEventWrite, c: KeyedEncodingContainer) {
            c.encodeRawIfPresent(value.category, "category")
            c.encodeRawIfPresent(value.precision, "precision")
            c.encodeIfPresent(value.startDate, "startDate")
            value.endDate.encode(into = c, forKey = "endDate")
            c.encodeIfPresent(value.title, "title")
            value.note.encode(into = c, forKey = "note")
        }
    }
}

/** What the form edits, with the server's own rules: a title, a kind and a start; an end not before the start. */
@ConsistentCopyVisibility
data class LifeEventDraft internal constructor(
    val title: String = "",
    val category: LifeEventCategory? = null,
    val precision: LifeEventPrecision = LifeEventPrecision.day,
    val start: String,
    /** Null for a moment, a day for a period. */
    val end: String? = null,
    val note: String = "",
) {
    fun settingTitle(title: String): LifeEventDraft = copy(title = title)

    fun settingCategory(category: LifeEventCategory?): LifeEventDraft = copy(category = category)

    fun settingNote(note: String): LifeEventDraft = copy(note = note)

    /** Another precision moves both ends to its first day. */
    fun settingPrecision(next: LifeEventPrecision): LifeEventDraft = copy(precision = next, start = next.aligned(start), end = end?.let(next::aligned))

    fun settingStart(key: String): LifeEventDraft = copy(start = precision.aligned(key))

    fun settingEnd(key: String?): LifeEventDraft = copy(end = key?.let(precision::aligned))

    val endsBeforeStart: Boolean
        get() = end != null && end < start

    val canSave: Boolean
        get() = trimmedTitle.isNotEmpty() && category != null && !endsBeforeStart

    private val trimmedTitle: String
        get() = title.trimmingWhitespacesAndNewlines()

    private val trimmedNote: String?
        get() = note.trimmingWhitespacesAndNewlines().ifEmpty { null }

    /** The body of a create, null while the form is not complete. */
    fun createBody(): LifeEventWrite? {
        if (!canSave || category == null) return null
        return LifeEventWrite(
            category = category,
            precision = precision,
            startDate = start,
            endDate = if (end == null) RecordPatchField.Unchanged else RecordPatchField.Set(end),
            title = trimmedTitle,
            note = trimmedNote?.let { RecordPatchField.Set(it) } ?: RecordPatchField.Unchanged,
        )
    }

    /**
     * The body of an edit. Precision and both dates travel together when one of
     * them moved, because the server checks them against each other.
     */
    fun patch(`for`: LifeEvent): LifeEventWrite? {
        if (!canSave) return null
        val moved = precision != `for`.precision || start != `for`.startDate || end != `for`.endDate
        return LifeEventWrite(
            title = trimmedTitle.takeIf { it != `for`.title },
            category = category.takeIf { it != `for`.category },
            note = VisitPatch.field(trimmedNote, `for`.note),
            precision = precision.takeIf { moved },
            startDate = start.takeIf { moved },
            endDate = if (moved) end?.let { RecordPatchField.Set(it) } ?: RecordPatchField.Clear else RecordPatchField.Unchanged,
        )
    }

    companion object {
        const val titleLimit = 120
        const val noteLimit = 2000

        /** The years on offer: from 1900 to a few ahead, for what is planned. */
        const val firstYear = 1900

        fun lastYear(today: String = TimelineDay.key(of = HLClock.now())): Int = (today.take(4).toIntOrNull() ?: 2026) + 5

        /** The newest first; a stored year outside the range stays choosable. */
        fun years(including: Int, today: String = TimelineDay.key(of = HLClock.now())): List<Int> {
            val range = firstYear..lastYear(today = today)
            return (range + (if (including in range) emptyList() else listOf(including))).sortedDescending()
        }

        /** A new event on [day] (`YYYY-MM-DD`). */
        fun of(day: String) = LifeEventDraft(start = day)

        fun of(event: LifeEvent) = LifeEventDraft(
            title = event.title.orEmpty(),
            category = event.category,
            precision = event.precision,
            start = event.startDate,
            end = event.endDate,
            note = event.note.orEmpty(),
        )
    }
}

// inlined: setPrecision, setStart, setEnd: `settingPrecision`, `settingStart` and `settingEnd`, a draft is a value here
