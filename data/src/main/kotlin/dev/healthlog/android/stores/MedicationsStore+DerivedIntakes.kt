package dev.healthlog.android.stores

import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationRecurrenceEngine
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.models.countsAsActive
import dev.healthlog.android.models.excludingUntrackedMedications
import dev.healthlog.android.models.offersIntakeActions
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** `synth:<medication>|<time>`: a dose of the plan for which the server has no row yet. */
val MedicationIntake.Companion.synthesizedPlaceholderPrefix: String
    get() = "synth:"

val MedicationIntake.Companion.synthesizedPlaceholderSeparator: Char
    get() = '|'

val MedicationIntake.isSynthesizedPlaceholder: Boolean
    get() = id.startsWith(MedicationIntake.synthesizedPlaceholderPrefix)

fun MedicationIntake.Companion.synthesizedPlaceholderID(medicationId: String, scheduledAt: Instant): String =
    synthesizedPlaceholderPrefix + medicationId + synthesizedPlaceholderSeparator + iso8601(scheduledAt)

/** Today's doses: the rows of the server, and the planned ones it has no row for. */
val MedicationsStore.derivedTodayIntakes: List<MedicationIntake>
    get() {
        val calendar = Calendar(profileTimeZone)
        if (derivedIntakeSynthesisEnabledProvider()) {
            val now = HLClock.now()
            // An open dose of a day before is [openDosesOverMidnight]'s to name: that one knows when it is settled or over.
            return MedicationsStore.deriveTodayIntakes(listedIntakes, settlingNextDose(medications, now = now), now = now, calendar = calendar)
                .filter { !it.isSynthesizedPlaceholder || it.scheduledAt >= calendar.startOfDay(now) }
        }
        // The server lists them all.
        val startOfToday = calendar.startOfDay(HLClock.now())
        val endOfToday = calendar.dateByAddingDays(1, to = startOfToday)
        return MedicationsStore.excludingUntrackedMedications(listedIntakes, medications)
            .filter { it.scheduledAt >= startOfToday && it.scheduledAt < endOfToday }
            .sortedBy { it.scheduledAt }
    }

fun MedicationsStore.Companion.deriveTodayIntakes(
    serverIntakes: List<MedicationIntake>,
    medications: List<Medication>,
    now: Instant,
    calendar: Calendar,
): List<MedicationIntake> {
    val startOfToday = calendar.startOfDay(now)
    val endOfToday = calendar.dateByAddingDays(1, to = startOfToday)
    val serverToday = excludingUntrackedMedications(serverIntakes, medications)
        .filter { it.scheduledAt >= startOfToday && it.scheduledAt < endOfToday }
    val dedupWindow = 5.0 * 60
    val synthesised = mutableListOf<MedicationIntake>()
    for (medication in medications.filter { it.countsAsActive && it.offersIntakeActions }) {
        val context = MedicationRecurrenceEngine.Context(medication = medication, timeZone = calendar.timeZone, now = now)
        // Two entries of one plan can mean the same minute, which is one dose.
        val instantByMinute = mutableMapOf<Instant, Instant>()
        for (entry in medication.schedule.entries) {
            for (scheduledAt in synthesisableInstants(entry, context, startOfToday, endOfToday, now)) {
                instantByMinute.getOrPut(scheduledAt.truncatedTo(ChronoUnit.MINUTES)) { scheduledAt }
            }
        }
        for (scheduledAt in instantByMinute.values) {
            val alreadyHasServerRow = serverToday.any {
                it.medicationId == medication.id && abs(it.scheduledAt.timeIntervalSince(scheduledAt)) <= dedupWindow
            }
            if (alreadyHasServerRow) continue
            synthesised += MedicationIntake(
                id = MedicationIntake.synthesizedPlaceholderID(medication.id, scheduledAt),
                medicationId = medication.id,
                scheduledAt = scheduledAt,
                status = IntakeStatus.pending,
            )
        }
    }
    return (serverToday + synthesised).sortedWith(compareBy({ it.scheduledAt }, { it.isSynthesizedPlaceholder }))
}

/** A medication that is only on record has no doses. */
fun MedicationsStore.Companion.excludingUntrackedMedications(
    intakes: List<MedicationIntake>,
    medications: List<Medication>,
): List<MedicationIntake> = MedicationIntake.excludingUntrackedMedications(intakes, medications)

/** A tuple in Swift. */
data class SynthesizedPlaceholder(val medicationId: String, val scheduledAt: Instant)

fun MedicationsStore.Companion.parseSynthesizedPlaceholderID(id: String): SynthesizedPlaceholder? {
    if (!id.startsWith(MedicationIntake.synthesizedPlaceholderPrefix)) return null
    val body = id.removePrefix(MedicationIntake.synthesizedPlaceholderPrefix)
    val medicationId = body.substringBefore(MedicationIntake.synthesizedPlaceholderSeparator, missingDelimiterValue = "")
    if (medicationId.isEmpty()) return null
    val scheduledAt = iso8601WithFractional(body.substringAfter(MedicationIntake.synthesizedPlaceholderSeparator)) ?: return null
    return SynthesizedPlaceholder(medicationId, scheduledAt)
}

/** The doses of today one entry of a plan gives. */
private fun synthesisableInstants(
    entry: ScheduleEntry,
    context: MedicationRecurrenceEngine.Context,
    startOfToday: Instant,
    endOfToday: Instant,
    now: Instant,
): List<Instant> {
    val lastSecond = endOfToday.addingTimeInterval(-1.0)
    return when (entry.cadence) {
        is Cadence.AsNeeded -> emptyList()
        is Cadence.Rolling, is Cadence.OneShot -> {
            // The server's next dose first: the reminder goes by it as well.
            val serverNext = context.serverNextDueAt
            val candidates = if (serverNext != null) {
                listOf(serverNext)
            } else {
                MedicationRecurrenceEngine.occurrences(distantPast..lastSecond, entry, context).map { it.at }
            }
            candidates.filter { it < endOfToday && (it >= startOfToday || it <= now) }
        }
        is Cadence.Daily, is Cadence.Weekdays, is Cadence.EveryNWeeks, is Cadence.Monthly, is Cadence.EveryNMonths,
        is Cadence.Yearly, is Cadence.Legacy, is Cadence.Cyclic,
        -> MedicationRecurrenceEngine.occurrences(startOfToday..lastSecond, entry, context).map { it.at }
    }
}

/** Swift: `Date.distantPast`. */
private val distantPast: Instant = Instant.parse("0001-01-01T00:00:00Z")

/** Not archived and not ended, in the saved order. */
val MedicationsStore.activeMedications: List<Medication>
    get() = listLayout.applied(to = medications.filter { it.countsAsActive }) { it.id }

/** Archived or ended, the last one first. */
val MedicationsStore.archivedMedications: List<Medication>
    get() = medications.filter { !it.countsAsActive }.sortedByDescending { it.archivedAt ?: distantPast }
