package dev.healthlog.android.screens.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLHomeCardStack
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLRing
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSparkline
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.scaledMetric
import dev.healthlog.android.models.ComplianceDay
import dev.healthlog.android.models.ComplianceSnapshot
import dev.healthlog.android.models.DailyDigest
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.repositories.compliance
import dev.healthlog.android.services.MedicationServerResolvedSlots
import dev.healthlog.android.stores.MedicationTodayState
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.derivedTodayIntakes
import dev.healthlog.android.stores.doseStateAsOfLabel
import dev.healthlog.android.stores.isDoseStateUnconfirmed
import dev.healthlog.android.stores.openDosesOverMidnight
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.widgetshared.MedicationDosePhase
import java.time.Instant
import java.util.Locale

/**
 * How many doses of today are taken, with the next ones by their time, and the
 * course of the last two weeks. The ring renders the figures of the server; the
 * confirmed rows of the day stand in for them once they are here.
 */
@Composable
fun ComplianceRingCard(
    snapshot: ComplianceSnapshot,
    store: MedicationsStore,
    modifier: Modifier = Modifier,
    openToday: Int? = null,
    scheduledTodayAt: List<Instant>? = null,
    openDoses: List<Instant>? = null,
    now: Instant = HLClock.now(),
    onTap: (() -> Unit)? = null,
) {
    // Nothing planned, nothing taken, nothing behind it: no card.
    if (snapshot.scheduledToday == 0 && snapshot.takenToday == 0 && store.compliance.none { it.rate > 0 }) return
    val unconfirmed = store.isDoseStateUnconfirmed
    val asOf = store.doseStateAsOfLabel
    val ring = @Composable {
        HLRing(
            progress = if (unconfirmed) 0.0 else snapshot.ratio,
            side = scaledMetric(92.dp, relativeTo = Font.TextStyle.body).coerceAtMost(160.dp),
            value = if (snapshot.hasSchedule && !unconfirmed) "${snapshot.takenToday}/${snapshot.scheduledToday}" else "—",
            tint = HLText.primary,
            accessibilityLabel = snapshot.ringAccessibilityLabel,
        )
    }
    val text = @Composable { place: Modifier ->
        Column(place, verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
            if (snapshot.hasSchedule) {
                Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                    Text(if (unconfirmed) "—" else ComplianceRingCard.percentLabel(snapshot.ratio), HLTextRole.tileValue, Modifier.alignByBaseline())
                    Text(localizedString("today"), HLTextRole.valueUnit, Modifier.alignByBaseline())
                }
            } else {
                HLEmptyNote(localizedString("Nothing scheduled today"))
            }
            ComplianceRingCard.subtitle(snapshot, openToday, unconfirmed)?.let { subtitle ->
                val overdue = !unconfirmed && asOf == null &&
                    AnstehendeEinnahmenSheet.overdueCount(todayIntakes = store.derivedTodayIntakes, medications = store.medications, now = now, earlier = store.openDosesOverMidnight(now)) > 0
                Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                    Text(ComplianceRingCard.subtitleText(subtitle, overdue = overdue, asOf = asOf), HLTextRole.rowSubtitle, Modifier.testTag("dashboard.compliance.subtitle"))
                    if (overdue) HLBadge(localizedString("overdue"), tone = HLBadge.Tone.critical, form = HLBadge.Form.text)
                }
            }
            val next = ComplianceRingCard.shownNextDoses(openDoses, fallback = ComplianceRingCard.upcomingSlots(scheduledTodayAt, snapshot, now), unconfirmed = unconfirmed, now = now)
            ComplianceRingCard.nextDosesLine(next)?.let { Text(it, HLTextRole.rowSubtitle, Modifier.testTag("dashboard.compliance.nextDoses")) }
        }
    }
    val card = @Composable { at: Modifier ->
        HLCard(modifier = at) {
            HLHomeCardStack(localizedString("Medication compliance")) {
                if (LocalDynamicTypeSize.current.isAccessibilitySize) {
                    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                        ring()
                        text(Modifier.fillMaxWidth())
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(HLLayout.cardGap), verticalAlignment = Alignment.CenterVertically) {
                        ring()
                        text(Modifier.weight(1f))
                    }
                }
                val course = ComplianceRingCard.sparklineValues(store.compliance)
                // The ring and the line under it say it already.
                if (course.isNotEmpty()) HLSparkline(course, Modifier.fillMaxWidth().height(HLChartStyle.heightCompact).clearAndSetSemantics {})
            }
        }
    }
    if (onTap == null) return card(modifier)
    Button(
        onTap, modifier.testTag("dashboard.complianceRing.tap").tapHint(localizedString("dashboard.complianceRing.hint")),
        style = hlPressable(HLPressableButtonStyle.Hover.lift),
    ) { card(Modifier) }
}

object ComplianceRingCard {
    /** The planned times that still lie ahead, for a server without the state of each dose. */
    fun upcomingSlots(slots: List<Instant>?, snapshot: ComplianceSnapshot, now: Instant, limit: Int = 3): List<Instant> {
        if (slots == null || !snapshot.hasSchedule || snapshot.takenToday >= snapshot.scheduledToday) return emptyList()
        return slots.filter { it > now }.distinct().take(limit)
    }

    /** The open doses the server resolved, in the order they are due. Null where it resolves none. */
    fun openDoseSlots(todayIntakes: List<MedicationIntake>, enabled: Boolean = MedicationServerResolvedSlots.isAvailable()): List<Instant>? {
        if (!enabled) return null
        val resolved = todayIntakes.mapNotNull { intake ->
            val state = intake.doseState ?: return@mapNotNull null
            val phase = MedicationDosePhase.of(wire = state.state, takenLate = state.takenLate) ?: return@mapNotNull null
            val slot = state.slotInstant ?: intake.scheduledAt
            OpenDoseSlot(slot = slot, due = state.dueAt ?: slot, phase = phase)
        }
        if (resolved.isEmpty()) return null
        return resolved.filter { it.phase.isUpcomingOrDue }.sortedWith(compareBy({ it.due }, { it.slot })).map { it.slot }.distinct()
    }

    /** An unconfirmed state names only what lies ahead: an earlier dose may be taken by now. */
    fun shownNextDoses(openDoses: List<Instant>?, fallback: List<Instant>, unconfirmed: Boolean, now: Instant): List<Instant> {
        val slots = openDoses?.take(3) ?: fallback
        return if (unconfirmed) slots.filter { it > now } else slots
    }

    data class OpenDoseSlot(val slot: Instant, val due: Instant, val phase: MedicationDosePhase)

    fun nextDosesLine(slots: List<Instant>, time: (Instant) -> String = { HLTimeFormat.time(it, UserDefaults.standard) }): String? {
        if (slots.isEmpty()) return null
        val times = slots.joinToString(", ") { time(it) }
        return localized(if (slots.size == 1) "dashboard.compliance.nextDose %@" else "dashboard.compliance.nextDoses %@", times)
    }

    fun snapshot(summary: ComplianceSnapshot, state: MedicationTodayState): ComplianceSnapshot =
        (state as? MedicationTodayState.Confirmed)?.count?.takeIf { it.scheduled > 0 }?.snapshot ?: summary

    fun openToday(state: MedicationTodayState): Int? = (state as? MedicationTodayState.Confirmed)?.count?.takeIf { it.scheduled > 0 }?.open

    fun subtitle(snapshot: ComplianceSnapshot, openToday: Int? = null, unconfirmed: Boolean): String? {
        if (!snapshot.hasSchedule) return null
        if (unconfirmed) return localized("dashboard.compliance.dosesToday %lld", snapshot.scheduledToday)
        val open = openToday ?: (snapshot.scheduledToday - snapshot.takenToday)
        return if (open == 0) localized("All taken — nice.") else localized("%lld still open", open)
    }

    fun subtitleText(subtitle: String, overdue: Boolean, asOf: String?): String = when {
        asOf != null -> "$subtitle, $asOf"
        overdue -> "$subtitle,"
        else -> subtitle
    }

    fun isShown(tileVisible: Boolean, medicationsOn: Boolean, homeD: Boolean, heroNamesMedications: Boolean): Boolean =
        tileVisible && medicationsOn && TodayHomeD.showsComplianceCard(homeD = homeD) && !heroNamesMedications

    /** The hero counts the doses already. */
    fun heroNamesMedications(digest: DailyDigest?): Boolean {
        if (digest == null || digest.isEmptyDegrade) return false
        return TodayHeroFacts.facts(digest).any { it.kind == "medication" || it.kind == "medications" || it.moduleKey == "medications" }
    }

    fun percentLabel(ratio: Double, locale: Locale = Locale.getDefault()): String = HLNumberFormat.percent(ratio * 100, locale = locale)

    /** The last two weeks in percent, nothing without a single dose. */
    fun sparklineValues(compliance: List<ComplianceDay>): List<Double> =
        compliance.takeLast(14).sortedBy { it.date }.map { it.rate * 100 }.takeIf { days -> days.any { it > 0 } }.orEmpty()
}
// inlined: contentCard, ringSide, ring, textColumn, subtitleRow, overdueCount, isFullyEmpty, TappableComplianceModifier: inside the card
