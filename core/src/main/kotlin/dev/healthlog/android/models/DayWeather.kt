package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import kotlinx.serialization.Serializable

/** The weather the server keeps for a day, in the units of the account. A part that is missing is left out. */
@Serializable(with = DayWeather.Serializer::class)
data class DayWeather(
    /** `celsius` or `fahrenheit` */
    val temperatureUnit: String = "celsius",
    val low: Double? = null,
    val high: Double? = null,
    /** `mm` or `in` */
    val precipitationUnit: String = "mm",
    val precipitation: Double? = null,
    val pressureSwingHpa: Double? = null,
    val flags: Flags = Flags(),
) {
    data class Flags(
        val hotNight: Boolean = false,
        val veryPoorAir: Boolean = false,
        /** The kinds of pollen in the air, in the server's order. */
        val highPollen: List<String> = emptyList(),
    )

    val hasContent: Boolean
        get() = low != null || high != null || precipitation != null || pressureSwingHpa != null || flags.hotNight || flags.veryPoorAir || flags.highPollen.isNotEmpty()

    internal object Serializer : HandWrittenCodable<DayWeather>("DayWeather") {
        override fun init(c: KeyedDecodingContainer): DayWeather {
            // A number without its unit is not shown.
            val temperature = c.lenientContainer("temperature")
            val temperatureUnit = temperature?.lenient<String>("unit")
            val rain = c.lenientContainer("precipitation")
            val rainUnit = rain?.lenient<String>("unit")
            val flags = c.lenientContainer("flags")
            return DayWeather(
                temperatureUnit = temperatureUnit ?: "celsius",
                low = temperature?.takeIf { temperatureUnit != null }?.lenient<Double>("min"),
                high = temperature?.takeIf { temperatureUnit != null }?.lenient<Double>("max"),
                precipitationUnit = rainUnit ?: "mm",
                precipitation = rain?.takeIf { rainUnit != null }?.lenient<Double>("total"),
                pressureSwingHpa = c.lenient<Double>("pressureSwingHpa"),
                flags = Flags(
                    hotNight = flags?.lenient<Boolean>("hotNight") ?: false,
                    veryPoorAir = flags?.lenient<Boolean>("veryPoorAir") ?: false,
                    highPollen = flags?.lenient<List<String>>("highPollen").orEmpty(),
                ),
            )
        }
    }
}

/** One day: where it went, and its weather. */
data class DayRead(val movement: DayMovement?, val weather: DayWeather? = null)
