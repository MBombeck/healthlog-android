package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.stage
import dev.healthlog.android.models.ReadingTimeZone
import dev.healthlog.android.models.SleepNightDTO
import dev.healthlog.android.models.SleepNightOverlayGeometry
import dev.healthlog.android.models.SleepNightOverlayKind
import dev.healthlog.android.models.SleepNightOverlayLine
import dev.healthlog.android.models.SleepNightOverlays
import dev.healthlog.android.models.SleepSegment
import dev.healthlog.android.models.SleepSession
import dev.healthlog.android.models.SleepStage
import dev.healthlog.android.repositories.SleepNightRepository
import dev.healthlog.android.stores.SourcePriorityRow
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId

/** The rules of the page of a night. */
object SleepHypnogramScreen {
    sealed interface Content {
        data object Loading : Content
        data class Night(val session: SleepSession) : Content
        data object NapsOnly : Content
        data object Empty : Content
    }

    /** A night that is there stays on screen while another is read. */
    fun content(night: SleepNightDTO?, isLoading: Boolean): Content {
        val main = night?.main
        return when {
            isLoading && night == null -> Content.Loading
            main != null -> Content.Night(main)
            !night?.naps.isNullOrEmpty() -> Content.NapsOnly
            else -> Content.Empty
        }
    }

    fun anchorDayKey(night: SleepNightDTO): String? = (night.main ?: night.naps.firstOrNull())?.let { SleepNightRepository.utcDayKey(`for` = it.night) }

    val distributionStripHeight: Dp = 10.dp

    // MARK: - Timeline

    /** The night as it is drawn over time. Null when only its totals are known. */
    fun chartSession(session: SleepSession): SleepSession? {
        if (!session.reconstructed) {
            return session.takeIf { it.segments.isNotEmpty() && it.end > it.start && !SleepHypnogramLayout.isSummaryShaped(it.segments) }
        }
        val timeline = session.timeline ?: return null
        if (timeline.segments.isEmpty() || timeline.end <= timeline.start || SleepHypnogramLayout.isSummaryShaped(timeline.segments)) return null
        return session.copy(start = timeline.start, end = timeline.end, awakenings = timeline.awakenings, segments = timeline.segments, reconstructed = false, timeline = null)
    }

    fun drawsTimeline(session: SleepSession): Boolean = chartSession(session) != null

    /** Whose course is drawn, when the totals come from another device. */
    fun timelineSourceCaption(session: SleepSession): String? {
        if (!session.reconstructed || chartSession(session) == null) return null
        val source = session.timeline?.source?.takeIf { it.isNotEmpty() } ?: return null
        return localized("sleep.hypnogram.timelineSource %@", SourcePriorityRow.localizedLabel(forSource = source))
    }

    fun chartAccessibilityLabel(session: SleepSession): String = listOfNotNull(
        localized("sleep.hypnogram.a11y"),
        timelineSourceCaption(session),
        chartSession(session)?.awakenings?.let { localized("sleep.hypnogram.a11y.awakenings %lld", it) },
    ).joinToString(", ")

    fun legendSegments(session: SleepSession): List<SleepSegment> =
        session.segments + (if (session.reconstructed) chartSession(session)?.segments.orEmpty() else emptyList())

    // MARK: - Overlays

    fun overlayLines(overlays: SleepNightOverlays, shown: List<SleepNightOverlayKind>, over: SleepSession): List<SleepNightOverlayLine> = shown.mapNotNull { kind ->
        overlays.lines.firstOrNull { it.kind == kind }?.let {
            SleepNightOverlayGeometry.line(it, gridFrom = overlays.from, bucketMinutes = overlays.bucketMinutes, sessionStart = over.start, sessionEnd = over.end)
        }
    }

    /** Lines need a course to lie on. */
    fun drawableOverlays(night: SleepNightDTO?, session: SleepSession): SleepNightOverlays? =
        night?.overlays?.takeIf { drawsTimeline(session) && (it.lines.isNotEmpty() || it.nightValues.isNotEmpty()) }

    // MARK: - Zone

    /** A night is told in the zone it was slept in. */
    fun displayZone(session: SleepSession): ZoneId = ReadingTimeZone.zone(session.timeZone) ?: HLClock.zone()

    fun zoneNote(session: SleepSession, device: ZoneId = HLClock.zone()): String? =
        ReadingTimeZone.awayZone(session.timeZone, at = session.start, device = device)?.let { localized("sleep.hypnogram.zone %@", ReadingTimeZone.placeName(it)) }

    fun clock(date: Instant, zone: ZoneId, defaults: UserDefaults = UserDefaults.standard): String =
        HLTimeFormat.shortTime(date, locale = HLTimeFormat.current(defaults).formattingLocale, timeZone = zone)

    // MARK: - Lanes

    /** The stages that occur, the deepest last. */
    fun orderedStages(segments: List<SleepSegment>): List<SleepStage> = segments.map { it.stage }.distinct().sortedBy { it.depthRank }

    /** The lane of a stage from below: the deepest is the lowest, the time in bed lies on top. */
    fun lanePosition(stage: SleepStage, lanes: List<SleepStage>): Double = lanes.indexOf(stage).let { if (it < 0) 0.0 else (lanes.size - 1 - it).toDouble() }

    fun laneStage(index: Int, lanes: List<SleepStage>): SleepStage = lanes.getOrNull(lanes.size - 1 - index) ?: SleepStage.inBed

    @Composable
    fun color(stage: SleepStage): Color = when (stage) {
        SleepStage.awake -> HLColor.sleepStageAwake
        SleepStage.inBed -> HLColor.sleepStageInBed
        SleepStage.asleep -> HLColor.sleepStageAsleep
        SleepStage.rem -> HLColor.sleepStageREM
        SleepStage.core -> HLColor.sleepStageCore
        SleepStage.deep -> HLColor.sleepStageDeep
    }
}

// inlined: drawsTimeline, shownOverlays, toggleOverlay, chartSession, legendSegments, chartAccessibilityLabel: SleepHypnogramScreen.kt
// inlined: sleep_hypnogram_a11y, t_sleep_hypnogram_a11y_awakenings_5664: SleepHypnogramAX.kt
