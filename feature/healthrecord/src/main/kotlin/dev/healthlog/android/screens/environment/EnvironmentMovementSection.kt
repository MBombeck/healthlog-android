package dev.healthlog.android.screens.environment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsStatRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStepperHeader
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.DayMovement
import dev.healthlog.android.models.DayWeather
import dev.healthlog.android.models.MovementDay
import dev.healthlog.android.stores.MovementStore
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import java.time.ZoneOffset
import java.util.Locale

object EnvironmentMovementSection {
    /** One line: the key of its name, and the server's value as text. */
    data class Row(val id: String, val label: String, val value: String)

    /** Always in this order. What the server does not know has no line. */
    fun rows(movement: DayMovement, locale: Locale = AppLanguage.current.formattingLocale): List<Row> = listOfNotNull(
        movement.distance?.let { d -> d.total?.let { Row("total", "environment.movement.distance.total", distance(it, d.unit, locale)) } },
        movement.distance?.let { d -> d.driving?.let { Row("driving", "environment.movement.distance.driving", distance(it, d.unit, locale)) } },
        movement.distance?.let { d -> d.train?.let { Row("train", "environment.movement.distance.train", distance(it, d.unit, locale)) } },
        movement.placesVisited?.let { Row("places", "environment.movement.places", HLNumberFormat.decimal(it.toDouble(), fractionDigits = 0, locale = locale)) },
        movement.awayFromHomeMinutes?.let { Row("away", "environment.movement.away", duration(it, locale)) },
        movement.travel?.takeIf { it.isTravelDay }?.let { Row("travel", "environment.movement.travelDay", country(it.countryCode, locale)) },
    )

    /** In the order of the web. */
    fun weatherRows(weather: DayWeather, locale: Locale = AppLanguage.current.formattingLocale): List<Row> {
        val degrees = if (weather.temperatureUnit == "fahrenheit") "°F" else "°C"
        val rainUnit = if (weather.precipitationUnit == "in") "in" else "mm"
        fun figure(value: Double, digits: Int, unit: String) = HLNumberFormat.decimal(value, fractionDigits = digits, locale = locale) + " " + unit
        return listOfNotNull(
            weather.low?.let { Row("low", "environment.weather.low", figure(it, 1, degrees)) },
            weather.high?.let { Row("high", "environment.weather.high", figure(it, 1, degrees)) },
            weather.precipitation?.let { Row("precip", "environment.weather.precipitation", figure(it, if (rainUnit == "in") 2 else 1, rainUnit)) },
            weather.pressureSwingHpa?.let { Row("pressure", "environment.weather.pressureSwing", figure(it, 1, "hPa")) },
        )
    }

    /** What the server marks, in the order of the web. */
    fun weatherFlags(weather: DayWeather): List<String> = listOfNotNull(
        if (weather.flags.hotNight) localized("environment.weather.flag.hotNight") else null,
        weather.flags.highPollen.mapNotNull(::pollenName).takeIf { it.isNotEmpty() }?.let { localized("environment.weather.flag.highPollen %@", it.joinToString(", ")) },
        if (weather.flags.veryPoorAir) localized("environment.weather.flag.veryPoorAir") else null,
    )

    /** Null for a kind this build has no name for, which is left out. */
    fun pollenName(kind: String): String? = if (kind in pollenKinds) localized("environment.weather.pollen.$kind") else null

    private val pollenKinds = setOf("alder", "birch", "grass", "mugwort", "olive", "ragweed")

    /** One decimal, as the server rounded it. */
    fun distance(value: Double, unit: String, locale: Locale): String = HLNumberFormat.decimal(value, fractionDigits = 1, locale = locale) + " " + unit

    /** "3 hr, 20 min" */
    fun duration(minutes: Int, locale: Locale): String = HLTimeFormat.duration(maxOf(minutes, 0) * 60.0, locale = locale)

    /** The name of the country, its code where the device has none, "yes" where the server has neither. */
    fun country(code: String?, locale: Locale): String {
        if (code.isNullOrEmpty()) return localized("environment.movement.travelDay.yes")
        val region = code.uppercase(Locale.ROOT)
        // The builder throws at anything but two letters.
        if (region.length != 2 || !region.all { it in 'A'..'Z' }) return region
        return Locale.Builder().setRegion(region).build().getDisplayCountry(locale).ifEmpty { region }
    }

    /** The weekday and the date. */
    fun dayTitle(key: String, locale: Locale = AppLanguage.current.formattingLocale): String =
        MovementDay.date(key)?.let { LocaleFormats.current.date(it, "yMMMMEEEEd", locale, ZoneOffset.UTC) } ?: key
}

/** "Out and about": one day of where the person was, with the way to the days before it, and the weather of that day. [afterRetry] settles whether the weather stands on its own. */
@Composable
fun EnvironmentMovementSection(store: MovementStore, connect: () -> Unit, afterRetry: suspend () -> Unit) {
    if (store.phase == MovementStore.Phase.hidden) return
    Section(header = { HLSectionHeader(localizedString("environment.movement.section")) }) {
        when (store.phase) {
            MovementStore.Phase.hidden -> Unit
            MovementStore.Phase.loading -> CenteredProgress("environment.movement.loading")
            MovementStore.Phase.notConnected -> {
                Note(localizedString("environment.movement.notConnected"), "environment.movement.notConnected")
                HLLinkButton(
                    localizedString("environment.movement.connect"), Modifier.testTag("environment.movement.connect"),
                    alignment = HLLinkButton.Alignment.leading, action = connect,
                )
            }
            MovementStore.Phase.noData -> Note(localizedString("environment.movement.noData"), "environment.movement.noData")
            MovementStore.Phase.failed -> FailedRow(store, afterRetry)
            MovementStore.Phase.ready -> {
                HLStepperHeader(
                    store.selectedDay?.let { EnvironmentMovementSection.dayTitle(it) } ?: "",
                    Modifier.testTag("environment.movement.day"),
                    previousLabel = localizedString("environment.movement.previousDay"),
                    nextLabel = localizedString("environment.movement.nextDay"),
                    canGoPrevious = store.canGoBack,
                    canGoNext = store.canGoForward,
                    identifier = "environment.movement",
                    previous = { Task { store.step(by = -1) } },
                    next = { Task { store.step(by = 1) } },
                )
                DayContent(store, afterRetry)
            }
        }
    }
    val weather = store.weather?.takeIf { store.phase == MovementStore.Phase.ready && it.hasContent } ?: return
    Section(header = { HLSectionHeader(localizedString("environment.weather.section")) }) {
        EnvironmentWeatherRows(weather)
    }
}

@Composable
private fun DayContent(store: MovementStore, afterRetry: suspend () -> Unit) {
    when (val day = store.dayPhase) {
        MovementStore.DayPhase.Loading -> CenteredProgress("environment.movement.dayLoading")
        MovementStore.DayPhase.Failed -> FailedRow(store, afterRetry)
        is MovementStore.DayPhase.Loaded -> {
            val movement = day.movement
            if (movement == null || !movement.hasValues) return Note(localizedString("environment.movement.dayEmpty"), "environment.movement.dayEmpty")
            for (row in EnvironmentMovementSection.rows(movement)) {
                key(row.id) { HLSettingsStatRow(localizedString(row.label), row.value, Modifier.testTag("environment.movement.row.${row.id}")) }
            }
        }
    }
}

@Composable
private fun CenteredProgress(identifier: String) = Box(Modifier.fillMaxWidth().testTag(identifier), Alignment.Center) { ProgressView() }

@Composable
private fun FailedRow(store: MovementStore, afterRetry: suspend () -> Unit) = Column(
    Modifier.padding(vertical = HLSpace.xxs).testTag("environment.movement.failed"),
    Arrangement.spacedBy(HLSpace.sm),
) {
    Text(localizedString("environment.movement.error"), font = Font.hlSubhead, foregroundStyle = HLText.secondary)
    HLButton(HLControlWord.retry.text, Modifier.testTag("environment.movement.retry"), variant = HLButton.Variant.secondary) {
        Task {
            store.retry()
            afterRetry()
        }
    }
}

@Composable
private fun Note(text: String, identifier: String) = HLEmptyNote(text, Modifier.padding(vertical = HLSpace.xxs).testTag(identifier))
// inlined: weatherSection, header, switcher, dayContent, failedRow, note: the parts of the section
// inlined: ConnectionScreen: HealthRecordRoutes opens the page of the integrations, where Dawarich is connected
