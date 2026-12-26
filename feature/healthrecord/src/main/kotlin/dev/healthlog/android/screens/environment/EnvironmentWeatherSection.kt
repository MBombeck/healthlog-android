package dev.healthlog.android.screens.environment

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLBlockFailure
import dev.healthlog.android.designsystem.HLBlockLoading
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsStatRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStepperHeader
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.DayWeather
import dev.healthlog.android.stores.DayWeatherStore
import dev.healthlog.android.util.Task

/**
 * "Weather" for a person without a movement day: the same day switcher as "Out
 * and about" over the same rows. With Dawarich connected
 * [EnvironmentMovementSection] shows the weather of its own day and this one
 * stays away.
 */
@Composable
fun EnvironmentWeatherSection(store: DayWeatherStore) {
    val phase = store.phase
    if (phase == DayWeatherStore.Phase.Hidden) return
    Section(header = { HLSectionHeader(localizedString("environment.weather.section")) }) {
        HLStepperHeader(
            store.selectedDay?.let { EnvironmentMovementSection.dayTitle(it) } ?: "",
            Modifier.testTag("environment.weather.day"),
            previousLabel = localizedString("environment.movement.previousDay"),
            nextLabel = localizedString("environment.movement.nextDay"),
            canGoPrevious = store.canGoBack,
            canGoNext = store.canGoForward,
            identifier = "environment.weather",
            previous = { Task { store.step(by = -1) } },
            next = { Task { store.step(by = 1) } },
        )
        when (phase) {
            DayWeatherStore.Phase.Hidden -> Unit
            DayWeatherStore.Phase.Loading -> HLBlockLoading(rows = 2)
            DayWeatherStore.Phase.Failed -> HLBlockFailure(
                Modifier.padding(vertical = HLSpace.xxs), localizedString("environment.weather.error"), retryIdentifier = "environment.weather.retry",
            ) { store.retry() }
            is DayWeatherStore.Phase.Loaded -> {
                val weather = phase.weather?.takeIf { it.hasContent }
                if (weather != null) {
                    EnvironmentWeatherRows(weather)
                } else {
                    HLEmptyNote(localizedString("environment.movement.dayEmpty"), Modifier.padding(vertical = HLSpace.xxs).testTag("environment.weather.dayEmpty"))
                }
            }
        }
    }
}

/** The rows of one day's weather: values as sent, a missing one left out, what the server marks as plain text. */
@Composable
fun EnvironmentWeatherRows(weather: DayWeather) {
    for (row in EnvironmentMovementSection.weatherRows(weather)) {
        key(row.id) { HLSettingsStatRow(localizedString(row.label), row.value, Modifier.testTag("environment.weather.row.${row.id}")) }
    }
    val flags = EnvironmentMovementSection.weatherFlags(weather)
    if (flags.isNotEmpty()) HLEmptyNote(flags.joinToString("\n"), Modifier.testTag("environment.weather.flags"))
}
// inlined: switcher, dayContent: the parts of the section
