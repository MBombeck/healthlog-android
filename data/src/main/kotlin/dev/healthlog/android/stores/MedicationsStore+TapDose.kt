package dev.healthlog.android.stores

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.MedicationDayKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.IntakeSlotAttribution
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationNextDose
import dev.healthlog.android.models.MedicationRecurrenceEngine
import dev.healthlog.android.models.MedicationSettledDose
import dev.healthlog.android.models.MedicationTapDose
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.models.ServerDoseState
import dev.healthlog.android.models.countsAsActive
import dev.healthlog.android.models.offersIntakeActions
import dev.healthlog.android.models.slotAt
import dev.healthlog.android.repositories.DoseTakeRule
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.widgetshared.ResolvedDose
import java.time.Instant
import kotlinx.serialization.serializer

// The dose of last evening or of days ago, which stands in no list of today, and which dose a
// tap means, see [MedicationTapDose].

/** What is known of the doses of the day before. */
internal data class DayBefore(
    val day: String,
    val rows: List<MedicationIntake> = emptyList(),
    /** The rows are the server's list of that day, not only single doses this device heard of. */
    val isList: Boolean = false,
    /** When the server was asked about a slot that is open, by [MedicationIntake.slotKey]. */
    val checkedAt: Map<String, Instant> = emptyMap(),
)

private class DaySpan(val key: String, val start: Instant, val end: Instant) {
    operator fun contains(instant: Instant): Boolean = instant >= start && instant < end
}

private fun MedicationsStore.dayBeforeSpan(now: Instant): DaySpan {
    val calendar = Calendar(profileTimeZone)
    val end = calendar.startOfDay(now)
    val start = calendar.dateByAddingDays(-1, to = end)
    return DaySpan(MedicationDayKey.string(start, profileTimeZone), start, end)
}

private val MedicationIntake.slotKey: String
    get() = MedicationIntake.synthesizedPlaceholderID(medicationId, slotAt)

internal val MedicationIntake.isSettled: Boolean
    get() = status == IntakeStatus.taken || status == IntakeStatus.skipped

internal fun MedicationIntake.isOn(dose: ResolvedDose): Boolean = isDose(of = dose.medicationId, at = dose.slotAt)

/** The row under the id that names its slot: a mark by it books that slot and no other. Until when it can be taken stays the server's word. */
private fun MedicationIntake.asOpen(): MedicationIntake = MedicationIntake(
    id = slotKey, medicationId = medicationId, scheduledAt = slotAt, status = IntakeStatus.pending,
    doseState = doseState?.missedAfter?.let { ServerDoseState(state = "due", slotInstant = slotAt, missedAfter = it) },
)

/** The doses of the days before that are open and can still be taken: last evening's, and one that has been due for days. */
fun MedicationsStore.openDosesOverMidnight(now: Instant = HLClock.now()): List<MedicationIntake> =
    (dosesOpenForDays(now) + openDosesOfDayBefore(now)).distinctBy { it.id }.sortedBy { it.scheduledAt }

/**
 * A dose that comes every few days or weekly stays open for days, and no list of a day carries it then: the
 * medication names it with `nextDueAt`. How long it stays open the server says, by naming it until then. The
 * card's read of the same dose has the moment, for an answer that has grown old. Without it the answer holds
 * until the plan has had another dose.
 */
internal fun MedicationsStore.dosesOpenForDays(now: Instant): List<MedicationIntake> {
    val dayBefore = dayBeforeSpan(now)
    fun isMeant(slot: Instant, medication: Medication) = slot < dayBefore.start ||
        // One of yesterday that is open for hours only is known from yesterday's list and the plan.
        slot < dayBefore.end && medication.schedule.entries.all { MedicationTapDose.isSparse(it.cadence) || it.unreadRule != null }
    val named = medications.filter { medication -> medication.countsAsActive && medication.offersIntakeActions && medication.nextDueAt?.let { isMeant(it, medication) } == true }
    if (named.isEmpty()) return emptyList()
    return settlingNextDose(named, now = now).mapNotNull { medication ->
        val slot = medication.nextDueAt?.takeIf { isMeant(it, medication) } ?: return@mapNotNull null
        val said = complianceCardSnapshots[medication.id]?.currentDose?.takeIf { it.targetAt == slot }
        if (said?.missedAfter?.let { now >= it } ?: hasPlannedSince(medication, slot, now)) return@mapNotNull null
        val state = ServerDoseState(
            state = if (medication.hasOpenOverdueDose) "overdue" else "due",
            dueAt = said?.dueAt, overdueSince = said?.overdueSince, slotInstant = slot, missedAfter = said?.missedAfter,
        )
        val row = MedicationIntake(id = "", medicationId = medication.id, scheduledAt = slot, status = IntakeStatus.pending, doseState = state, slotDose = medication.nextDose)
        row.copy(id = row.slotKey)
    }
}

/** A rolling plan has no other dose before this one is answered, and of a rule the app reads only in part it knows none. */
private fun MedicationsStore.hasPlannedSince(medication: Medication, slot: Instant, now: Instant): Boolean {
    val context = MedicationRecurrenceEngine.Context(medication, profileTimeZone, now).copy(serverNextDueAt = null)
    return medication.schedule.entries.filter { it.cadence !is Cadence.Rolling && it.unreadRule == null }
        .any { MedicationRecurrenceEngine.occurrences(slot.plusSeconds(60)..now, it, context).isNotEmpty() }
}

private fun MedicationsStore.openDosesOfDayBefore(now: Instant): List<MedicationIntake> {
    val span = dayBeforeSpan(now)
    val isListOnHand = contract.todayListDay == span.key
    val held = dayBefore?.takeIf { it.day == span.key }
    val rows = if (isListOnHand) todayIntakes.filter { it.slotAt in span } else held?.rows.orEmpty()
    val reopened = resolvedDoseLedger.reopenings()
    val settled = knownDoses()
    val active = medications.filter { it.countsAsActive && it.offersIntakeActions }
    val planned = if ((isListOnHand || held?.isList == true) && !derivedIntakeSynthesisEnabledProvider()) {
        emptyList()
    } else {
        active.flatMap { plannedDoses(it, span, now) }.filter { dose -> rows.none { it.isDose(of = dose.medicationId, at = dose.slotAt) } }
    }
    val moved = settlingNextDose(active, now = now).associateBy { it.id }
    return (rows + planned).filter { row ->
        val medication = active.firstOrNull { it.id == row.medicationId } ?: return@filter false
        val isOpen = row.status == IntakeStatus.pending || row.status == IntakeStatus.snoozed || (row.isSettled && reopened.any { row.isOn(it) })
        // A dose that waits to be sent moved the plan on, whichever slot it stands on.
        val isLeftBehind = reopened.none { row.isOn(it) } && moved[row.medicationId]?.let { MedicationNextDose.isLeftBehind(row.slotAt, it) } == true
        isOpen && !isLeftBehind && settled.none { row.isOn(it) } &&
            // Before the list of today is there the old one still says what is done, and so does a mark of a moment ago.
            todayIntakes.none { it.isSettled && it.isDose(of = row.medicationId, at = row.slotAt) } &&
            now <= MedicationTapDose.takeableUntil(row, medication, profileTimeZone, now)
    }.map { it.asOpen() }.distinctBy { it.id }.sortedBy { it.scheduledAt }
}

private fun MedicationsStore.plannedDoses(
    medication: Medication,
    span: DaySpan,
    now: Instant,
    entries: List<ScheduleEntry> = medication.schedule.entries,
): List<MedicationIntake> {
    val context = MedicationRecurrenceEngine.Context(medication, profileTimeZone, now)
    return entries
        .flatMap { MedicationRecurrenceEngine.occurrences(span.start..span.end.minusSeconds(1), it, context) }
        .map { it.at }.distinct()
        // Its time had passed when the medication was added.
        .filter { at -> medication.createdAt?.let { at >= it } != false }
        .map { MedicationIntake(id = "", medicationId = medication.id, scheduledAt = it, status = IntakeStatus.pending).asOpen() }
}

/** The dose a tap without a time means. A page with many cards reads [earlier] once. */
fun MedicationsStore.tapDose(
    medication: Medication,
    now: Instant = HLClock.now(),
    earlier: List<MedicationIntake> = openDosesOverMidnight(now),
): MedicationTapDose {
    val today = derivedTodayIntakes
    val reopened = reopenedSlots(medication, now).map { at ->
        MedicationIntake(id = "", medicationId = medication.id, scheduledAt = at, status = IntakeStatus.pending).asOpen()
    }
    val rows = (earlier + reopened + dosesPastMidnight(medication, now)).filter { dose -> today.none { it.isDose(of = dose.medicationId, at = dose.slotAt) } } + today
    val takes = takes(medication.id)
    fun resolve(rows: List<MedicationIntake>) = MedicationTapDose.resolve(medication.id, rows, now, medication.createdAt, takes)
    return when (val meant = resolve(rows)) {
        MedicationTapDose.None -> resolve(listOfNotNull(nextDoseOnceTodayIsDone(medication, now)))
        else -> meant
    }
}

/** Whether "Taken" on a row that names its own dose opens the form first, by the rule of the card. */
fun MedicationsStore.asksBeforeTaking(dose: MedicationIntake, now: Instant = HLClock.now()): Boolean =
    MedicationTapDose.asks(dose.slotAt, takes(dose.medicationId) + derivedTodayIntakes.filter { it.medicationId == dose.medicationId }.mapNotNull { it.takenAt }, now)

private fun MedicationsStore.takes(medicationId: String): List<Instant> =
    (settledDoses() + dayBefore?.rows.orEmpty().mapNotNull { MedicationSettledDose.of(it) })
        .filter { it.medicationId == medicationId && it.wasTaken }.mapNotNull { it.takenAt }

/** Shortly before midnight the next dose is of tomorrow, and nearer than one of today that was forgotten. */
private fun MedicationsStore.dosesPastMidnight(medication: Medication, now: Instant): List<MedicationIntake> {
    val calendar = Calendar(profileTimeZone)
    val tomorrow = calendar.dateByAddingDays(1, to = calendar.startOfDay(now))
    val reach = now.addingTimeInterval(DoseTakeRule.dueLead)
    if (reach < tomorrow) return emptyList()
    // A rolling plan counts from the dose of today, so with that one open there is none of tomorrow.
    val entries = medication.schedule.entries.filter { it.cadence !is Cadence.Rolling }
    return plannedDoses(medication, DaySpan(MedicationDayKey.string(tomorrow, profileTimeZone), tomorrow, reach.plusSeconds(1)), now, entries)
        .filter { dose -> knownDoses().none { dose.isOn(it) } }
}

/**
 * With every dose of today taken or skipped the next one is of another day, and
 * the same rule holds for it. Booked for "now" it would be asked for again.
 */
private fun MedicationsStore.nextDoseOnceTodayIsDone(medication: Medication, now: Instant): MedicationIntake? {
    val isDone = hasListOfToday && listedIntakes.none { it.medicationId == medication.id && !it.isSettled }
    if (!isDone || !IntakeSlotAttribution.hasPlan(medication)) return null
    val next = settlingNextDose(listOf(medication), now = now).single().nextDueAt?.takeIf { it > now } ?: return null
    return MedicationIntake(id = "", medicationId = medication.id, scheduledAt = next, status = IntakeStatus.pending).asOpen()
        .takeIf { dose -> knownDoses().none { dose.isOn(it) } }
}

// MARK: - Keeping the day before

/**
 * Before the list of another day, or a newer one, takes the place of the rows
 * on hand: what they and the ledger say about the day before. A dose that still
 * waits to be sent stays the ledger's to tell, which gives it up when it is refused.
 */
internal fun MedicationsStore.keepDayBefore(now: Instant = HLClock.now()) {
    val span = dayBeforeSpan(now)
    val isListOnHand = contract.todayListDay == span.key
    val held = dayBefore?.takeIf { it.day == span.key }
    val (waiting, known) = knownDoses().filter { it.slotAt in span }.partition { it.isAwaitingUpload }
    val seen = todayIntakes.filter { it.slotAt in span && (isListOnHand || it.isSettled) }
        .map { row -> if (row.isSettled && waiting.any { row.isOn(it) }) row.asOpen() else row } +
        known.map {
            val status = if (it.wasTaken) IntakeStatus.taken else IntakeStatus.skipped
            MedicationIntake(id = "", medicationId = it.medicationId, scheduledAt = it.slotAt, takenAt = it.takenAt, status = status)
        }
    if (held == null && seen.isEmpty() && !isListOnHand) return
    val rows = seen.fold(held?.rows.orEmpty()) { kept, row ->
        val same = kept.firstOrNull { it.isDose(of = row.medicationId, at = row.slotAt) }
        if (same == null) kept + row else if (same.isSettled) kept else kept - same + row
    }
    dayBefore = (held ?: DayBefore(span.key)).copy(rows = rows, isList = isListOnHand || held?.isList == true)
}

/** The dose was taken back: its slot is open again. */
internal fun MedicationsStore.reopenDayBefore(medicationId: String, slotAt: Instant) {
    val held = dayBefore ?: return
    dayBefore = held.copy(rows = held.rows.map { if (it.isSettled && it.isDose(of = medicationId, at = slotAt)) it.asOpen() else it })
}

/** After a start past midnight the list of the day before is still on disk. */
internal suspend fun MedicationsStore.adoptDayBefore(swr: SWRCoordinator, now: Instant = HLClock.now()) {
    val key = dayBeforeSpan(now).key
    if (contract.todayListDay != null || dayBefore?.day == key) return
    val sessionLease = captureAuthenticatedSessionLease() ?: return
    val stored = swr.storedRow(CacheKey.MedicationsTodayIntakes(key), serializer<List<MedicationIntake>>())?.value ?: return
    if (!authenticatedEffectIsCurrent(sessionLease) || dayBefore?.day == key) return
    dayBefore = DayBefore(key, stored, isList = true)
}

/**
 * No list names last evening's dose any more, so a take on the web would never
 * be heard of. While it can be taken the server is asked, at most every two minutes.
 */
internal suspend fun MedicationsStore.recheckDayBefore(now: Instant = HLClock.now()) {
    val sessionLease = captureAuthenticatedSessionLease() ?: return
    val span = dayBeforeSpan(now)
    val held = dayBefore?.takeIf { it.day == span.key } ?: DayBefore(span.key)
    val due = openDosesOfDayBefore(now).filter { dose ->
        held.checkedAt[dose.id]?.let { now.timeIntervalSince(it) >= MedicationsStore.doseConfirmationWindow } != false
    }
    if (due.isEmpty()) return
    val generation = mutationGeneration
    var rows = held.rows
    val checked = held.checkedAt.toMutableMap()
    for ((medicationId, doses) in due.groupBy { it.medicationId }) {
        val answer = tryOrNull { repo.doseHistory(medicationID = medicationId, from = span.start, to = span.end.minusSeconds(1)) } ?: continue
        for (dose in doses) {
            checked[dose.id] = now
            val word = answer.rows.firstOrNull { it.kind == "slot" && dose.isDose(of = medicationId, at = it.at) } ?: continue
            val status = when (word.stateRaw?.lowercase()) {
                "taken" -> IntakeStatus.taken
                "skipped" -> IntakeStatus.skipped
                "missed" -> IntakeStatus.missed
                null -> word.intake?.let { if (it.skipped) IntakeStatus.skipped else if (it.takenAt != null) IntakeStatus.taken else null }
                else -> null
            } ?: continue
            rows = rows.filterNot { it.isDose(of = medicationId, at = dose.slotAt) } + dose.copy(status = status, takenAt = word.intake?.takenAt)
        }
    }
    // A mark, an undo or a sign-out meanwhile: the next load asks again.
    if (!authenticatedEffectIsCurrent(sessionLease) || mutationGeneration != generation) return
    dayBefore = (dayBefore?.takeIf { it.day == span.key } ?: held).copy(rows = rows, checkedAt = checked)
}
