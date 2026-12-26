package dev.healthlog.android.screens.personalrecords

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLAdaptiveGrid
import dev.healthlog.android.designsystem.HLAdaptiveSegmentedPicker
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.PersonalRecord
import dev.healthlog.android.models.ServerName
import dev.healthlog.android.models.TimeBucket
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.displayName
import dev.healthlog.android.stores.PersonalRecordsStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/**
 * The personal records: the strongest one large, the others in a grid by the
 * window they fall into, then the streaks, what they reached together, and the
 * usual ranges beside them.
 */
@Composable
fun PersonalRecordsScreen(
    store: PersonalRecordsStore,
    units: UnitPreferences,
    onBack: () -> Unit,
    /** A link that names a record: its window is chosen, the page goes there and marks it for a moment. */
    focusedRecordID: String? = null,
    openMetric: (MetricKind) -> Unit,
) {
    var shared: PersonalRecord? by remember { mutableStateOf(null) }
    var benchmark: BenchmarkSelection? by remember { mutableStateOf(null) }
    val focus = remember(focusedRecordID) { RecordFocus(focusedRecordID) }
    LaunchedEffect(store) { store.revalidateIfStale() }
    LaunchedEffect(store.enrichedRecords) {
        val buckets = PersonalRecordsScreen.availableBuckets(store.enrichedRecords)
        if (store.selectedBucket !in buckets) buckets.firstOrNull()?.let { store.selectedBucket = it }
        focus.apply(store)
    }
    val hero = store.heroRecord
    val actions = if (hero == null) {
        HLTabHeaderActions.none
    } else {
        HLTabHeaderActions(listOf(HLTabHeaderAction.button(HLTabHeaderAction.Role.share, HLTabHeaderAction.shareSymbol, localizedString("Share record"), "records.hero.share") { shared = hero }))
    }
    HLNavigationPage(onBack, title = localizedString("records.title"), actions = actions) {
        HlErrorBannerOverlay(store.error, retry = { Task { store.refresh() } }) {
            HlPullToRefresh({ store.refresh() }) {
                HLPage {
                    if (store.enrichedRecords.isEmpty() && !store.isLoading && store.error == null) {
                        HLEmptyState(
                            "rosette", localizedString("No personal records yet"), Modifier.testTag("personalRecords.empty"),
                            message = localizedString("Personal bests per metric unlock once you have enough data."),
                        )
                    } else {
                        Records(store, units, focus, openMetric, compare = { benchmark = it }) { shared = it }
                    }
                }
            }
        }
        shared?.let { RecordShareSheet(it, units) { shared = null } }
    }
    Sheet(benchmark, onDismiss = { benchmark = null }) { BenchmarkSourceSheet(it.record.kindLabel, it.record.kind ?: MetricKind.unknown, it.band) }
}

@Composable
private fun Records(
    store: PersonalRecordsStore, units: UnitPreferences, focus: RecordFocus, openMetric: (MetricKind) -> Unit, compare: (BenchmarkSelection) -> Unit, share: (PersonalRecord) -> Unit,
) {
    store.heroRecord?.let { HeroRecordCard(it, units, Modifier.focusRing(focus, it.id)) }
    val buckets = PersonalRecordsScreen.availableBuckets(store.enrichedRecords)
    if (buckets.size > 1) {
        HLAdaptiveSegmentedPicker(localizedString("Time range"), buckets, store.selectedBucket, { store.selectedBucket = it }, { localizedString(it.label) })
    }
    val visible = PersonalRecordsScreen.gridRecords(store.visibleRecords)
    if (visible.isNotEmpty()) {
        HLAdaptiveGrid(1.dp, PersonalRecordsScreen.gridColumns(LocalDynamicTypeSize.current), maximumTileWidth = null, spacing = HLSpace.md) {
            for (record in visible) key(record.id) { RecordCard(record, units, openMetric, Modifier.focusRing(focus, record.id), share) }
        }
    }
    val streaks = store.streakRecords
    if (streaks.isNotEmpty()) {
        HLSectionHeader(localizedString("records.streaks.header"), rank = HLSectionRank.area)
        StreakRail(streaks, share)
    }
    val milestones = Milestone.synthesise(store.enrichedRecords)
    if (milestones.isNotEmpty()) {
        HLSectionHeader(localizedString("records.milestones.header"), rank = HLSectionRank.area)
        MilestoneStrip(milestones)
    }
    val pairs = PersonalRecordsScreen.comparisonPairs(store.visibleRecords, units)
    if (pairs.isNotEmpty()) {
        HLSectionHeader(localizedString("records.comparison.header"), rank = HLSectionRank.area)
        for (pair in pairs) key(pair.record.id) { ComparisonBand(pair.record, pair.band) { compare(pair) } }
    }
}

object PersonalRecordsScreen {
    /** The window that shows a record: the chosen one if it does, else its narrowest. */
    fun bucket(showing: Set<TimeBucket>, current: TimeBucket): TimeBucket = if (current in showing) current else TimeBucket.narrowest(showing)

    /** One comparison for each measure. */
    fun comparisonPairs(records: List<PersonalRecord>, units: UnitPreferences): List<BenchmarkSelection> = records
        .filter { it.kind != null }
        .mapNotNull { record -> RecordBenchmarkBand(record.base, units)?.let { BenchmarkSelection(record, it) } }
        .distinctBy { it.record.kind }

    fun gridColumns(size: DynamicTypeSize): Int = if (size.isAccessibilitySize) 1 else 2

    /** The streaks have a row of their own. */
    fun gridRecords(records: List<PersonalRecord>): List<PersonalRecord> = records.filterNot(PersonalRecordsStore::isStreak)

    fun availableBuckets(records: List<PersonalRecord>): List<TimeBucket> {
        val grid = gridRecords(records)
        return TimeBucket.entries.filter { bucket -> grid.any { bucket in it.buckets } }
    }
}

/** A comparison, and the sheet it opens. */
data class BenchmarkSelection(val record: PersonalRecord, val band: RecordBenchmarkBand)

/** The record a link named. */
private class RecordFocus(private val recordID: String?) {
    val requester = BringIntoViewRequester()
    var highlightedRecordID: String? by mutableStateOf(null)
        private set
    private var isApplied = false

    suspend fun apply(store: PersonalRecordsStore) {
        val record = store.enrichedRecords.firstOrNull { it.id == recordID }
        if (isApplied || record == null) return
        isApplied = true
        store.selectedBucket = PersonalRecordsScreen.bucket(record.buckets, store.selectedBucket)
        highlightedRecordID = record.id
        // The grid of the chosen window has to stand before the page can go there.
        repeat(2) { withFrameNanos {} }
        try {
            requester.bringIntoView()
            delay(2.seconds)
        } finally {
            highlightedRecordID = null
        }
    }
}

@Composable
private fun Modifier.focusRing(focus: RecordFocus, recordID: String): Modifier {
    if (focus.highlightedRecordID != recordID) return this
    val ink = HLAccent.userBrandTint
    return bringIntoViewRequester(focus.requester).drawBehind {
        val gap = 3.dp.toPx()
        drawRoundRect(ink, Offset(-gap, -gap), Size(size.width + 2 * gap, size.height + 2 * gap), CornerRadius(HLRadius.card.toPx() + gap), Stroke(2.dp.toPx()))
    }
}

/** The names of the measures as the records of the server write them. */
object MetricTypeLocalisation {
    fun label(forType: String): String = dictionary[forType.uppercase()]?.let { localized(it) } ?: (ServerName.kind(forType) ?: MetricKind.unknown).displayName

    val knownTypes: List<String> get() = dictionary.keys.sorted()

    private val dictionary: Map<String, String> = mapOf(
        "WEIGHT" to "Weight",
        "BMI" to "BMI",
        "BODY_FAT" to "Body fat",
        "BLOOD_PRESSURE" to "Blood pressure",
        "BLOOD_PRESSURE_SYS" to "Blood pressure",
        "BP_SYSTOLIC" to "Blood pressure",
        "BP_DIASTOLIC" to "Blood pressure",
        "PULSE" to "Pulse",
        "RESTING_HR" to "Resting heart rate",
        "HRV" to "records.metric.hrv",
        "VO2_MAX" to "VO₂ max",
        "OXYGEN_SATURATION" to "Oxygen saturation",
        "BODY_TEMPERATURE" to "records.metric.bodyTemperature",
        "ACTIVITY_STEPS" to "Steps",
        "ACTIVE_ENERGY_BURNED" to "Active energy",
        "FLIGHTS_CLIMBED" to "Flights climbed",
        "WALKING_RUNNING_DISTANCE" to "records.metric.walkingRunningDistance",
        "WALKING_STEADINESS" to "records.metric.walkingSteadiness",
        "SLEEP_DURATION" to "Sleep",
        "SLEEP_ASLEEP" to "Sleep",
        "SLEEP_IN_BED" to "Sleep",
        "MOOD" to "Mood",
        "MOOD_SCORE" to "Mood",
        "MOOD_STABILITY" to "Mood",
        "BLOOD_GLUCOSE" to "Blood glucose",
        "BLOOD_GLUCOSE_FASTING" to "Blood glucose",
        "BLOOD_GLUCOSE_POSTPRANDIAL" to "Blood glucose",
        "BLOOD_GLUCOSE_RANDOM" to "Blood glucose",
        "BLOOD_GLUCOSE_BEDTIME" to "Blood glucose",
        "MEDICATION_COMPLIANCE" to "records.metric.medicationCompliance",
        "AUDIO_EXPOSURE_ENV" to "records.metric.noiseExposure",
        "AUDIO_EXPOSURE_HEADPHONE" to "records.metric.noiseExposure",
        "AUDIO_EXPOSURE_EVENT" to "records.metric.noiseExposure",
        "TIME_IN_DAYLIGHT" to "Time in daylight",
    )
}

// omitted: celebrationRecord: nothing sets it on iOS; the app itself celebrates over every page
// inlined: rows: HLAdaptiveGrid lays the rows
// inlined: applyFocus, highlightedRecordID, didApplyFocus: RecordFocus
// inlined: Layout, navigationTitle, emptyTitle, emptySubtitle, bucketPickerLabel, streaksHeader, milestonesHeader, comparisonHeader, pageActions, content, recordsStack, comparisonSection, gridSection, bucketPicker, emptyState: in the page
// inlined: sheet 1 of 2, ErrorBanner, HLStateContainer: RecordShareSheet, HlErrorBannerOverlay and the empty state of the page
// inlined: CelebrationOverlay: over every page in the app
// inlined: HLLayout.pageMargin 0 of 2, HLSpace.md 1 of 3: the rails of StreakRail and MilestoneStrip, and the grid
