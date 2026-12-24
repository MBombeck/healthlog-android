package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.decodeRawIfPresent
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A row of `GET /api/workouts`, and the whole of `GET /api/workouts/{id}`. The
 * server has already folded the same session of two devices into one row. What
 * stands behind [source] comes with the single workout only.
 */
@Serializable
data class WorkoutListEntryDTO(
    val id: String,
    val sportType: String? = null,
    val startedAt: WireDate? = null,
    val endedAt: WireDate? = null,
    val durationSec: Int? = null,
    val distanceM: Double? = null,
    val activeEnergyKcal: Double? = null,
    val avgHr: Double? = null,
    val maxHr: Double? = null,
    val minHr: Double? = null,
    val stepCount: Int? = null,
    val elevationM: Double? = null,
    /** While the session stood still. */
    val pauseDurationSec: Int? = null,
    val source: String,
    val externalId: String? = null,
    /** The row that won among the same session of several devices. [id] when it is this one. */
    val canonicalId: String? = null,
    val route: WorkoutRouteDTO? = null,
    val metadata: WorkoutMetadataDTO? = null,
    val samples: WorkoutSamplesDTO? = null,
    /** The curve the server worked out, for a workout this phone never saw. */
    val hrSeries: WorkoutHrSeriesDTO? = null,
    val zones: WorkoutZonesDTO? = null,
    /** Whole kilometres. */
    val splits: List<WorkoutSplitDTO>? = null,
    val sportContext: WorkoutSportContextDTO? = null,
    /** The figures of the watch. Null on an older server. */
    val performance: WorkoutPerformanceDTO? = null,
)

// MARK: - Workout metadata

/** What the provider said beyond the fields of the row. Keys this app does not know are passed over. */
@Serializable
data class WorkoutMetadataDTO(
    /** 0 to 21. */
    val whoopWorkoutStrain: Double? = null,
    /** 0 to 1 or 0 to 100, depending on the provider. */
    val percentRecorded: Double? = null,
    val altitudeGainMeter: Double? = null,
    val altitudeChangeMeter: Double? = null,
    /** Milliseconds by the provider's own name of the zone. */
    val zoneDurations: Map<String, Double>? = null,
)

// MARK: - Workout samples

/** The curve as it was recorded, whatever recorded it. A row that cannot be read costs only that row. */
@Serializable(with = WorkoutSamplesDTO.Serializer::class)
data class WorkoutSamplesDTO(val sampleCount: Int?, val samples: List<Sample>) {
    @Serializable
    data class Sample(
        val t: WireDate,
        /** Beats per minute. */
        val hr: Double? = null,
        /** Metres per second. */
        val speedMs: Double? = null,
        /** Watts. */
        val power: Double? = null,
        val cadence: Double? = null,
    )

    internal object Serializer : HandWrittenCodable<WorkoutSamplesDTO>("WorkoutSamplesDTO") {
        override fun init(c: KeyedDecodingContainer) = WorkoutSamplesDTO(
            sampleCount = c.decodeIfPresent<Int>("sampleCount"),
            samples = c.decodeLossyArray<Sample>("samples"),
        )
    }
}

// MARK: - Workout enrichment

/** The server's curve of the heart rate, in steps of [bucketSec] seconds from the start. */
@Serializable(with = WorkoutHrSeriesDTO.Serializer::class)
data class WorkoutHrSeriesDTO(
    /** `workout_series` as it was stored, `pulse_window` put together from the pulse around it. */
    val source: String,
    val bucketSec: Int,
    val points: List<Point>,
    /** There is enough to draw the band between min and max. */
    val envelope: Boolean,
) {
    @Serializable
    data class Point(val tSec: Int, val mean: Double, val min: Double, val max: Double)

    internal object Serializer : HandWrittenCodable<WorkoutHrSeriesDTO>("WorkoutHrSeriesDTO") {
        override fun init(c: KeyedDecodingContainer) = WorkoutHrSeriesDTO(
            source = c.decodeIfPresent<String>("source") ?: "",
            bucketSec = c.decodeIfPresent<Int>("bucketSec") ?: 0,
            envelope = c.decodeIfPresent<Boolean>("envelope") ?: false,
            points = tryOrNull { c.decodeLossyArray<Point>("points") }.orEmpty(),
        )
    }
}

/** The time in each zone of effort. Every bound is the server's. */
@Serializable(with = WorkoutZonesDTO.Serializer::class)
data class WorkoutZonesDTO(
    /** `whoop` as the band measured it, `tanaka` from the maximum of the heart rate. */
    val model: String,
    val hrMax: Double?,
    val zones: List<Band>,
    /** Who set the limits of zones the server got from a health store; null for its own and those of WHOOP. */
    val source: WorkoutHeartRateZones.Source? = null,
) {
    @Serializable
    data class Band(
        /** 1 to 5, up to 9 for zones from a health store. */
        val zone: Int,
        val lowBpm: Double? = null,
        val highBpm: Double? = null,
        val seconds: Double,
    )

    internal object Serializer : HandWrittenCodable<WorkoutZonesDTO>("WorkoutZonesDTO") {
        override fun init(c: KeyedDecodingContainer) = WorkoutZonesDTO(
            model = c.decodeIfPresent<String>("model") ?: "",
            hrMax = c.decodeIfPresent<Double>("hrMax"),
            zones = tryOrNull { c.decodeLossyArray<Band>("zones") }.orEmpty(),
            source = tryOrNull { c.decodeRawIfPresent<WorkoutHeartRateZones.Source>("source") },
        )
    }
}

@Serializable
data class WorkoutSplitDTO(
    /** Counted from 1. */
    val km: Int,
    val durationSec: Int,
    val paceSecPerKm: Int,
) {
    val id: Int
        get() = km
}

/** The person's own mean of the last 180 days in this sport. Never that of others. */
@Serializable
data class WorkoutSportContextDTO(val count: Int, val avgDurationSec: Int, val avgDistanceM: Double? = null, val avgAvgHr: Double? = null)

/** The track. A broken point costs only that point. */
@Serializable(with = WorkoutRouteDTO.Serializer::class)
data class WorkoutRouteDTO(
    val geometry: Geometry,
    /** When each point was passed, with speed and heart rate where they were recorded. */
    val samples: List<WorkoutRoutePoint>?,
) {
    val sampleTimestamps: List<Instant>?
        get() = samples?.map { it.t }

    @Serializable(with = Geometry.Serializer::class)
    data class Geometry(
        val type: String,
        /** Longitude, latitude, and the altitude where there is one. */
        val coordinates: List<List<Double>>,
    ) {
        internal object Serializer : HandWrittenCodable<Geometry>("WorkoutRouteDTO.Geometry") {
            override fun init(c: KeyedDecodingContainer) = Geometry(
                type = c.decodeIfPresent<String>("type") ?: "LineString",
                coordinates = c.decodeLossyArray<List<Double>>("coordinates").filter { it.size >= 2 },
            )
        }
    }

    internal object Serializer : HandWrittenCodable<WorkoutRouteDTO>("WorkoutRouteDTO") {
        override fun init(c: KeyedDecodingContainer) = WorkoutRouteDTO(
            geometry = c.decode<Geometry>("geometry"),
            samples = if (c.contains("sampleTimestamps") && !c.decodeNil("sampleTimestamps")) {
                c.decodeLossyArray<WorkoutRoutePoint>("sampleTimestamps")
            } else {
                null
            },
        )
    }
}

/** A bare moment in older tracks, else an object with what was recorded there. */
@Serializable(with = WorkoutRoutePoint.Serializer::class)
data class WorkoutRoutePoint(val t: Instant, val speedMs: Double? = null, val hr: Double? = null) {
    internal object Serializer : KSerializer<WorkoutRoutePoint> {
        override val descriptor = buildClassSerialDescriptor("WorkoutRoutePoint")

        override fun deserialize(decoder: Decoder): WorkoutRoutePoint {
            val input = decoder as JsonDecoder
            val element = input.decodeJsonElement()
            if (element is JsonPrimitive) return WorkoutRoutePoint(KeyedDecodingContainer(JsonObject(mapOf("t" to element)), input.json).decodeDate("t"))
            val c = KeyedDecodingContainer(element as? JsonObject ?: throw SerializationException("WorkoutRoutePoint is not an object"), input.json)
            return WorkoutRoutePoint(
                t = c.decodeDate("t"),
                speedMs = tryOrNull { c.decodeIfPresent<Double>("speedMs") },
                hr = tryOrNull { c.decodeIfPresent<Double>("hr") },
            )
        }

        override fun serialize(encoder: Encoder, value: WorkoutRoutePoint) = throw SerializationException("WorkoutRoutePoint is only read")
    }
}

/** `GET /api/workouts` */
@Serializable(with = WorkoutListResponseDTO.Serializer::class)
data class WorkoutListResponseDTO(
    val workouts: List<WorkoutListEntryDTO>,
    val meta: Meta,
    /** Every sport of the account, the most frequent first, whatever is filtered. With the first page only. */
    val sports: List<WorkoutSportCount>? = null,
    val sources: List<String>? = null,
) {
    @Serializable
    data class Meta(
        /** Of the whole list, not of this page. */
        val total: Int,
        val limit: Int,
        val offset: Int,
        val droppedDuplicates: Int,
    )

    /** A vocabulary that cannot be read costs the filter and never the list. */
    internal object Serializer : HandWrittenCodable<WorkoutListResponseDTO>("WorkoutListResponseDTO") {
        override fun init(c: KeyedDecodingContainer) = WorkoutListResponseDTO(
            workouts = c.decode<List<WorkoutListEntryDTO>>("workouts"),
            meta = c.decode<Meta>("meta"),
            sports = if (c.values["sports"] is JsonArray) c.decodeLossyArray<WorkoutSportCount>("sports") else null,
            sources = if (c.values["sources"] is JsonArray) c.decodeLossyArray<String>("sources").filter { it.isNotEmpty() } else null,
        )
    }
}

@Serializable
data class WorkoutSportCount(val sportType: String, val count: Int)

// omitted: AnyDecodableSkip, TolerantElements, decodeTolerantArray: `decodeLossyArray` skips what it cannot read
