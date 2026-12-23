package dev.healthlog.android.screens.medications

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.ComplianceBand
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.designsystem.swiftUISmooth
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.stores.MedicationDetailStore
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.localized

// MARK: - Compliance KPI

object ComplianceKPISection {
    /** Only a number has a history behind it. */
    fun discloses(state: MedicationDetailStore.ComplianceKPIState): Boolean = state is MedicationDetailStore.ComplianceKPIState.Server

    /**
     * A record has no adherence, so no section. A medication without a plan
     * here keeps it and says so in one line.
     */
    fun hasContent(state: MedicationDetailStore.ComplianceKPIState): Boolean = state != MedicationDetailStore.ComplianceKPIState.NotTracked

    /** With the window the number covers, or the fixed 30 days of an older server. */
    fun headerTitle(state: MedicationDetailStore.ComplianceKPIState): String {
        val days = (state as? MedicationDetailStore.ComplianceKPIState.Server)?.adherence?.windowDays
        return if (days != null) localized("med.compliance.section.header.days %lld", days) else localized("med.compliance.section.header")
    }

    /** The missed doses the server counted in its window; "N of M taken" only from a server without that block. */
    fun caption(adherence: MedicationDetailStore.ServerAdherence): String? {
        val days = adherence.windowDays ?: return localized("med.compliance.caption.taken", adherence.taken, adherence.expected)
        val missed = adherence.missed ?: return null
        return if (missed == 0) localized("med.compliance.missed.none %lld", days) else localized("med.compliance.missed.some %lld %lld", days, missed)
    }
}

/**
 * How much of what was planned was taken, as the server counted it. The number
 * opens the history below it. Until the answer is there a dash stands in its
 * place, never a guess of this device.
 */
@Composable
fun ComplianceKPISection(
    state: MedicationDetailStore.ComplianceKPIState,
    modifier: Modifier = Modifier,
    /** Null: nothing to unfold. */
    isHistoryExpanded: Boolean? = null,
    onToggleHistory: (() -> Unit)? = null,
) {
    if (state == MedicationDetailStore.ComplianceKPIState.NotApplicable) {
        HLSectionHeader(localizedString("Compliance"), rank = HLSectionRank.area)
        HLCard(modifier = modifier.testTag("MedicationDetail.compliance.notApplicable")) { HLEmptyNote(localizedString("med.compliance.notApplicable")) }
        return
    }
    if (!ComplianceKPISection.hasContent(state)) return
    HLSectionHeader(ComplianceKPISection.headerTitle(state), modifier, HLSectionRank.area)
    HLCard {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
            if (onToggleHistory != null && ComplianceKPISection.discloses(state)) {
                val hint = localizedString("med.compliance.history_hint")
                Button(
                    onToggleHistory,
                    Modifier.semantics {
                        onClick(label = hint) {
                            onToggleHistory()
                            true
                        }
                    },
                    style = hlPressable(),
                ) { KpiRow(state, isHistoryExpanded) }
            } else {
                KpiRow(state, isExpanded = null)
            }
            // The band that colours the number is a convention of medicine, with its source.
            HLSourcesLink(MedicalSourceTopic.MedicationCompliance)
        }
    }
}

@Composable
private fun KpiRow(state: MedicationDetailStore.ComplianceKPIState, isExpanded: Boolean?) {
    val adherence = (state as? MedicationDetailStore.ComplianceKPIState.Server)?.adherence
    val caption = when (state) {
        MedicationDetailStore.ComplianceKPIState.Pending -> localizedString("med.compliance.loading")
        is MedicationDetailStore.ComplianceKPIState.Server -> ComplianceKPISection.caption(state.adherence)
        MedicationDetailStore.ComplianceKPIState.NotApplicable, MedicationDetailStore.ComplianceKPIState.NotTracked -> null
        MedicationDetailStore.ComplianceKPIState.Unavailable -> localizedString("med.compliance.unavailable")
    }
    val percent = if (adherence == null) "—" else HLNumberFormat.percent(adherence.rate)
    val spoken = when {
        adherence == null -> caption.orEmpty()
        adherence.windowDays != null -> listOfNotNull(percent, caption).joinToString(", ")
        else -> localizedString("med.compliance.a11y.taken", adherence.rate, adherence.taken, adherence.expected)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HLSpace.md)) {
        Column(Modifier.weight(1f).alignByBaseline(), verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
            Text(
                percent,
                HLTextRole.tileValue,
                Modifier.semantics { contentDescription = spoken },
                // The band of the number that is shown, so number and colour never disagree.
                status = if (adherence == null) HLText.tertiary else ComplianceBand.band(forPercent = adherence.rate).color,
            )
            if (caption != null) Text(caption, font = HLTextRole.rowSubtitle.font.monospacedDigit(), foregroundStyle = HLTextRole.rowSubtitle.color)
        }
        if (isExpanded != null) {
            Image(
                if (isExpanded) "chevron.up" else "chevron.down",
                Modifier.alignByBaseline().clearAndSetSemantics {},
                Font.hlIcon(HLIconSize.sm),
                HLText.tertiary,
            )
        }
    }
}

// MARK: - Verlauf glyph track

object VerlaufGlyphTrack {
    /** Above this many days one row of circles would be a hairline; then it is a calendar of seven columns. */
    internal const val calendarThreshold = 21
    internal const val calendarColumns = 7

    /** What shows until it is unfolded. */
    const val collapsedDays = 7

    /** The last [collapsedDays], or all. The oldest stays first. */
    fun visibleGlyphs(glyphs: List<MedicationDetailStore.VerlaufGlyph>, isExpanded: Boolean): List<MedicationDetailStore.VerlaufGlyph> =
        if (isExpanded) glyphs else glyphs.takeLast(collapsedDays)

    /** The heading names what is shown: folded to seven days it does not say ninety. */
    fun headerKey(isExpanded: Boolean, canExpand: Boolean, isWeeklyCadence: Boolean): String =
        if (canExpand && !isExpanded && !isWeeklyCadence) "Last 7 days" else "med.verlauf.section.header"

    fun canExpand(glyphs: List<MedicationDetailStore.VerlaufGlyph>): Boolean = glyphs.size > collapsedDays

    /** Green, yellow and red as everywhere; a day without a dose stays quiet. */
    fun statusColor(`for`: MedicationDetailStore.VerlaufGlyph): Color = when (`for`) {
        MedicationDetailStore.VerlaufGlyph.onTime -> HLColor.statusOK
        MedicationDetailStore.VerlaufGlyph.late -> HLColor.statusWarn
        MedicationDetailStore.VerlaufGlyph.missed -> HLColor.statusBad
        MedicationDetailStore.VerlaufGlyph.noSchedule -> HLText.tertiary.opacity(0.4)
    }
}

/**
 * One circle a day: on time, late, missed. A plan by the week shows only the
 * days with a dose, or a few circles would drown between dashes.
 */
@Composable
fun VerlaufGlyphTrack(glyphs: List<MedicationDetailStore.VerlaufGlyph>, isWeeklyCadence: Boolean = false) {
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    val source = if (isWeeklyCadence) glyphs.filter { it != MedicationDetailStore.VerlaufGlyph.noSchedule } else glyphs
    val shown = VerlaufGlyphTrack.visibleGlyphs(source, isExpanded)
    val canExpand = VerlaufGlyphTrack.canExpand(source)
    val spoken = localizedString("med.verlauf.a11y", shown.size)
    HLSectionHeader(localizedString(VerlaufGlyphTrack.headerKey(isExpanded, canExpand, isWeeklyCadence)), rank = HLSectionRank.area)
    HLCard {
        // `withAnimation(.smooth(duration: 0.25))` around the change: the card grows, what is under it makes room.
        Column(
            Modifier.fillMaxWidth().animateContentSize(hlAnimation(swiftUISmooth(0.25))).semantics { contentDescription = spoken },
            verticalArrangement = Arrangement.spacedBy(HLSpace.md),
        ) {
            when {
                isWeeklyCadence -> {
                    Text(localizedString("med.history.dueCount %lld", shown.size), HLTextRole.footnote)
                    SingleRow(shown)
                }
                shown.size > VerlaufGlyphTrack.calendarThreshold -> CalendarGrid(shown)
                else -> SingleRow(shown)
            }
            Legend()
        }
    }
    if (canExpand) {
        HLLinkButton(
            localizedString(if (isExpanded) "med.verlauf.history.show_less" else "med.verlauf.history.show_more"),
            isExpanded = isExpanded,
        ) { isExpanded = !isExpanded }
    }
}

@Composable
private fun SingleRow(glyphs: List<MedicationDetailStore.VerlaufGlyph>) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        for (glyph in glyphs) GlyphDot(glyph, Modifier.weight(1f))
    }

/** A week in a row, the last row the most recent days. */
@Composable
private fun CalendarGrid(glyphs: List<MedicationDetailStore.VerlaufGlyph>) =
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        for (week in glyphs.chunked(VerlaufGlyphTrack.calendarColumns)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                for (glyph in week) GlyphDot(glyph, Modifier.weight(1f))
                repeat(VerlaufGlyphTrack.calendarColumns - week.size) { Box(Modifier.weight(1f)) }
            }
        }
    }

@Composable
private fun Legend() = Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(HLSpace.md)) {
    LegendEntry(HLColor.statusOK, localizedString("med.verlauf.legend.on_time"))
    LegendEntry(HLColor.statusWarn, localizedString("med.verlauf.legend.late"))
    LegendEntry(HLColor.statusBad, localizedString("med.verlauf.legend.missed"))
}

/** The shape tells the states apart as well, not only the colour. */
@Composable
private fun GlyphDot(glyph: MedicationDetailStore.VerlaufGlyph, modifier: Modifier) = Box(modifier.height(18.dp), contentAlignment = Alignment.Center) {
    Image(
        when (glyph) {
            MedicationDetailStore.VerlaufGlyph.onTime -> "circle.fill"
            MedicationDetailStore.VerlaufGlyph.late -> "circle.dashed"
            MedicationDetailStore.VerlaufGlyph.missed -> "xmark.circle.fill"
            MedicationDetailStore.VerlaufGlyph.noSchedule -> "minus"
        },
        font = Font.hlIcon(HLIconSize.sm, Font.Weight.regular),
        foregroundStyle = VerlaufGlyphTrack.statusColor(glyph),
    )
}

@Composable
private fun LegendEntry(color: Color, label: String) =
    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
        Image("circle.fill", font = Font.hlIcon(HLIconSize.xs, Font.Weight.regular), foregroundStyle = color)
        Text(label, HLTextRole.footnote)
    }
