package dev.healthlog.android.screens.workouts

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLazyBlock
import dev.healthlog.android.designsystem.HLLazyPage
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLUnit
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.MenuContent
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.hlSection
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ActivityCalendarSummary
import dev.healthlog.android.models.HLUnitPreference
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.ServerMeasurementSource
import dev.healthlog.android.models.ServerName
import dev.healthlog.android.models.WorkoutListEntryDTO
import dev.healthlog.android.models.WorkoutsSummaryLayout
import dev.healthlog.android.models.measurementRowLabel
import dev.healthlog.android.models.toDomain
import dev.healthlog.android.stores.WorkoutsStore
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.observed
import dev.healthlog.android.util.rounded
import java.util.Locale

/** Every workout of the account, the newest first; the same session of two devices is one row. The next page of the server comes as the end comes into view. */
@Composable
fun WorkoutsScreen(store: WorkoutsStore, onBack: () -> Unit, openWorkout: (WorkoutListEntryDTO) -> Unit) {
    // Read by the page, so the filter and the summary come with the answer that names their keys.
    val featureKeys = ServerFeatureKeys.observed.value
    LaunchedEffect(featureKeys) { store.loadSummary() }
    LaunchedEffect(Unit) { store.revalidateIfStale() }
    val list = rememberLazyListState()
    HLNavigationPage(onBack, title = localizedString(WorkoutsScreen.Layout.navigationTitle), actions = pageActions(store)) {
        HlErrorBannerOverlay(store.error, retry = { Task { store.refresh() } }) {
            HlPullToRefresh(action = {
                store.refresh()
                store.loadSummary()
            }) {
                if (WorkoutsScreen.isEmpty(store)) HLPage { HlStateFreeArea { WorkoutsEmptyState(Modifier.testTag("workouts.empty")) } } else WorkoutsList(store, list, openWorkout)
            }
        }
    }
}

object WorkoutsScreen {
    object Layout {
        const val navigationTitle = "Workouts"
        const val emptyTitle = "No workouts yet"
        const val emptySubtitle = "Workouts appear here as soon as Apple Watch or Withings reports one."
    }

    /** Under a filter an empty answer is "no matches", and before the first answer nothing is known. */
    fun isEmpty(store: WorkoutsStore): Boolean =
        store.workouts.isEmpty() && !store.isLoading && store.error == null && store.currentSportType == null && store.meta != null
}

@Composable
internal fun WorkoutsEmptyState(modifier: Modifier = Modifier, actions: (@Composable () -> Unit)? = null) = HLEmptyState(
    icon = "figure.run",
    title = localizedString(WorkoutsScreen.Layout.emptyTitle),
    modifier = modifier,
    message = localizedString(WorkoutsScreen.Layout.emptySubtitle),
    actions = actions,
)

@Composable
private fun WorkoutsList(store: WorkoutsStore, list: LazyListState, openWorkout: (WorkoutListEntryDTO) -> Unit) {
    // A lazy list holds on to the row it shows first. What comes in above it would stay out of sight, and the list would open at its end.
    DisposableEffect(store.shownSummary != null, store.workouts.firstOrNull()?.id) {
        if (!list.canScrollBackward) list.requestScrollToItem(0)
        onDispose {}
    }
    HLLazyPage(state = list) { workouts(store, openWorkout) }
}

private fun LazyListScope.workouts(store: WorkoutsStore, openWorkout: (WorkoutListEntryDTO) -> Unit) {
    val summary = store.shownSummary
    if (summary != null) {
        hlSection(listOf(summary), key = { "summary" }, headerKey = "summary.header", header = { HLSectionHeader(localizedString("This month")) }) {
            WorkoutsSummarySection(it.measure, it.figure)
        }
    }
    if (store.workouts.isNotEmpty()) {
        hlSection(store.workouts, key = { it.id }, headerKey = "count", header = if (store.meta == null) null else { { CountHeader(store) } }) { workout ->
            HLRowButton({ openWorkout(workout) }, Modifier.testTag("workouts.row.${workout.id}")) { WorkoutRow(workout) }
        }
    } else if (!store.isLoading && store.currentSportType != null) {
        if (summary != null) item(key = "gap") { Spacer(Modifier.height(HLLayout.cardGap)) }
        hlSection(listOf("noMatches"), key = { it }) { NoMatchesRow(store) }
    }
    // Made only once it comes into view: that asks for the next page. The offset asks again where a page left it in view.
    item(key = "paging") {
        HLLazyBlock {
            WorkoutsPagingFooter(store)
            LaunchedEffect(store.currentOffset) { store.loadNextPage() }
        }
    }
    item(key = "sync") { HLLazyBlock { HLSyncStatusFooter(screenLoading = store.isLoading) } }
}

@Composable
private fun CountHeader(store: WorkoutsStore) {
    val spoken = WorkoutsListSummary.headerAccessibilityLabel(store)
    HLSectionHeader(WorkoutsListSummary.headerText(store), Modifier.testTag("workouts.count").semantics { contentDescription = spoken })
}

/** A filter that matches nothing: one row that says so and lifts it. */
@Composable
private fun NoMatchesRow(store: WorkoutsStore) = HLRowButton({ Task { store.setSportType(null) } }, Modifier.testTag("workouts.filter.noMatches")) {
    HLRow(localizedString("No matches"), value = localizedString("workouts.filter.reset"))
}

/** The filter by sport and the setting of the page, each once the server lists its key. */
@Composable
private fun pageActions(store: WorkoutsStore): HLTabHeaderActions {
    val sports = store.sportFilterOptions
    val filter = if (sports.isEmpty()) {
        null
    } else {
        HLTabHeaderAction.filter(localizedString("workouts.filter.label"), "workouts.filter", isSelected = store.currentSportType != null) {
            Button(localized("workouts.filter.all"), isSelected = store.currentSportType == null) { Task { store.setSportType(null) } }
            for (sport in sports) {
                Button(WorkoutFormatter.sportTitle(sport.sportType), isSelected = store.currentSportType == sport.sportType) { Task { store.setSportType(sport.sportType) } }
            }
        }
    }
    val settings = if (store.summaryContractOpen) HLTabHeaderAction.settingsMenu(localizedString("workouts.settings.label"), "workouts.settings") { WorkoutsSettingsMenu(store) } else null
    return HLTabHeaderActions(*listOfNotNull(filter, settings).toTypedArray())
}

/** One workout on a stack. Two of the same workout are one page. */
class WorkoutRoute(val workout: WorkoutListEntryDTO) {
    override fun equals(other: Any?): Boolean = other is WorkoutRoute && other.workout.id == workout.id

    override fun hashCode(): Int = workout.id.hashCode()

    override fun toString(): String = "WorkoutRoute(${workout.id})"
}

// MARK: - Page settings

/** The summary on or off, what it counts, and where the workouts come from. Each choice counts on the web too. */
fun MenuContent.WorkoutsSettingsMenu(store: WorkoutsStore) {
    val layout = store.summaryLayout ?: WorkoutsSummaryLayout.default
    Button(localized("workouts.summary.toggle"), isSelected = layout.summary, identifier = "workouts.settings.summary") { Task { store.setSummaryShown(!layout.summary) } }
    if (layout.summary) {
        val measures = WorkoutsSettingsMenu.measures(store.monthSummary?.available)
        val shown = WorkoutsSettingsMenu.shownMeasure(layout, measures)
        Section(localized("workouts.summary.shows")) {
            for (measure in measures) {
                Button(WorkoutsSummaryText.choice(measure), isSelected = measure == shown, identifier = "workouts.settings.measure.${measure.rawValue}") {
                    Task { store.setSummaryMeasure(measure) }
                }
            }
        }
    }
    val sources = store.listSources.map(WorkoutsSourceName::name)
    if (sources.isNotEmpty()) Section(localized("workouts.sources")) { Button(LocaleFormats.current.list(sources, Locale.getDefault()), enabled = false) {} }
}

object WorkoutsSettingsMenu {
    /** Those the month has data for, all three before it is read. */
    fun measures(available: ActivityCalendarSummary.Available?): List<WorkoutsSummaryLayout.Measure> {
        val choices = WorkoutsSummaryLayout.Measure.choices
        return choices.filter { available?.has(it) ?: true }.ifEmpty { choices }
    }

    fun shownMeasure(layout: WorkoutsSummaryLayout, measures: List<WorkoutsSummaryLayout.Measure>): WorkoutsSummaryLayout.Measure =
        if (layout.measure in measures) layout.measure else measures.firstOrNull() ?: WorkoutsSummaryLayout.Measure.steps
}

/** A source of the list as the app names sources elsewhere. */
object WorkoutsSourceName {
    fun name(code: String): String {
        val source = ServerMeasurementSource.entries.firstOrNull { it.rawValue == code }?.takeIf { it != ServerMeasurementSource.unknown } ?: return code
        return source.toDomain().measurementRowLabel
    }
}

// MARK: - Row

/** The sport with its symbol, under it the day, the distance and the energy, and how long it took. */
@Composable
fun WorkoutRow(workout: WorkoutListEntryDTO, modifier: Modifier = Modifier) = HLRow(
    WorkoutFormatter.sportTitle(workout.sportType),
    modifier,
    detail = WorkoutFormatter.subtitle(workout).ifEmpty { null },
    value = WorkoutFormatter.duration(workout.durationSec),
    leading = { HLRowGlyph(WorkoutFormatter.sportSymbol(workout.sportType)) },
)

// MARK: - Formatter

object WorkoutFormatter {
    /** The sport in the language of the person, whichever way a provider spells it. A word this app does not know stays readable; one with a number or an id in it is no name. */
    fun sportTitle(raw: String?): String {
        val normalised = normalise(raw)
        if (normalised.isEmpty() || normalised == "other" || normalised.startsWith("whoop_sport")) return localized("Workout")
        sportTitles[normalised]?.let { return localized(it) }
        if (normalised.any { it == ':' || it.isDigit() }) return localized("Workout")
        return if ('_' in normalised) ServerName.readable(normalised) else normalised.split(' ').joinToString(" ") { word -> word.replaceFirstChar { it.uppercase(Locale.ROOT) } }
    }

    fun sportSymbol(raw: String?): String = sportSymbols[normalise(raw)] ?: "figure.mixed.cardio"

    private val sportTitles = mapOf(
        "running" to "Running",
        "walking" to "Walking",
        "cycling" to "Cycling",
        "swimming" to "Swimming",
        "hiking" to "Hiking",
        "yoga" to "Yoga",
        "functionalstrengthtraining" to "Strength training",
        "traditionalstrengthtraining" to "Strength training",
        "highintensityintervaltraining" to "HIIT",
        "pilates" to "Pilates",
        "elliptical" to "Elliptical",
        "rowing" to "Rowing",
        "stairs" to "Stairs",
        "stairclimbing" to "Stairs",
        "dancing" to "Dancing",
        "mixedcardio" to "Cardio",
        "cardio" to "Cardio",
        // The words of the server.
        "strength" to "Strength training",
        "hiit" to "HIIT",
        "mindandbody" to "Mind & Body",
        "stairclimber" to "Stairs",
        "crosstraining" to "Cross-training",
        "dance" to "Dancing",
        "badminton" to "Badminton",
        "golf" to "Golf",
        "tennis" to "Tennis",
        "basketball" to "Basketball",
        "soccer" to "Soccer",
    )

    private val sportSymbols = mapOf(
        "running" to "figure.run",
        "walking" to "figure.walk",
        "cycling" to "figure.outdoor.cycle",
        "swimming" to "figure.pool.swim",
        "hiking" to "figure.hiking",
        "yoga" to "figure.yoga",
        "functionalstrengthtraining" to "figure.strengthtraining.traditional",
        "traditionalstrengthtraining" to "figure.strengthtraining.traditional",
        "highintensityintervaltraining" to "figure.mixed.cardio",
        "pilates" to "figure.pilates",
        "elliptical" to "figure.elliptical",
        "rowing" to "figure.rower",
        "stairs" to "figure.stairs",
        "stairclimbing" to "figure.stairs",
        "dancing" to "figure.dance",
        "strength" to "figure.strengthtraining.traditional",
        "hiit" to "figure.mixed.cardio",
        "mindandbody" to "figure.mind.and.body",
        "stairclimber" to "figure.stairs",
        "crosstraining" to "figure.cross.training",
        "dance" to "figure.dance",
        "golf" to "figure.golf",
        "tennis" to "figure.tennis",
        "basketball" to "figure.basketball",
        "soccer" to "figure.outdoor.soccer",
        "badminton" to "figure.badminton",
    )

    /** Day, distance and energy, as far as the workout has them. */
    fun subtitle(workout: WorkoutListEntryDTO, locale: Locale = Locale.getDefault(), system: HLUnitPreference = HLUnitPreference.current(UserDefaults.standard)): String = listOfNotNull(
        workout.startedAt?.let { HLDateFormat.dayMonth(it, locale = locale) },
        workout.distanceM?.takeIf { it > 0 }?.let { distanceLabel(it, locale, system) },
        workout.activeEnergyKcal?.takeIf { it > 0 }?.let { "${it.rounded().toInt()} kcal" },
    ).joinToString(", ")

    /** The length as a stopwatch shows it, "2:03" and "2:02:02". The setting for 12 and 24 hours does not touch it. */
    fun duration(seconds: Int?): String? {
        if (seconds == null || seconds <= 0) return null
        val hours = seconds / 3600
        val minutes = seconds % 3600 / 60
        val rest = "%02d".format(Locale.ROOT, seconds % 60)
        return if (hours > 0) "$hours:${"%02d".format(Locale.ROOT, minutes)}:$rest" else "$minutes:$rest"
    }

    /** In miles for an account in imperial units, else in metres below a kilometre. */
    fun distanceLabel(metres: Double, locale: Locale = Locale.getDefault(), system: HLUnitPreference = HLUnitPreference.current(UserDefaults.standard)): String {
        val reading = distanceReading(metres, system)
        val unit = reading.unit.symbol.orEmpty()
        if (reading.unit == HLUnit.Meters) return "${reading.value.toInt()} $unit"
        return "${HLNumberFormat.decimal(reading.value, fractionDigits = reading.fractionDigits.first, locale = locale)} $unit"
    }

    /** A distance as [HLStatCell] takes it. */
    data class DistanceReading(val value: Double, val unit: HLUnit, val fractionDigits: IntRange)

    fun distanceReading(metres: Double, system: HLUnitPreference = HLUnitPreference.current(UserDefaults.standard)): DistanceReading {
        if (system == HLUnitPreference.imperial) {
            val miles = metres / metresPerMile
            val digits = if (miles < 10) 2 else 1
            return DistanceReading(miles, HLUnit.Custom("mi"), digits..digits)
        }
        if (metres < 1000) return DistanceReading(metres.rounded(), HLUnit.Meters, 0..0)
        return DistanceReading(metres / 1000, HLUnit.Kilometers, 1..1)
    }

    private const val metresPerMile = 1609.344

    /** The units of the account decide, not the language of the phone. */
    internal fun usesImperialPace(system: HLUnitPreference): Boolean = system == HLUnitPreference.imperial

    /** "5:30 /km" or "8:51 /mi". Null without a pace that is one. */
    fun paceLabel(secondsPerKm: Double, system: HLUnitPreference = HLUnitPreference.current(UserDefaults.standard)): String? {
        if (secondsPerKm <= 0) return null
        val imperial = usesImperialPace(system)
        val total = (if (imperial) secondsPerKm * (metresPerMile / 1000) else secondsPerKm).rounded().toInt()
        return "${total / 60}:${"%02d".format(Locale.ROOT, total % 60)} ${if (imperial) "/mi" else "/km"}"
    }

    fun paceLabel(metres: Double, durationSec: Int, system: HLUnitPreference = HLUnitPreference.current(UserDefaults.standard)): String? =
        if (metres <= 0 || durationSec <= 0) null else paceLabel(secondsPerKm = durationSec / (metres / 1000), system = system)

    /** Without the prefix of HealthKit, in small letters. */
    private fun normalise(raw: String?): String = raw.orEmpty().removePrefix("HKWorkoutActivityType").lowercase(Locale.ROOT)
}

// omitted: selection, detailPane, workoutIDs, isSelected: the workout beside its list on a wide window; here it is a page of its own on every width
// omitted: refreshTick: HlPullToRefresh ticks when the sync has gone through
// omitted: SectionRootHeader: the heading of a page that is a tab of a side bar
// inlined: list, row, pageActions, sportSelection, emptyState: the functions above
// omitted: haptic, HLListDetail, hlHoldsPane, hlPaneRow, hlSectionRootTitle: the list beside its workout, and the page as a tab of a side bar
// inlined: ErrorBanner, hlRefresh, hlRowLink, WorkoutDetailView: HlErrorBannerOverlay, HlPullToRefresh, HLRowButton and `openWorkout`
