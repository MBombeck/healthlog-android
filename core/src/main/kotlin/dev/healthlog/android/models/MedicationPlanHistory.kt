package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/**
 * **`GET /api/medications/{id}/schedule-revisions`**.
 *
 * Every change of a plan closes the one before it: the server keeps its times
 * and from when to when it held, and grades the doses of that time by it.
 */
@Serializable
data class MedicationPlanHistory(
    /** Closed plans, the newest first. */
    val revisions: List<Revision>,
) {
    @Serializable
    data class Revision(
        val id: String,
        val validFrom: WireDate,
        val validUntil: WireDate,
        /** Empty for a stretch without a plan (as needed, or not tracked). */
        val entries: List<Entry>,
    )

    /** One row of a closed plan. */
    @Serializable(with = Entry.Serializer::class)
    data class Entry(
        val timesOfDay: List<String>,
        val dose: String? = null,
        /**
         * How often it held. Null from a server before 1.51.0
         * (`medication.schedule-revision-rhythm`), which leaves it out. That is
         * "not known", never "daily".
         */
        val rhythm: Rhythm? = null,
    ) {
        internal object Serializer : HandWrittenCodable<Entry>("MedicationPlanHistory.Entry") {
            override fun init(c: KeyedDecodingContainer) = Entry(
                timesOfDay = c.decode<List<String>>("timesOfDay"),
                dose = c.decodeIfPresent<String>("dose"),
                // The fields come together or not at all.
                rhythm = if (c.contains("rrule")) tryOrNull { Rhythm.decode(c) } else null,
            )

            override fun encode(value: Entry, c: KeyedEncodingContainer) {
                c.encode(value.timesOfDay, "timesOfDay")
                c.encodeIfPresent(value.dose, "dose")
                value.rhythm?.encode(c)
            }
        }
    }

    /** The rhythm of a row in the fields a schedule has. */
    data class Rhythm(
        val scheduleType: String? = null,
        val rrule: String? = null,
        val rollingIntervalDays: Int? = null,
        val daysOfWeek: String? = null,
        val cyclicOnWeeks: Int? = null,
        val cyclicOffWeeks: Int? = null,
        /** Whether a rhythm is stored that nobody can read. Only `false` makes a row without any rhythm field a daily one. */
        val rhythmUnreadable: Boolean? = null,
    ) {
        /** `null` in every field, written out, so the row still reads as one that named its rhythm. */
        internal fun encode(c: KeyedEncodingContainer) {
            fun text(value: String?, key: String) = if (value == null) c.encodeNil(key) else c.encode(value, key)
            fun number(value: Int?, key: String) = if (value == null) c.encodeNil(key) else c.encode(value, key)
            text(scheduleType, "scheduleType")
            text(rrule, "rrule")
            number(rollingIntervalDays, "rollingIntervalDays")
            text(daysOfWeek, "daysOfWeek")
            number(cyclicOnWeeks, "cyclicOnWeeks")
            number(cyclicOffWeeks, "cyclicOffWeeks")
            c.encodeIfPresent(rhythmUnreadable, "rhythmUnreadable")
        }

        internal companion object {
            fun decode(c: KeyedDecodingContainer) = Rhythm(
                scheduleType = c.decodeIfPresent<String>("scheduleType"),
                rrule = c.decodeIfPresent<String>("rrule"),
                rollingIntervalDays = c.decodeIfPresent<Int>("rollingIntervalDays"),
                daysOfWeek = c.decodeIfPresent<String>("daysOfWeek"),
                cyclicOnWeeks = c.decodeIfPresent<Int>("cyclicOnWeeks"),
                cyclicOffWeeks = c.decodeIfPresent<Int>("cyclicOffWeeks"),
                rhythmUnreadable = c.decodeIfPresent<Boolean>("rhythmUnreadable"),
            )
        }
    }
}
