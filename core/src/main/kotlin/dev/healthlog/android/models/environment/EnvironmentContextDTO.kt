package dev.healthlog.android.models.environment

import dev.healthlog.android.models.lenient
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

// `GET /api/environment`: the home, the trips, and how many days of weather the
// server has. The weather itself stays there. The credit to Open-Meteo is a
// condition of its licence (CC BY 4.0), so it is never empty, whatever arrives.

/** The home, no finer than the town. */
@Serializable
data class EnvironmentHomeDTO(
    val lat: Double? = null,
    val lon: Double? = null,
    val label: String? = null,
    val timezone: String? = null,
    /** From when on days count as spent there. */
    val since: String? = null,
)

/** Days somewhere else, noted by hand. */
@Serializable
data class EnvironmentTravelDTO(
    val id: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val lat: Double? = null,
    val lon: Double? = null,
    val label: String = "",
)

@Serializable
data class EnvironmentContextSummaryDTO(
    val days: Int = 0,
    /** `YYYY-MM-DD` */
    val latestDate: String? = null,
    val latestFetchedAt: String? = null,
)

@Serializable(with = EnvironmentOverviewDTO.Serializer::class)
data class EnvironmentOverviewDTO(
    val home: EnvironmentHomeDTO?,
    val travel: List<EnvironmentTravelDTO>,
    val context: EnvironmentContextSummaryDTO,
    /** Never empty. */
    val attribution: String,
    /** The lines of credit for what is shown. */
    val attributions: List<String> = emptyList(),
    /** Null while the server gets its weather. */
    val lastFetchFailure: EnvironmentFetchFailureDTO? = null,
) {
    companion object {
        const val defaultAttribution = "Weather data by Open-Meteo.com"
        const val attributionURL = "https://open-meteo.com/"
        const val licenseURL = "https://creativecommons.org/licenses/by/4.0/"
    }

    internal object Serializer : HandWrittenCodable<EnvironmentOverviewDTO>("EnvironmentOverviewDTO") {
        override fun init(c: KeyedDecodingContainer) = EnvironmentOverviewDTO(
            home = c.decodeIfPresent<EnvironmentHomeDTO>("home"),
            // A trip that cannot be read drops alone.
            travel = c.decodeLossyArray<EnvironmentTravelDTO>("travel"),
            context = c.decodeIfPresent<EnvironmentContextSummaryDTO>("context") ?: EnvironmentContextSummaryDTO(),
            attribution = c.decodeIfPresent<String>("attribution")?.ifEmpty { null } ?: defaultAttribution,
            attributions = c.lenient<List<String>>("attributions").orEmpty().map { it.trimmingWhitespacesAndNewlines() }.filter { it.isNotEmpty() },
            lastFetchFailure = c.lenient<EnvironmentFetchFailureDTO>("lastFetchFailure"),
        )
    }
}

/** The server asks for weather in the background and keeps failing. */
@Serializable(with = EnvironmentFetchFailureDTO.Serializer::class)
data class EnvironmentFetchFailureDTO(val lastFailedAt: WireDate?, val failures: Int) {
    internal object Serializer : HandWrittenCodable<EnvironmentFetchFailureDTO>("EnvironmentFetchFailureDTO") {
        override fun init(c: KeyedDecodingContainer) = EnvironmentFetchFailureDTO(
            lastFailedAt = tryOrNull { c.decodeDateIfPresent("lastFailedAt") },
            failures = maxOf(c.lenient<Int>("failures") ?: 1, 1),
        )
    }
}
// inlined: LossyTravelRow: decodeLossyArray
