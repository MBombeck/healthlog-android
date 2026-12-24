package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Which source wins, per metric. The PUT replaces the whole object, so what
 * this app does not know has to go back as it came. Swift has a field per
 * metric, twice; here the object is kept whole and read by name.
 */
@Serializable(with = SourcePriorityDTO.Serializer::class)
data class SourcePriorityDTO(
    /** The ladders at the top, and every key nobody here knows. */
    val flat: Map<String, JsonElement> = emptyMap(),
    /** The same ladders in the newer place. It wins where both have one. */
    val metricPriority: Map<String, JsonElement>? = null,
    val deviceTypePriority: JsonElement? = null,
) {
    fun ladder(forMetric: String): List<String>? = metricPriority?.get(forMetric)?.ladder ?: flat[forMetric]?.ladder

    /** Written in both places: an older server reads only the first. */
    fun replacingLadder(forMetric: String, to: List<String>): SourcePriorityDTO {
        val ladder = JsonArray(to.map(::JsonPrimitive))
        return copy(flat = flat + (forMetric to ladder), metricPriority = metricPriority.orEmpty() + (forMetric to ladder))
    }

    internal object Serializer : HandWrittenCodable<SourcePriorityDTO>("SourcePriorityDTO") {
        override fun init(c: KeyedDecodingContainer) = SourcePriorityDTO(
            flat = checked(c.values - setOf("metricPriority", "deviceTypePriority", "inUse")),
            metricPriority = c.values["metricPriority"]?.takeUnless { it is JsonNull }?.let {
                checked(it as? JsonObject ?: throw SerializationException("metricPriority is not an object"))
            },
            deviceTypePriority = c.values["deviceTypePriority"]?.takeUnless { it is JsonNull },
        )

        override fun encode(value: SourcePriorityDTO, c: KeyedEncodingContainer) {
            for ((key, element) in value.flat) c.encode(element, key)
            c.encodeIfPresent(value.metricPriority?.let(::JsonObject), "metricPriority")
            c.encodeIfPresent(value.deviceTypePriority, "deviceTypePriority")
        }

        /** A ladder that is none is a broken answer. A missing one stays missing. */
        private fun checked(values: Map<String, JsonElement>): Map<String, JsonElement> = values.filter { (key, element) ->
            if (key !in knownMetrics) return@filter true
            if (element !is JsonNull && element.ladder == null) throw SerializationException("$key is not a ladder")
            element !is JsonNull
        }
    }

    internal companion object {
        val knownMetrics = setOf(
            "steps", "activeEnergy", "walkingRunningDistance", "flightsClimbed", "sleep", "weight", "bloodPressure", "pulse", "bodyFat",
            "bodyTemperature", "spo2", "hrv", "restingHeartRate", "respiratoryRate", "skinTemperature", "vo2Max", "recovery",
        )
    }
}

/** A list of texts and nothing else. */
internal val JsonElement.ladder: List<String>?
    get() = (this as? JsonArray)?.map { item -> (item as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null }

// inlined: MetricPriority, otherKeys, dictionary, apply, applyToFlat, lookup, flatDictionary, SourcePriorityJSON, SourcePriorityAnyKey, unknownKeys, string, number, bool, array, object, null, stringValue, intValue: the object is kept whole
