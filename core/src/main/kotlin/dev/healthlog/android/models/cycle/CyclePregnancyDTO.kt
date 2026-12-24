package dev.healthlog.android.models.cycle

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** A pregnancy or the time after it, as far as the forecast goes. */
@Serializable(with = CyclePregnancyDTO.Serializer::class)
data class CyclePregnancyDTO(
    /** `PREGNANT`, `POSTPARTUM` or nothing. */
    val state: String?,
    val predictionsPaused: Boolean,
) {
    internal object Serializer : HandWrittenCodable<CyclePregnancyDTO>("CyclePregnancyDTO") {
        override fun init(c: KeyedDecodingContainer) = CyclePregnancyDTO(
            state = tryOrNull { c.decodeIfPresent<String>("state") },
            predictionsPaused = tryOrNull { c.decodeIfPresent<Boolean>("predictionsPaused") } ?: false,
        )

        override fun encode(value: CyclePregnancyDTO, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.state, "state")
            c.encode(value.predictionsPaused, "predictionsPaused")
        }
    }
}

/** Whether the server gives no forecast on purpose. Then the device calculates none in its place. */
object CycleForecastPolicy {
    fun isWithheld(calendar: CycleCalendarResponse?, profile: CycleProfileDTO?): Boolean {
        val slim = calendar?.profile
        return slim != null && (!slim.predictionEnabled || slim.rawChartMode) ||
            calendar?.pregnancy?.predictionsPaused == true ||
            profile != null && (!profile.predictionEnabled || profile.rawChartMode) ||
            profile?.pregnancy?.predictionsPaused == true
    }
}
