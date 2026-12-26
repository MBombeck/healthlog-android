package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

// The amounts per day the server holds, the course of one nutrient with its
// reference, the targets of the person, and the water button. A unit is always
// the one the row carries.

/** The newest day of one nutrient, and on how many days there was any. */
@Serializable(with = NutrientOverviewRowDTO.Serializer::class)
data class NutrientOverviewRowDTO(
    val nutrient: NutrientCode,
    val unit: String,
    val latestDay: String,
    val latestAmount: Double,
    val daysWithData: Int,
    /** As the server wrote it. Two codes this app does not know are two rows. */
    val rawNutrient: String = nutrient.rawValue,
    /** Null from an older server, like the two below. */
    val latestBySource: NutrientAmountBySource? = null,
    val upperLimit: NutrientUpperLimit? = null,
    val latestAboveUpperLimit: Boolean? = null,
    /** The name in the language of the answer (server 1.51), for a code this app cannot name. */
    val label: String? = null,
) {
    /** The app's own name, else the server's, else the code as words. The row is what the person ate or took, so it always stays. */
    val displayName: String
        get() = NutrientDisplay.name(nutrient, label = label) ?: ServerName.readable(rawNutrient)

    val id: String
        get() = rawNutrient

    internal object Serializer : HandWrittenCodable<NutrientOverviewRowDTO>("NutrientOverviewRowDTO") {
        override fun init(c: KeyedDecodingContainer): NutrientOverviewRowDTO {
            val raw = c.decode<String>("nutrient")
            return NutrientOverviewRowDTO(
                rawNutrient = raw,
                nutrient = NutrientCode.tolerant(raw),
                unit = c.decodeIfPresent<String>("unit") ?: "",
                latestDay = c.decodeIfPresent<String>("latestDay") ?: "",
                latestAmount = c.decodeIfPresent<Double>("latestAmount") ?: 0.0,
                daysWithData = c.decodeIfPresent<Int>("daysWithData") ?: 0,
                latestBySource = tryOrNull { c.decodeIfPresent<NutrientAmountBySource>("latestBySource") },
                upperLimit = tryOrNull { c.decodeIfPresent<NutrientUpperLimit>("upperLimit") },
                latestAboveUpperLimit = tryOrNull { c.decodeIfPresent<Boolean>("latestAboveUpperLimit") },
                label = tryOrNull { c.decodeIfPresent<String>("label") },
            )
        }

        override fun encode(value: NutrientOverviewRowDTO, c: KeyedEncodingContainer) {
            // The code as it came, or an unknown one could not be stored.
            c.encode(value.rawNutrient, "nutrient")
            c.encode(value.unit, "unit")
            c.encode(value.latestDay, "latestDay")
            c.encode(value.latestAmount, "latestAmount")
            c.encode(value.daysWithData, "daysWithData")
            c.encodeIfPresent(value.latestBySource, "latestBySource")
            c.encodeIfPresent(value.upperLimit, "upperLimit")
            c.encodeIfPresent(value.latestAboveUpperLimit, "latestAboveUpperLimit")
            c.encodeIfPresent(value.label, "label")
        }
    }
}

/** `GET /api/nutrients`. A nutrient without data in the window is missing. */
@Serializable(with = NutrientOverviewDTO.Serializer::class)
data class NutrientOverviewDTO(val windowDays: Int, val nutrients: List<NutrientOverviewRowDTO>) {
    internal object Serializer : HandWrittenCodable<NutrientOverviewDTO>("NutrientOverviewDTO") {
        override fun init(c: KeyedDecodingContainer) = NutrientOverviewDTO(
            windowDays = c.decodeIfPresent<Int>("windowDays") ?: 0,
            nutrients = c.decodeLossyArray<NutrientOverviewRowDTO>("nutrients"),
        )

        override fun encode(value: NutrientOverviewDTO, c: KeyedEncodingContainer) {
            c.encode(value.windowDays, "windowDays")
            c.encode(value.nutrients, "nutrients")
        }
    }
}

/** What kind of value the reference is. One this app does not know is shown without its name. */
@Serializable(with = NutrientReferenceKind.Serializer::class)
enum class NutrientReferenceKind(override val rawValue: String) : RawRepresentable {
    /** Population Reference Intake. */
    pri("PRI"),

    /** Adequate Intake. */
    ai("AI"),
    safeLevel("safeLevel"),
    unknown("unknown"),
    ;

    object Serializer :
        TolerantServerEnum<NutrientReferenceKind>(NutrientReferenceKind.entries, unknownFallback = unknown, wireVocabulary = "nutrient reference kind")
}

/** To be reached, or not to be exceeded. A third word is no reference: to guess would colour it wrongly. */
@Serializable
enum class NutrientReferenceDirection(override val rawValue: String) : RawRepresentable {
    target("target"),
    upperGuidance("upperGuidance"),
}

/** Resolved by the server for the sex in the profile. In the unit of the series. */
@Serializable
data class NutrientReferenceDTO(
    val kind: NutrientReferenceKind,
    val direction: NutrientReferenceDirection,
    val value: Double,
    /** Shown word for word. */
    val source: String,
)

@Serializable
enum class NutrientTargetDirection(override val rawValue: String) : RawRepresentable {
    target("target"),
    limit("limit"),
}

/** What the person set for one nutrient, in its unit. */
@Serializable
data class NutrientPersonalTarget(val value: Double, val direction: NutrientTargetDirection)

/** By the code as the server writes it. An entry that cannot be read is left out. */
@Serializable(with = NutrientTargetsDTO.Serializer::class)
data class NutrientTargetsDTO(val targets: Map<String, NutrientPersonalTarget>) {
    internal object Serializer : HandWrittenCodable<NutrientTargetsDTO>("NutrientTargetsDTO") {
        override fun init(c: KeyedDecodingContainer): NutrientTargetsDTO {
            val rows = tryOrNull { c.nestedContainer("targets") } ?: return NutrientTargetsDTO(emptyMap())
            return NutrientTargetsDTO(
                rows.values.keys.mapNotNull { code -> tryOrNull { rows.decode<NutrientPersonalTarget>(code) }?.let { code to it } }.toMap(),
            )
        }
    }
}

/** `PATCH /api/nutrients/targets`. Null takes a target away, a code that is not named keeps its own. */
@Serializable(with = NutrientTargetsPatchDTO.Serializer::class)
data class NutrientTargetsPatchDTO(val targets: Map<String, NutrientPersonalTarget?>) {
    internal object Serializer : HandWrittenCodable<NutrientTargetsPatchDTO>("NutrientTargetsPatchDTO") {
        override fun init(c: KeyedDecodingContainer): NutrientTargetsPatchDTO =
            throw SerializationException("NutrientTargetsPatchDTO is only written")

        override fun encode(value: NutrientTargetsPatchDTO, c: KeyedEncodingContainer) {
            val rows = value.targets.mapValues { (_, target) ->
                target?.let { hlJson.encodeToJsonElement(NutrientPersonalTarget.serializer(), it) } ?: JsonNull
            }
            c.encode<JsonElement>(JsonObject(rows), "targets")
        }
    }
}

/** One day, 0 when nothing was recorded. */
@Serializable(with = NutrientDayPointDTO.Serializer::class)
data class NutrientDayPointDTO(
    val day: String,
    val amount: Double,
    val bySource: NutrientAmountBySource? = null,
    val aboveUpperLimit: Boolean? = null,
) {
    val id: String
        get() = day

    internal object Serializer : HandWrittenCodable<NutrientDayPointDTO>("NutrientDayPointDTO") {
        override fun init(c: KeyedDecodingContainer) = NutrientDayPointDTO(
            day = c.decodeIfPresent<String>("day") ?: "",
            amount = c.decodeIfPresent<Double>("amount") ?: 0.0,
            bySource = tryOrNull { c.decodeIfPresent<NutrientAmountBySource>("bySource") },
            aboveUpperLimit = tryOrNull { c.decodeIfPresent<Boolean>("aboveUpperLimit") },
        )
    }
}

/** `GET /api/nutrients/daily`: every day of the window, and what the amount is compared with. */
@Serializable(with = NutrientDailySeriesDTO.Serializer::class)
data class NutrientDailySeriesDTO(
    val nutrient: NutrientCode,
    val unit: String,
    val windowDays: Int,
    val days: List<NutrientDayPointDTO>,
    /** Null when the profile names no sex, or the nutrient has none. */
    val reference: NutrientReferenceDTO?,
    val rawNutrient: String = nutrient.rawValue,
    val upperLimit: NutrientUpperLimit? = null,
    /** The chart prefers it over [reference]. */
    val personalTarget: NutrientPersonalTarget? = null,
) {
    /** Until the next read. */
    fun withPersonalTarget(target: NutrientPersonalTarget?): NutrientDailySeriesDTO = copy(personalTarget = target)

    val latestNonEmptyDay: NutrientDayPointDTO?
        get() = days.filter { it.amount > 0 }.maxByOrNull { it.day }

    internal object Serializer : HandWrittenCodable<NutrientDailySeriesDTO>("NutrientDailySeriesDTO") {
        override fun init(c: KeyedDecodingContainer): NutrientDailySeriesDTO {
            val raw = c.decode<String>("nutrient")
            return NutrientDailySeriesDTO(
                rawNutrient = raw,
                nutrient = NutrientCode.tolerant(raw),
                unit = c.decodeIfPresent<String>("unit") ?: "",
                windowDays = c.decodeIfPresent<Int>("windowDays") ?: 0,
                days = c.decodeIfPresent<List<NutrientDayPointDTO>>("days").orEmpty(),
                reference = tryOrNull { c.decodeIfPresent<NutrientReferenceDTO>("reference") },
                upperLimit = tryOrNull { c.decodeIfPresent<NutrientUpperLimit>("upperLimit") },
                personalTarget = tryOrNull { c.decodeIfPresent<NutrientPersonalTarget>("personalTarget") },
            )
        }
    }
}

/** Adds to the water of today, or puts another total in its place. */
@Serializable
enum class NutrientWaterWriteMode(override val rawValue: String) : RawRepresentable {
    add("add"),
    set("set"),
}

/** `POST /api/nutrients/water` */
@Serializable
data class NutrientWaterWriteRequestDTO(val amountMl: Double, val mode: NutrientWaterWriteMode, val day: String? = null)

/** What was entered by hand on that day, without what a health store sent. */
@Serializable(with = NutrientWaterWriteResponseDTO.Serializer::class)
data class NutrientWaterWriteResponseDTO(val day: String, val nutrient: String, val source: String, val amount: Double, val unit: String) {
    internal object Serializer : HandWrittenCodable<NutrientWaterWriteResponseDTO>("NutrientWaterWriteResponseDTO") {
        override fun init(c: KeyedDecodingContainer) = NutrientWaterWriteResponseDTO(
            day = c.decodeIfPresent<String>("day") ?: "",
            nutrient = c.decodeIfPresent<String>("nutrient") ?: "water",
            source = c.decodeIfPresent<String>("source") ?: "MANUAL",
            amount = c.decodeIfPresent<Double>("amount") ?: 0.0,
            unit = c.decodeIfPresent<String>("unit") ?: "ml",
        )
    }
}

// omitted: LossyNutrientRow, Lossy: `decodeLossyArray` skips what it cannot read
// omitted: CodeKey, stringValue, intValue: the keys of a JSON object are its keys here
