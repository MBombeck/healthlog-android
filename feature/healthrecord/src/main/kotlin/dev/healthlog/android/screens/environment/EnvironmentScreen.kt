package dev.healthlog.android.screens.environment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.FeatureDisabledCard
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAsyncListPhase
import dev.healthlog.android.designsystem.HLAsyncListScreen
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowLayout
import dev.healthlog.android.designsystem.HLRowValue
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextLink
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.environment.EnvironmentFetchFailureDTO
import dev.healthlog.android.models.environment.EnvironmentOverviewDTO
import dev.healthlog.android.repositories.MovementRepository
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.DayWeatherStore
import dev.healthlog.android.stores.EnvironmentStore
import dev.healthlog.android.stores.MovementStore
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.stores.openSettings
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

object EnvironmentScreen {
    /** That the server keeps failing to get its weather, and since when. */
    fun fetchFailureText(failure: EnvironmentFetchFailureDTO): String {
        val at = failure.lastFailedAt?.let { HLDateFormat.dateTime(it) } ?: ""
        return if (failure.failures > 1) localized("environment.fetchFailed.many %lld %@", failure.failures, at) else localized("environment.fetchFailed.one %@", at)
    }

    /** A plain day is that day everywhere, a moment the day it has here. */
    fun displayDate(raw: String): String? {
        if (raw.isEmpty()) return null
        return (dayKeyDate(raw) ?: iso8601WithFractional(raw))?.let { HLDateFormat.date(it) } ?: raw
    }

    fun dateRange(start: String, end: String): String = HLNumberFormat.range(displayDate(start) ?: start, displayDate(end) ?: end)

    /** The day a key names, at its midnight in [timeZone]. */
    fun dayKeyDate(raw: String, timeZone: ZoneId = HLClock.zone()): Instant? =
        tryOrNull { LocalDate.parse(raw.take(10)) }?.atStartOfDay(timeZone)?.toInstant()
}

/** Home, days of weather and trips, and where the days went. The credit for the weather stands there in every state. */
@Composable
fun EnvironmentScreen(container: AppContainer, onBack: () -> Unit) {
    val store = container.environmentStore
    val movement = rememberPageStore("movement") { MovementStore(MovementRepository(container.api)) }
    // The weather of a day while "Out and about" has no day of its own.
    val dayWeather = rememberPageStore("dayWeather") { DayWeatherStore(MovementRepository(container.api)) }
    val loadDayWeather: suspend () -> Unit = { dayWeather.follow(movement.phase, store.context) }
    val reload: suspend () -> Unit = {
        store.load()
        // With the module off the places are not asked for at all.
        if (!store.isDisabled) {
            movement.load()
            loadDayWeather()
        }
    }
    LaunchedEffect(Unit) { reload() }
    HLNavigationPage(onBack, title = localizedString("environment.list.title")) {
        HLAsyncListScreen(phase = phase(store, reload), refresh = reload, empty = {}) {
            if (store.isDisabled) {
                FeatureDisabledCard(variant = FeatureDisabledCard.Variant.hero, reason = container.moduleGate.offReason(ModuleKey.environment))
            } else {
                if (store.hasContent) {
                    HomeSection(store)
                    CoverageSection(store)
                    TravelSection(store)
                } else {
                    HLEmptyState("cloud.sun", localizedString("environment.empty.title"), message = localizedString("environment.empty.subtitle"))
                }
                EnvironmentMovementSection(movement, connect = { container.appRouter.openSettings(SettingsRoute.integrations) }, afterRetry = loadDayWeather)
                EnvironmentWeatherSection(dayWeather)
            }
            // Under an empty state in the middle the credit stands in the middle too.
            EnvironmentAttributionView(store.attribution, Modifier.testTag("environment.attribution"), centered = !store.hasContent)
        }
    }
}

/** Off and empty count as loaded, because the credit stands on both. */
private fun phase(store: EnvironmentStore, reload: suspend () -> Unit): HLAsyncListPhase = when {
    store.isDisabled -> HLLoadPhase.Loaded
    !store.hasLoaded -> HLLoadPhase.Loading
    store.lastError != null && !store.hasContent -> HLLoadPhase.Error(reload)
    else -> HLLoadPhase.Loaded
}

@Composable
private fun HomeSection(store: EnvironmentStore) {
    val home = store.home?.takeIf { store.hasHome } ?: return
    Section(header = { HLSectionHeader(localizedString("environment.home.section")) }) {
        HLRow(
            home.label ?: localizedString("environment.home.unnamed"),
            Modifier.semantics(mergeDescendants = true) {}.testTag("environment.home"),
            detail = home.since?.let(EnvironmentScreen::displayDate)?.let { localizedString("environment.home.since %@", it) },
        )
    }
}

@Composable
private fun CoverageSection(store: EnvironmentStore) = Section(
    header = { HLSectionHeader(localizedString("environment.coverage.section")) },
    footer = store.lastFetchFailure?.let { failure -> { Text(EnvironmentScreen.fetchFailureText(failure), Modifier.testTag("environment.coverage.fetchFailed")) } },
) {
    val latest = store.context.latestDate?.let(EnvironmentScreen::displayDate)
    HLRowLayout(
        title = localizedString("environment.coverage.days %lld", store.context.days),
        modifier = Modifier.semantics(mergeDescendants = true) {}.testTag("environment.coverage.days"),
        // A date, not a reading.
        trailing = latest?.let { { HLRowValue(it, emphasis = HLRowValue.Emphasis.setting) } },
    )
}

@Composable
private fun TravelSection(store: EnvironmentStore) {
    if (store.travel.isEmpty()) return
    Section(header = { HLSectionHeader(localizedString("environment.travel.section")) }) {
        for (trip in store.travel) {
            key(trip.id) {
                HLRow(
                    trip.label.ifEmpty { localizedString("environment.home.unnamed") }, Modifier.semantics(mergeDescendants = true) {},
                    detail = EnvironmentScreen.dateRange(trip.startDate, trip.endDate),
                )
            }
        }
    }
}

object EnvironmentAttributionView {
    /** The credit in the language of the app where the server sends its usual words. Anything else stays as it came. */
    fun credit(`for`: String): String = `for`.split("\n").filter { it.isNotEmpty() }.joinToString("\n") {
        if (it == EnvironmentOverviewDTO.defaultAttribution) localized("environment.attribution.credit") else it
    }
}

/** The credit to Open-Meteo and its licence. */
@Composable
fun EnvironmentAttributionView(attribution: String, modifier: Modifier = Modifier, centered: Boolean = false) = Column(
    modifier.fillMaxWidth().padding(top = HLSpace.xs),
    Arrangement.spacedBy(HLSpace.xxs),
    if (centered) Alignment.CenterHorizontally else Alignment.Start,
) {
    HLTextLink(EnvironmentAttributionView.credit(attribution), EnvironmentOverviewDTO.attributionURL, Modifier.testTag("environment.attribution.link"), Font.hlCaption)
    HLTextLink(localizedString("environment.attribution.license"), EnvironmentOverviewDTO.licenseURL, font = Font.hlCaption)
}
// inlined: homeSection, coverageSection, travelSection, movementSection, attributionSection, onAppear: the parts of the page
// inlined: HLAsyncListSkeletonRows: what HLAsyncListScreen shows while it loads
