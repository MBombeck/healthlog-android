package dev.healthlog.android.models

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** A page of rows. One this build cannot read costs itself and not the page. */
@Serializable(with = MeasurementListWireResponse.Serializer::class)
data class MeasurementListWireResponse(
    val measurements: List<MeasurementWireDTO>,
    val meta: MeasurementListResponse.ListMeta? = null,
) {
    internal object Serializer : HandWrittenCodable<MeasurementListWireResponse>("MeasurementListWireResponse") {
        override fun init(c: KeyedDecodingContainer) = MeasurementListWireResponse(
            measurements = c.decode<List<TolerantMeasurementWire>>("measurements").mapNotNull { it.value },
            meta = c.decodeIfPresent<MeasurementListResponse.ListMeta>("meta"),
        )
    }

    @Serializable(with = TolerantMeasurementWireSerializer::class)
    internal class TolerantMeasurementWire(val value: MeasurementWireDTO?)

    internal object TolerantMeasurementWireSerializer :
        HandWrittenCodable<TolerantMeasurementWire>("MeasurementListWireResponse.TolerantMeasurementWire") {
        override fun init(c: KeyedDecodingContainer): TolerantMeasurementWire {
            val value = tryOrNull { c.json.decodeFromJsonElement(MeasurementWireDTO.serializer(), c.values) }
            if (value == null) {
                val rawType = tryOrNull { c.decodeIfPresent<String>("type") }
                HLLog.api.warning("Dropping measurement wire row with unsupported type ${rawType ?: "<unknown>"}")
            }
            return TolerantMeasurementWire(value)
        }
    }
}
