package dev.healthlog.android.stores

import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.DashboardSummary
import dev.healthlog.android.models.DashboardWidgetLayout
import dev.healthlog.android.models.EmptyReason
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricSeriesProjection
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.PulseMeasureRule
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.models.availabilitySummaryKey
import dev.healthlog.android.models.derive
import dev.healthlog.android.models.isCumulative
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.dailyValues
import dev.healthlog.android.repositories.deriveState
import dev.healthlog.android.repositories.recentAll
import dev.healthlog.android.repositories.tileFallbackReadings
import dev.healthlog.android.screens.dashboard.DashboardEmptyTilePolicy
import dev.healthlog.android.screens.dashboard.tiles.DashboardPulseTileSource
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** What the own series of one kind says, when the page of all kinds had nothing of it or too little. */
private class SeriesFallbackResult(val derived: MetricDataState, val measurements: List<Measurement>)

/** The page looks again at which tiles stay. */
internal fun DashboardStore.recomputePolicy() {
    policyTick += 1
}

/** Once the empty tiles may go. A second end within that moment changes nothing. */
internal fun DashboardStore.schedulePolicyTickAfterSettle(at: Instant, sessionLease: AuthenticatedSessionLease) {
    val existing = scheduledPolicyTickAt
    if (existing != null && at.timeIntervalSince(existing) < DashboardEmptyTilePolicy.loadingTimeoutSeconds) return
    scheduledPolicyTickAt = at
    policyTickTask?.cancel()
    policyTickTask = Task {
        delay(1.6.seconds)
        if (authenticatedEffectIsCurrent(sessionLease)) recomputePolicy()
    }
}

/** The end of a session waits for it. */
internal suspend fun DashboardStore.awaitAuthenticatedSessionQuiescence() {
    val task = policyTickTask
    policyTickTask = null
    task?.cancelAndJoin()
}

/** A place for every visible tile the summary left out. It shows once the readings of its kind are here. */
fun DashboardStore.synthesiseMissingTiles(layout: DashboardWidgetLayout) {
    // Kept also before there is a summary: the first one gets them on its way in.
    synthesisLayout = layout
    val current = summary ?: return
    val merged = merging(placeholdersFor = layout, into = current, keeping = current)
    if (merged != current) summary = merged
}

internal fun DashboardStore.withSynthesisedTiles(value: DashboardSummary): DashboardSummary {
    val synthesisLayout = synthesisLayout ?: return value
    return merging(placeholdersFor = synthesisLayout, into = value, keeping = summary)
}

/** A place [keeping] already has stays as it is, with the line it was given. */
internal fun DashboardStore.merging(placeholdersFor: DashboardWidgetLayout, into: DashboardSummary, keeping: DashboardSummary?): DashboardSummary {
    val existingKinds = into.metrics.map { it.kind }.toSet()
    val synthesised = DashboardPulseTileSource.tileRows(`in` = placeholdersFor).filter { it.kind !in existingKinds }.map { row ->
        val placeholder = placeholder(`for` = row.kind, order = row.order)
        keeping?.metrics?.firstOrNull { it.id == placeholder.id } ?: placeholder
    }
    return if (synthesised.isEmpty()) into else into.copy(metrics = into.metrics + synthesised)
}

/** Named like a tile of the server, without a value and without a line. */
internal fun DashboardStore.placeholder(`for`: MetricKind, order: Int): DashboardMetric {
    val names = tileNames(`for`)
    return DashboardMetric(
        id = "synth-${`for`.rawValue}-$order",
        kind = `for`,
        title = names.title,
        latestValue = null,
        secondaryValue = null,
        unit = names.unit,
        trend = TrendIndicator.unknown,
        sparkline = emptyList(),
        updatedAt = null,
    )
}

/** The person pulled the page down: every tile is looked at anew. */
fun DashboardStore.resetMetricStatesForRefresh() {
    metricStates = emptyMap()
    fanOutSettledAt = null
    scheduledPolicyTickAt = null
}

/**
 * What every kind has in the last [rangeDays] days. One page of all kinds is
 * read; a kind a frequent one pushed out of it is asked for by itself, on the
 * route its own page reads. Both are put together first and shown in one step.
 *
 * iOS 1.8.0 asks only for a kind the page has nothing of. Two nights left on a
 * page full of heart rates then pass for the line of a month.
 */
suspend fun DashboardStore.refreshMetricStates(
    kinds: List<MetricKind>,
    measurementsRepo: MeasurementsRepository,
    moodEntries: List<MoodEntry> = emptyList(),
    rangeDays: Int = 30,
    now: Instant = HLClock.now(),
) {
    val sessionLease = captureAuthenticatedSessionLease() ?: return
    val allSamples = try {
        measurementsRepo.recentAll(limit = tilePageLimit)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        if (!authenticatedEffectIsCurrent(sessionLease)) return
        HLLog.api.warning("Dashboard recentAll() failed")
        // The tiles keep what they have. The read is over all the same, or a tile without an answer would wait for ever.
        settleFanOut(now, sessionLease)
        return
    }
    if (!authenticatedEffectIsCurrent(sessionLease)) return
    val staging = mutableMapOf<MetricKind, MetricDataState>()
    val askedKinds = mutableListOf<MetricKind>()
    val kindsWithoutSeries = mutableListOf<MetricKind>()
    val endsEarly = pageEndsEarly(allSamples, cutoff = now.addingTimeInterval(-rangeDays * 86_400.0))
    for (kind in kinds) {
        if (kind == MetricKind.mood) {
            staging[kind] = DashboardStore.moodTileState(entries = moodEntries)
            continue
        }
        if (kind == MetricKind.bmi) {
            staging[kind] = DashboardStore.bmiTileState(card = summary?.metrics?.firstOrNull { it.kind == MetricKind.bmi }, now = now)
            continue
        }
        val state = MeasurementsRepository.deriveState(allSamples = allSamples, kind = kind, rangeDays = rangeDays, now = now)
        staging[kind] = state
        val isShort = state is MetricDataState.Empty || (endsEarly && drawsItsOwnLine(kind))
        if (isShort) (if (DashboardStore.kindSupportsSeries(kind) || DashboardStore.kindReadsOwnPage(kind)) askedKinds else kindsWithoutSeries) += kind
    }
    fanOutSeriesFallback(askedKinds, measurementsRepo, rangeDays, now, sessionLease, staging)
    readDaysTogether(kindsWithoutSeries, measurementsRepo, rangeDays, now, sessionLease, staging)
    if (!authenticatedEffectIsCurrent(sessionLease)) return
    commitStates(staging)
    // The BMI follows the summary, also where a tile that was ready would stay ready.
    syncBMITileStateWithSummary(now)
    for ((kind, state) in metricStates) {
        if (state is MetricDataState.Ready && (kind == MetricKind.mood || summaryHasEmptySparkline(`for` = kind))) hydrateSparkline(`for` = kind, from = state.samples)
    }
    settleFanOut(now, sessionLease)
}

/** The page is full before it reaches [cutoff]. Blood pressure is two rows on the wire and one here, so half the length can be a full page. */
private fun pageEndsEarly(page: List<Measurement>, cutoff: Instant): Boolean =
    page.size >= tilePageLimit / 2 && page.minOf { it.recordedAt } > cutoff

private const val tilePageLimit = 400

/** Only the first time: coming back to the page must not bring the hidden tiles back for a moment. */
private fun DashboardStore.settleFanOut(now: Instant, sessionLease: AuthenticatedSessionLease) {
    if (fanOutSettledAt != null) return
    fanOutSettledAt = now
    schedulePolicyTickAfterSettle(at = now, sessionLease = sessionLease)
}

/** In one step, and never from "has readings" back to "has none". */
internal fun DashboardStore.commitStates(staging: Map<MetricKind, MetricDataState>) {
    val next = metricStates.toMutableMap()
    for ((kind, candidate) in staging) {
        val current = next[kind] ?: MetricDataState.Unknown
        val accepted = DashboardStore.shouldAcceptTransition(from = current, to = candidate)
        if (accepted) next[kind] = candidate
        val verb = if (accepted) "sticky-commit" else "sticky-reject"
        HLLog.ui.debug("Dashboard $verb ${kind.rawValue}: ${DashboardStore.stateTag(current)} to ${DashboardStore.stateTag(candidate)}")
    }
    metricStates = next
}

internal fun DashboardStore.Companion.shouldAcceptTransition(from: MetricDataState, to: MetricDataState): Boolean = when (from) {
    is MetricDataState.Unknown, is MetricDataState.Loading -> true
    is MetricDataState.Ready -> to is MetricDataState.Ready
    // "The last one was twelve days ago" says more than "nothing".
    is MetricDataState.Empty -> from.reason !is EmptyReason.OutsideRange || to is MetricDataState.Ready ||
        (to as? MetricDataState.Empty)?.reason is EmptyReason.OutsideRange
}

/** One point draws no line. */
internal fun DashboardStore.summaryHasEmptySparkline(`for`: MetricKind): Boolean {
    val metric = summary?.metrics?.firstOrNull { it.kind == `for` } ?: return false
    return metric.sparkline.size < 2
}

/** The server sent no line for it. A place this app made never has one of the server, whatever was drawn into it since. */
private fun DashboardStore.drawsItsOwnLine(kind: MetricKind): Boolean =
    summaryHasEmptySparkline(`for` = kind) || summary?.metrics?.firstOrNull { it.kind == kind }?.let(DashboardEmptyTilePolicy::isSynthPlaceholder) == true

/** Four at a time. What they say is written down in the order of [kinds]. */
internal suspend fun DashboardStore.fanOutSeriesFallback(
    kinds: List<MetricKind>,
    measurementsRepo: MeasurementsRepository,
    rangeDays: Int,
    now: Instant,
    sessionLease: AuthenticatedSessionLease,
    staging: MutableMap<MetricKind, MetricDataState>,
) {
    if (kinds.isEmpty()) return
    val permits = Semaphore(DashboardStore.seriesFallbackConcurrency)
    val results = coroutineScope {
        kinds.map { kind -> async { permits.withPermit { deriveSeriesFallback(kind, measurementsRepo, rangeDays, now) } } }.awaitAll()
    }
    if (!authenticatedEffectIsCurrent(sessionLease)) return
    for ((kind, result) in kinds.zip(results)) {
        val onPage = staging[kind]
        if (onPage is MetricDataState.Ready) {
            // The value stays the newest reading. Without an answer there is no line: the readings of the page are too few for one.
            val window = (result?.derived as? MetricDataState.Ready)?.samples
            // The figure of a day is added up from the rows of the page.
            if (!kind.isCumulative) staging[kind] = onPage.copy(samples = window ?: listOf(onPage.latest))
            if (window != null) hydrateSparkline(`for` = kind, from = window)
            continue
        }
        val derived = result?.derived ?: continue
        if (derived is MetricDataState.Ready) {
            HLLog.api.notice("Dashboard tile state synthesized from series fallback for ${kind.rawValue}")
            staging[kind] = derived
        } else if (derived is MetricDataState.Empty && derived.reason is EmptyReason.OutsideRange) {
            staging[kind] = derived
            // Older readings still draw a line.
            if (summaryHasEmptySparkline(`for` = kind)) hydrateSparkline(`for` = kind, from = result.measurements)
        }
    }
}

/**
 * The kinds the series route does not know, all in one request: a request for
 * each tile would be a dozen on every look at the page. The server answers with
 * days. A day of several readings is their mean, which makes a point of a line
 * but no reading, so it never becomes the value of a tile.
 */
private suspend fun DashboardStore.readDaysTogether(
    kinds: List<MetricKind>,
    measurementsRepo: MeasurementsRepository,
    rangeDays: Int,
    now: Instant,
    sessionLease: AuthenticatedSessionLease,
    staging: MutableMap<MetricKind, MetricDataState>,
) {
    val types = kinds.mapNotNull { kind -> kind.availabilitySummaryKey?.let { kind to it } }.toMap()
    if (types.isEmpty()) return
    val days = tryOrNull { measurementsRepo.dailyValues(types.values.toList(), from = now.addingTimeInterval(-rangeDays * 86_400.0), to = now) }
    if (days == null) HLLog.api.warning("Dashboard days of kinds without a series failed")
    if (!authenticatedEffectIsCurrent(sessionLease)) return
    for ((kind, type) in types) {
        val line = days?.get(type).orEmpty().sortedByDescending { it.day }
        val samples = line.map { Measurement(id = "day-$type-${it.day}", kind = kind, recordedAt = it.day, value = MeasurementValue.Scalar(it.mean), source = MeasurementSource.manual) }
        val onPage = staging[kind]
        when {
            onPage is MetricDataState.Ready -> staging[kind] = onPage.copy(samples = samples.ifEmpty { listOf(onPage.latest) })
            line.firstOrNull()?.count == 1 -> staging[kind] = MetricDataState.derive(allSamples = samples, inRange = samples, sourceFilterApplied = false)
            else -> continue
        }
        if (samples.isNotEmpty()) hydrateSparkline(`for` = kind, from = samples)
    }
}

internal val DashboardStore.Companion.seriesFallbackConcurrency: Int
    get() = 4

/** Null when it failed or there is nothing: then the page of all kinds has the last word. */
private suspend fun deriveSeriesFallback(kind: MetricKind, measurementsRepo: MeasurementsRepository, rangeDays: Int, now: Instant): SeriesFallbackResult? {
    val measurements = tryOrNull { measurementsRepo.tileFallbackReadings(kind = kind, days = rangeDays) }
    if (measurements == null) HLLog.api.warning("Dashboard series fallback failed for ${kind.rawValue}")
    if (measurements.isNullOrEmpty()) return null
    val cutoff = now.addingTimeInterval(-rangeDays * 86_400.0)
    val derived = MetricDataState.derive(
        allSamples = measurements,
        inRange = measurements.filter { it.recordedAt >= cutoff },
        sourceFilterApplied = false,
    )
    return SeriesFallbackResult(derived, measurements)
}

/** Draws the line of a tile from readings, the oldest first. A pulse tile that carries the resting heart rate never takes the raw pulse. */
internal fun DashboardStore.hydrateSparkline(`for`: MetricKind, from: List<Measurement>) {
    val current = summary ?: return
    if (from.isEmpty()) return
    val values = MetricSeriesProjection.project(from, kind = `for`)
    val mine = { metric: DashboardMetric -> metric.kind == `for` && PulseMeasureRule.shownKind(of = metric) == `for` }
    if (current.metrics.none(mine)) return
    summary = current.copy(metrics = current.metrics.map { if (mine(it)) it.copy(sparkline = values) else it })
}

/** RMSSD has no series of its own, and one value a night is lost among the heart rates of a watch. */
internal fun DashboardStore.Companion.kindReadsOwnPage(kind: MetricKind): Boolean = kind == MetricKind.hrvRMSSD

/** The kinds the series route of the server knows, the same as for the page of a kind. */
internal fun DashboardStore.Companion.kindSupportsSeries(kind: MetricKind): Boolean = ChartDetailStore.kindSupportsSeries(kind)

// omitted: recomputePolicyForTesting: tests call recomputePolicy
