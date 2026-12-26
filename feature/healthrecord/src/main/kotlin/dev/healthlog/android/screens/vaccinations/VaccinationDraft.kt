package dev.healthlog.android.screens.vaccinations

import dev.healthlog.android.models.Vaccination
import dev.healthlog.android.models.VaccinationCreate
import dev.healthlog.android.models.VaccinationLotExpiry
import dev.healthlog.android.models.VaccinationPatch
import dev.healthlog.android.models.VaccinationSite
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.DateOnlyInput
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.characterCount
import dev.healthlog.android.util.prefixCharacters
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant

/** What the form edits, for a new dose and an old one. */
data class VaccinationDraft(
    val choice: Choice,
    /** The words of the record, as they are typed. */
    val vaccineName: String,
    /** Noon of the picked day, so no zone moves it. */
    val day: Instant,
    val doseNumber: Int?,
    val seriesDoses: Int?,
    val lotNumber: String,
    val lotExpiry: Instant?,
    val site: VaccinationSite?,
    val practitionerId: String?,
    val note: String,
    /** The documents of the vault filed against the dose, in the order they were linked. */
    val documentIds: List<String> = emptyList(),
) {
    /** Takes over those of the dose once they are read. */
    fun adoptDocuments(ids: List<String>): VaccinationDraft = copy(documentIds = ids)

    fun link(id: String): VaccinationDraft = if (id in documentIds || documentIds.size >= documentLimit) this else copy(documentIds = documentIds + id)

    fun unlink(id: String): VaccinationDraft = copy(documentIds = documentIds - id)

    /** The vaccine picked from a list. */
    sealed interface Choice {
        data object None : Choice
        data class Catalog(val slug: String) : Choice
        data class Custom(val id: String) : Choice
    }

    /** A vaccine is named, from a list or in words. */
    val canSave: Boolean get() = choice != Choice.None || cleaned(vaccineName) != null

    fun dayKey(calendar: Calendar = Calendar.current): String = CalendarDate.key(forPicked = day, calendar = calendar)

    val slug: String? get() = (choice as? Choice.Catalog)?.slug
    val customId: String? get() = (choice as? Choice.Custom)?.id

    fun createBody(expiryKey: String?, calendar: Calendar = Calendar.current, dateOnly: Boolean = DateOnlyInput.isOpen()): VaccinationCreate? {
        if (!canSave) return null
        return VaccinationCreate(
            occurredAt = performedAt(forDay = dayKey(calendar), dateOnly = dateOnly),
            antigenSlug = slug,
            customVaccineId = customId,
            vaccineName = cleaned(vaccineName),
            doseNumber = doseNumber,
            seriesDoses = seriesDoses,
            lotNumber = cleaned(lotNumber),
            site = site,
            practitionerId = practitionerId,
            note = cleaned(note),
            documentIds = documentIds.ifEmpty { null },
            lotExpiry = if (expiryKey == null || lotExpiry == null) null else expiryKey to CalendarDate.key(forPicked = lotExpiry, calendar = calendar),
        )
    }

    /**
     * What changed. Null when the draft cannot be saved. [documents] are those
     * filed so far, null while they are not known: then the links are left
     * alone, whatever the draft holds.
     */
    fun patch(
        `for`: Vaccination,
        expiryKey: String?,
        documents: List<String>? = null,
        calendar: Calendar = Calendar.current,
        dateOnly: Boolean = DateOnlyInput.isOpen(),
    ): VaccinationPatch? {
        if (!canSave) return null
        val original = of(`for`, calendar = calendar)
        val key = dayKey(calendar)
        val expiry = VaccinationPatch.field(
            lotExpiry?.let { CalendarDate.key(forPicked = it, calendar = calendar) },
            original.lotExpiry?.let { CalendarDate.key(forPicked = it, calendar = calendar) },
        ).takeIf { expiryKey != null } ?: RecordPatchField.Unchanged
        return VaccinationPatch(
            occurredAt = if (key == `for`.dayKey) RecordPatchField.Unchanged else RecordPatchField.Set(performedAt(forDay = key, dateOnly = dateOnly)),
            antigenSlug = if (choice == original.choice) RecordPatchField.Unchanged else VaccinationPatch.field(slug, original.slug),
            customVaccineId = if (choice == original.choice) RecordPatchField.Unchanged else VaccinationPatch.field(customId, original.customId),
            vaccineName = VaccinationPatch.field(cleaned(vaccineName), cleaned(original.vaccineName)),
            doseNumber = VaccinationPatch.field(doseNumber, original.doseNumber),
            seriesDoses = VaccinationPatch.field(seriesDoses, original.seriesDoses),
            lotNumber = VaccinationPatch.field(cleaned(lotNumber), cleaned(original.lotNumber)),
            site = VaccinationPatch.field(site?.rawValue, original.site?.rawValue),
            practitionerId = VaccinationPatch.field(practitionerId, original.practitionerId),
            note = VaccinationPatch.field(cleaned(note), cleaned(original.note)),
            documentIds = documentIds.takeIf { documents != null && documents != it },
            lotExpiryKey = expiryKey.takeIf { expiry != RecordPatchField.Unchanged },
            lotExpiry = expiry,
        )
    }

    /** The dose as the list shows it until the server has answered. The place in the series only when nothing touched it. */
    fun preview(
        of: Vaccination?,
        id: String,
        customVaccines: List<Vaccination.CustomVaccineRef>,
        practitioners: List<Vaccination.Practitioner>,
        expiryKey: String?,
        calendar: Calendar = Calendar.current,
    ): Vaccination {
        val expiry = lotExpiry?.let { CalendarDate.key(forPicked = it, calendar = calendar) }
        val unchangedSeries = of != null && of.doseNumber == doseNumber && of.antigenSlug == slug
        return Vaccination(
            id = id,
            occurredAt = dayKey(calendar),
            antigenSlug = slug,
            vaccineName = cleaned(vaccineName),
            doseNumber = doseNumber,
            seriesDoses = seriesDoses,
            lotNumber = cleaned(lotNumber),
            site = site,
            catalogSlug = slug,
            customVaccine = customId?.let { own -> customVaccines.firstOrNull { it.id == own } ?: of?.customVaccine?.takeIf { it.id == own } },
            customVaccineId = customId,
            series = if (unchangedSeries) of.series else emptyList(),
            practitioner = practitionerId?.let { person -> practitioners.firstOrNull { it.id == person } ?: of?.practitioner?.takeIf { it.id == person } },
            note = cleaned(note),
            lotExpiry = expiry,
            lotExpiryKey = expiryKey ?: of?.lotExpiryKey ?: if (expiry == null) null else VaccinationLotExpiry.defaultKey,
        )
    }

    companion object {
        /** What the server takes. */
        const val documentLimit = 100

        fun of(dose: Vaccination?, calendar: Calendar = Calendar.current, now: Instant = HLClock.now()) = VaccinationDraft(
            choice = dose?.antigenSlug?.let { Choice.Catalog(it) } ?: dose?.customVaccineId?.let { Choice.Custom(it) } ?: Choice.None,
            vaccineName = dose?.vaccineName ?: "",
            day = dose?.localDay(calendar) ?: CalendarDate.localDay(CalendarDate.key(forPicked = now, calendar = calendar), calendar = calendar) ?: now,
            doseNumber = dose?.doseNumber,
            seriesDoses = dose?.seriesDoses,
            lotNumber = dose?.lotNumber ?: "",
            lotExpiry = dose?.lotExpiry?.let { CalendarDate.localDay(it, calendar = calendar) },
            site = dose?.site,
            practitionerId = dose?.practitioner?.id,
            note = dose?.note ?: "",
        )

        /** The day itself where the server takes one, else its midnight in UTC, as the web sends it. */
        internal fun performedAt(forDay: String, dateOnly: Boolean): String = if (dateOnly) forDay else "${forDay}T00:00:00.000Z"

        fun cleaned(text: String?): String? = text?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }

        /** Cuts at what the server takes, while it is typed. */
        fun capped(text: String, at: Int): String = if (text.characterCount > at) text.prefixCharacters(at) else text
    }
}
// inlined: none, catalog, custom: `None`, `Catalog`, `Custom`, cases that carry a value
