package dev.healthlog.android.screens.records

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.models.records.AllergyCategory
import dev.healthlog.android.models.records.AllergyDTO
import dev.healthlog.android.models.records.AllergySeverity
import dev.healthlog.android.models.records.AllergyStatus
import dev.healthlog.android.models.records.AllergyType
import dev.healthlog.android.models.records.FamilyHistoryEntryDTO
import dev.healthlog.android.models.records.FamilyRelationship
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.DateOnlyInput
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset

val AllergyCategory.localizedLabel: String
    get() = localized(
        when (this) {
            AllergyCategory.food -> "allergy.category.food"
            AllergyCategory.medication -> "allergy.category.medication"
            AllergyCategory.environment -> "allergy.category.environment"
            AllergyCategory.biologic -> "allergy.category.biologic"
            AllergyCategory.other -> "allergy.category.other"
        },
    )

val AllergyType.localizedLabel: String
    get() = localized(
        when (this) {
            AllergyType.allergy -> "allergy.type.allergy"
            AllergyType.intolerance -> "allergy.type.intolerance"
        },
    )

val AllergySeverity.localizedLabel: String
    get() = localized(
        when (this) {
            AllergySeverity.mild -> "allergy.severity.mild"
            AllergySeverity.moderate -> "allergy.severity.moderate"
            AllergySeverity.severe -> "allergy.severity.severe"
            AllergySeverity.unknown -> "allergy.severity.unknown"
        },
    )

val AllergyStatus.localizedLabel: String
    get() = localized(
        when (this) {
            AllergyStatus.active -> "allergy.status.active"
            AllergyStatus.inactive -> "allergy.status.inactive"
            AllergyStatus.resolved -> "allergy.status.resolved"
            AllergyStatus.unknown -> "allergy.status.unknown"
        },
    )

val FamilyRelationship.localizedLabel: String
    get() = localized(
        when (this) {
            FamilyRelationship.mother -> "family.relationship.mother"
            FamilyRelationship.father -> "family.relationship.father"
            FamilyRelationship.sister -> "family.relationship.sister"
            FamilyRelationship.brother -> "family.relationship.brother"
            FamilyRelationship.daughter -> "family.relationship.daughter"
            FamilyRelationship.son -> "family.relationship.son"
            FamilyRelationship.grandmotherMaternal -> "family.relationship.grandmotherMaternal"
            FamilyRelationship.grandfatherMaternal -> "family.relationship.grandfatherMaternal"
            FamilyRelationship.grandmotherPaternal -> "family.relationship.grandmotherPaternal"
            FamilyRelationship.grandfatherPaternal -> "family.relationship.grandfatherPaternal"
            FamilyRelationship.aunt -> "family.relationship.aunt"
            FamilyRelationship.uncle -> "family.relationship.uncle"
            FamilyRelationship.cousin -> "family.relationship.cousin"
            FamilyRelationship.halfSibling -> "family.relationship.halfSibling"
            FamilyRelationship.other -> "family.relationship.other"
        },
    )

/** What the rows of both lists say: one line of side facts and at most one status. */
object RecordsRowContent {
    /** Type, category, severity. A grade this app does not know is left out. */
    fun allergyDetailParts(record: AllergyDTO): List<String?> = listOf(
        record.type.localizedLabel, record.category.localizedLabel, record.severity?.takeIf { it != AllergySeverity.unknown }?.localizedLabel,
    )

    /** Only what no longer applies says so. */
    fun allergyStatus(record: AllergyDTO): String? = if (record.status == AllergyStatus.active) null else record.status.localizedLabel

    fun familyDetailParts(record: FamilyHistoryEntryDTO): List<String?> =
        listOf(record.relationship.localizedLabel, record.ageAtOnset?.let { localized("familyHistory.row.ageAtOnset", it) })
}

/** The day an allergy began, between the picker and the server. */
object RecordsDateFormat {
    /** From 1900 to today, which is what the server takes. */
    val onsetRange: ClosedRange<Instant>
        get() = Calendar.utc.date(1900, 1, 1)..HLClock.now()

    /** The day itself where the server takes one, else a moment that names it everywhere. */
    fun onsetWireValue(
        forDay: Instant,
        dateOnly: Boolean = DateOnlyInput.isOpen(),
        calendar: Calendar = Calendar.current,
        now: Instant = HLClock.now(),
    ): String = if (dateOnly) CalendarDate.key(forPicked = forDay, calendar = calendar) else onsetInstant(forDay, calendar, now)

    /** Noon UTC of the picked day, but never later than now: the server refuses the future. */
    fun onsetInstant(forDay: Instant, calendar: Calendar = Calendar.current, now: Instant = HLClock.now()): String {
        val noon = calendar.day(forDay).atTime(LocalTime.NOON).toInstant(ZoneOffset.UTC)
        return iso8601(minOf(noon, now))
    }

    /** The day the picker shows for a stored one. */
    fun pickerDay(forStoredOnset: String, calendar: Calendar = Calendar.current): Instant? = CalendarDate.localDay(forStoredOnset, calendar)

    fun isSameOnsetDay(storedInstant: String, asPickedDay: Instant, calendar: Calendar = Calendar.current): Boolean =
        CalendarDate.components(storedInstant) == calendar.day(asPickedDay)

    fun mediumDate(raw: String): String = iso8601WithFractional(raw)?.let { HLDateFormat.date(it, HLDateFormat.Style.abbreviated) } ?: raw
}
