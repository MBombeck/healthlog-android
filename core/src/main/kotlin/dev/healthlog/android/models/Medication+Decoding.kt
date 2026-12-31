package dev.healthlog.android.models

import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.PlannedTime
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.splitOmittingEmpty
import dev.healthlog.android.util.swiftInt
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant

/** The medication the app works with: every schedule row kept, the course dates read as days. */
fun MedicationWireDTO.toDomain(): Medication {
    val isOneShot = oneShot ?: false
    // A medication kept as a record plans nothing, whatever its rows say.
    val tracked = trackIntake != false
    val entries = if (tracked) (schedules ?: emptyList()).map { ScheduleEntry.fromDTO(it, oneShot = isOneShot) } else emptyList()
    val schedule = if (entries.isEmpty()) MedicationSchedule(times = emptyList()) else MedicationSchedule(entries = entries)
    val recordedEntries = (recordedSchedules ?: emptyList()).map { ScheduleEntry.fromDTO(it, oneShot = isOneShot) }
    val recordedSchedule = if (tracked || recordedEntries.isEmpty()) null else MedicationSchedule(entries = recordedEntries)

    val medication = Medication(
        id = id,
        name = name,
        dose = dose,
        treatmentClass = treatmentClass,
        category = category,
        dosesPerUnit = dosesPerUnit,
        unitsPerDose = unitsPerDose,
        schedule = schedule,
        lastTakenAt = lastTakenAt,
        todayEventCount = todayEventCount,
        notificationsEnabled = notificationsEnabled ?: true,
        active = active ?: true,
        startsOn = MedicationWireDTO.parseCourseDate(startsOn),
        endsOn = MedicationWireDTO.parseCourseDate(endsOn),
        oneShot = isOneShot,
        asNeeded = asNeeded ?: false,
        trackIntake = trackIntake,
        recordedSchedule = recordedSchedule,
        deliveryForm = deliveryForm,
        createdAt = createdAt,
        nextDueAt = if (tracked) MedicationWireDTO.parseNextDueAt(nextDueAt) else null,
        nextDose = if (tracked) nextDose else SlotDoseAnswer.unsaid,
        nextDueOverdue = if (tracked) nextDueOverdue else null,
        liveActivityEnabled = liveActivityEnabled,
        criticalAlarmEnabled = criticalAlarmEnabled,
        trackInjectionSites = trackInjectionSites ?: false,
        allowedInjectionSites = (allowedInjectionSites ?: emptyList()).mapNotNull { InjectionSite.parseAllowedEntry(it) },
        externalSource = externalSource,
        externalId = externalId,
        pausedAt = pausedAt,
        // Null stays null and 0 stays 0, nothing is derived for a missing one.
        stockDosesRemaining = stockDosesRemaining,
        runwayDays = runwayDays,
        courseStatus = courseStatus,
        intakeActionable = intakeActionable,
    )
    return foldServerFields(into = medication)
}

private fun MedicationWireDTO.foldServerFields(into: Medication): Medication = into.copy(
    categoryLabel = categoryLabel,
    // One this app cannot name cannot be drawn either, so it is not offered.
    offeredInjectionSites = offeredInjectionSites?.mapNotNull { InjectionSite.parse(it) },
    // Doses recorded by themselves and an ended course remind nobody.
    remindersActive = if (autoMarkTaken == true || endedAt != null) false else remindersActive,
    endedAt = endedAt,
    canEndCourse = canEndCourse,
    canStartCourse = canStartCourse,
    autoMarkTakenSince = autoMarkTakenSince,
    related = related,
    ingredients = ingredients,
    hasIngredients = hasIngredients,
    autoMarkTaken = autoMarkTaken,
    courseCount = courseCount,
    previousCourseEndedOn = previousCourseEndedOn,
    reorderLeadDays = reorderLeadDays,
    lowStockTriggerDays = lowStockTriggerDays,
    minimumStockDoses = minimumStockDoses,
    belowMinimumStock = belowMinimumStock,
    note = MedicationWireDTO.displayNote(note),
)

/** Trimmed, null when nothing is left. */
internal fun MedicationWireDTO.Companion.displayNote(raw: String?): String? =
    raw?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }

/** A moment, not a day. Null for anything unreadable, the engine then finds the next dose itself. */
internal fun MedicationWireDTO.Companion.parseNextDueAt(raw: String?): Instant? = raw?.let { iso8601WithFractional(it) }?.let { PlannedTime.read(it) }

/**
 * A course date as midnight UTC, from `YYYY-MM-DD` or from a full timestamp.
 * One without a fraction keeps its moment, one with a fraction only its day:
 * that is what the two readers iOS tries in turn come to.
 */
internal fun MedicationWireDTO.Companion.parseCourseDate(raw: String?): Instant? {
    if (raw.isNullOrEmpty()) return null
    if ('.' !in raw && ',' !in raw) iso8601WithFractional(raw)?.let { return it }
    val parts = raw.take(10).splitOmittingEmpty('-')
    if (parts.size != 3) return null
    val year = parts[0].swiftInt() ?: return null
    val month = parts[1].swiftInt() ?: return null
    val day = parts[2].swiftInt() ?: return null
    return Calendar.utc.date(year = year, month = month, day = day)
}
