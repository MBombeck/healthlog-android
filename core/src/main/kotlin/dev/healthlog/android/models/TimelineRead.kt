package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.decodeRaw
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryDecode
import kotlinx.serialization.Serializable

/** `GET /api/timeline`: the lanes of a life with its record, and beside them values, labs and symptoms as lines. */
@Serializable(with = TimelineRead.Serializer::class)
data class TimelineRead(
    val zoom: TimelineZoom,
    val range: TimelineRange,
    val lanes: List<TimelineLane>,
    val bucket: TimelineBucket,
    val series: List<TimelineValueSeries>,
    /** Everything there is to choose from, whatever the window. */
    val availableSeries: List<String> = emptyList(),
    val labSeries: List<TimelineLabSeries> = emptyList(),
    val availableLabs: List<TimelineLabMarker> = emptyList(),
    val symptomSeries: List<TimelineSymptomSeries> = emptyList(),
    val availableSymptoms: List<TimelineSymptomOption> = emptyList(),
) {
    /** Empty as well when the lane was not sent: the server leaves an empty one out. */
    fun items(of: TimelineLaneKey): List<TimelineItem> = lanes.firstOrNull { it.key == of }?.items.orEmpty()

    /** An element nobody can read is left out, a list that is none is empty. */
    internal object Serializer : HandWrittenCodable<TimelineRead>("TimelineRead") {
        override fun init(c: KeyedDecodingContainer) = TimelineRead(
            zoom = TimelineZoom.entries.fromRawValue(c.tryDecode<String>("zoom")) ?: TimelineZoom.range,
            range = c.decode<TimelineRange>("range"),
            lanes = c.lossy<TimelineLane>("lanes"),
            bucket = TimelineBucket.entries.fromRawValue(c.tryDecode<String>("bucket")) ?: TimelineBucket.month,
            series = c.lossy<TimelineValueSeries>("series"),
            availableSeries = c.tryDecode<List<String>>("availableSeries").orEmpty(),
            labSeries = c.lossy<TimelineLabSeries>("labSeries"),
            availableLabs = c.lossy<TimelineLabMarker>("availableLabs"),
            symptomSeries = c.lossy<TimelineSymptomSeries>("symptomSeries"),
            availableSymptoms = c.lossy<TimelineSymptomOption>("availableSymptoms"),
        )
    }
}

/** [range] names a window of its own. */
enum class TimelineZoom(override val rawValue: String) : RawRepresentable { all("all"), year("year"), quarter("quarter"), range("range") }

/** What one point of a line is the mean of. */
enum class TimelineBucket(override val rawValue: String) : RawRepresentable { quarter("quarter"), month("month"), week("week"), day("day") }

/** Day keys, both ends included. */
@Serializable
data class TimelineRange(
    val from: String,
    val to: String,
    /** The first day of the whole record. Null: it is empty. */
    val dataFrom: String? = null,
)

/** From top to bottom. */
enum class TimelineLaneKey(override val rawValue: String) : RawRepresentable {
    life("life"),
    illness("illness"),
    seizures("seizures"),
    allergies("allergies"),
    medications("medications"),
    vaccinations("vaccinations"),
    visits("visits"),
    labs("labs"),
    documents("documents"),
    cycle("cycle"),
}

/** A medication comes with all of its items as soon as one of them touches the window. */
@Serializable(with = TimelineLane.Serializer::class)
data class TimelineLane(val key: TimelineLaneKey, val items: List<TimelineItem>) {
    internal object Serializer : HandWrittenCodable<TimelineLane>("TimelineLane") {
        override fun init(c: KeyedDecodingContainer) = TimelineLane(key = c.decodeRaw<TimelineLaneKey>("key"), items = c.lossy<TimelineItem>("items"))
    }
}

enum class TimelineItemKind(override val rawValue: String) : RawRepresentable {
    lifeEvent("lifeEvent"),
    travel("travel"),
    episode("episode"),
    chronic("chronic"),
    allergy("allergy"),
    medication("medication"),
    course("course"),
    doseChange("doseChange"),
    pause("pause"),
    vaccination("vaccination"),
    visit("visit"),
    procedure("procedure"),
    labDay("labDay"),
    document("document"),
    cycle("cycle"),
    seizureDay("seizureDay"),

    /** The label of these two is only a code, so the app words them. */
    pregnancy("pregnancy"),
    postpartum("postpartum"),

    /** A word this app does not know. */
    other("other"),
}

@Serializable(with = TimelineItem.Serializer::class)
data class TimelineItem(
    val id: String,
    val kind: TimelineItemKind,
    val start: String,
    /** Null for a point and for what goes on. */
    val end: String? = null,
    val open: Boolean = false,
    /** False: nobody said when it began, [start] only stands in. */
    val startKnown: Boolean = true,
    val label: String,
    /** The dose, or how many values a lab day has. */
    val sub: String? = null,
    /** Shared by the items of one medication. */
    val group: String? = null,
    /** How exactly the dates are known: a life event may name a month or a year only. Everything else is dated to the day. */
    val precision: LifeEventPrecision = LifeEventPrecision.day,
) {
    val isSpan: Boolean
        get() = open || (end != null && end != start)

    /** [sub] of a medication, a course or a change of the dose, in the reader's language. */
    val shownDose: String?
        get() = sub?.let { MedicationDoseText.shown(it) }

    internal object Serializer : HandWrittenCodable<TimelineItem>("TimelineItem") {
        override fun init(c: KeyedDecodingContainer) = TimelineItem(
            id = c.decode<String>("id"),
            kind = TimelineItemKind.entries.fromRawValue(c.decode<String>("kind")) ?: TimelineItemKind.other,
            start = c.decode<String>("start"),
            end = c.tryDecode<String>("end"),
            open = c.tryDecode<Boolean>("open") ?: false,
            startKnown = c.tryDecode<Boolean>("startKnown") ?: true,
            label = c.tryDecode<String>("label") ?: "",
            sub = c.tryDecode<String>("sub"),
            group = c.tryDecode<String>("group"),
            precision = LifeEventPrecision.entries.fromRawValue(c.tryDecode<String>("precision")) ?: LifeEventPrecision.day,
        )
    }
}

/** One line: a type of reading, or `MOOD`. A stretch without a reading has no point. */
@Serializable(with = TimelineValueSeries.Serializer::class)
data class TimelineValueSeries(val key: String, val unit: String?, val points: List<TimelineValuePoint>) {
    internal object Serializer : HandWrittenCodable<TimelineValueSeries>("TimelineValueSeries") {
        override fun init(c: KeyedDecodingContainer) =
            TimelineValueSeries(key = c.decode<String>("key"), unit = c.tryDecode<String>("unit"), points = c.lossy<TimelineValuePoint>("points"))
    }
}

/** The mean of one stretch, [count] readings or days behind it. */
@Serializable(with = TimelineValuePoint.Serializer::class)
data class TimelineValuePoint(val t: String, val mean: Double, val count: Int) {
    /** [t] as a number, worked out once: a zoom places the points many times in a second. */
    val day: Int? = TimelineDay.number(t)

    internal object Serializer : HandWrittenCodable<TimelineValuePoint>("TimelineValuePoint") {
        override fun init(c: KeyedDecodingContainer) =
            TimelineValuePoint(t = c.decode<String>("t"), mean = c.decode<Double>("mean"), count = c.decode<Int>("count"))

        override fun encode(value: TimelineValuePoint, c: KeyedEncodingContainer) {
            c.encode(value.t, "t")
            c.encode(value.mean, "mean")
            c.encode(value.count, "count")
        }
    }
}

/** A symptom the person named, from 0 to 10. */
@Serializable(with = TimelineSymptomSeries.Serializer::class)
data class TimelineSymptomSeries(
    val key: String,
    val definitionId: String,
    /** Null when the server cannot open it. */
    val label: String?,
    val isActive: Boolean = true,
    val points: List<TimelineValuePoint>,
) {
    internal object Serializer : HandWrittenCodable<TimelineSymptomSeries>("TimelineSymptomSeries") {
        override fun init(c: KeyedDecodingContainer) = TimelineSymptomSeries(
            key = c.decode<String>("key"),
            definitionId = c.decode<String>("definitionId"),
            label = c.tryDecode<String>("label"),
            isActive = c.tryDecode<Boolean>("isActive") ?: true,
            points = c.lossy<TimelineValuePoint>("points"),
        )
    }
}

@Serializable
data class TimelineSymptomOption(val key: String, val definitionId: String, val label: String? = null, val isActive: Boolean)
