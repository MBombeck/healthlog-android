package dev.healthlog.android.screens.vaccinations

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.calendarDate
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.Vaccination
import dev.healthlog.android.models.VaccinationRenewal
import dev.healthlog.android.models.VaccineAntigen
import dev.healthlog.android.models.imaging.ImagingExamDocument
import dev.healthlog.android.screens.imaging.ImagingLinkedFile
import dev.healthlog.android.screens.shared.RelatedRecordFormat
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.localizedCaseInsensitiveOrder
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import java.util.Locale

/** The vaccines the server knows by name. */
object VaccineCatalog {
    val slugs: List<String> = listOf(
        "tetanus", "diphtheria", "pertussis", "polio", "hepatitis-b", "covid-19",
        "influenza", "pneumococcal", "herpes-zoster", "rsv",
        "measles", "mumps", "rubella", "varicella", "hib", "rotavirus", "hpv", "tuberculosis",
        "fsme", "hepatitis-a", "meningococcal-acwy", "meningococcal-b", "rabies",
        "typhoid", "yellow-fever", "japanese-encephalitis", "cholera", "dengue",
        "td", "tdap", "tdap-ipv", "dtap-ipv", "hexavalent", "mmr", "mmrv", "hepa-hepb", "hepa-typhoid",
    )

    fun isKnown(slug: String): Boolean = slug in slugs

    /** Null for a slug that is not in the catalogue. */
    fun name(slug: String): String? = if (isKnown(slug)) localized("vaccinations.catalog.$slug") else null

    /** The single diseases the person's own vaccine can protect against. */
    fun antigensByName(): List<Pair<String, String>> = byName(VaccineAntigen.slugs)

    fun sortedByName(): List<Pair<String, String>> = byName(slugs)

    /** In the order of the language the app speaks. */
    private fun byName(slugs: List<String>): List<Pair<String, String>> =
        slugs.mapNotNull { slug -> name(slug)?.let { slug to it } }.sortedWith(compareBy(localizedCaseInsensitiveOrder()) { it.second })
}

/** The words of the list and of the page of a dose. */
object VaccinationsPresentation {
    const val symbol = "syringe"

    /** The name of the catalogue, else the person's own vaccine, else the words of the record. */
    fun title(dose: Vaccination): String = dose.antigenSlug?.let(VaccineCatalog::name)
        ?: trimmed(dose.customVaccine?.name)
        ?: trimmed(dose.vaccineName)
        ?: trimmed(dose.antigenSlug)
        ?: localized("vaccinations.unnamed")

    /** The words of the record where the title says something else, often the brand. */
    fun ownWording(dose: Vaccination): String? = trimmed(dose.vaccineName)?.takeIf { it != title(dose) }

    fun day(dose: Vaccination, calendar: Calendar = Calendar.current, defaults: UserDefaults = UserDefaults.standard): String =
        HLDateFormat.calendarDate(dose.occurredAt, calendar = calendar, defaults = defaults)

    /** The place in the series, from the values of the server only. */
    fun seriesText(dose: Vaccination): String? {
        val first = dose.series.firstOrNull()
        if (first != null) return placeText(first)
        val number = dose.doseNumber ?: return null
        val total = dose.seriesDoses ?: return localized("vaccinations.series.doseN %lld", number)
        return localized("vaccinations.series.ofTotal %lld %lld", number, total)
    }

    private fun placeText(at: Vaccination.SeriesPosition): String {
        if (at.booster) return localized("vaccinations.series.booster")
        val total = at.total ?: return localized("vaccinations.series.doseN %lld", at.position)
        return localized("vaccinations.series.ofTotal %lld %lld", at.position, total)
    }

    fun detail(dose: Vaccination, calendar: Calendar = Calendar.current, defaults: UserDefaults = UserDefaults.standard): String? =
        HLRowDetail.joined(listOf(day(dose, calendar, defaults), seriesText(dose)))

    fun lotExpiry(dose: Vaccination, calendar: Calendar = Calendar.current, defaults: UserDefaults = UserDefaults.standard): String? =
        dose.lotExpiry?.let { HLDateFormat.calendarDate(it, calendar = calendar, defaults = defaults) }

    /** The planned day, a moment on the person's own calendar. */
    fun boosterDay(renewal: VaccinationRenewal): String? = RelatedRecordFormat.date(renewal.dueAt, RelatedLink.Kind.encounter)

    /** "10 years", "6 months": full years as years. */
    fun interval(months: Int, locale: Locale = Locale.getDefault()): String =
        if (months % 12 == 0) {
            LocaleFormats.current.wideDuration(months / 12, LocaleFormats.DurationUnit.years, locale)
        } else {
            LocaleFormats.current.wideDuration(months, LocaleFormats.DurationUnit.months, locale)
        }

    /** The name of the reminder: "Tetanus booster". */
    fun boosterLabel(dose: Vaccination): String = localized("vaccinations.booster.label %@", title(dose))

    /** What the person's own vaccine protects against, by the names of the catalogue. */
    fun protects(vaccine: Vaccination.CustomVaccineRef): String? =
        vaccine.components.mapNotNull(VaccineCatalog::name).ifEmpty { null }?.let { LocaleFormats.current.list(it, Locale.getDefault()) }

    /** The filed documents a reader may see. */
    fun files(documents: List<ImagingExamDocument>?): List<ImagingLinkedFile> = documents.orEmpty().filter { it.isVisible }.map { ImagingLinkedFile(it) }

    /** By the year of the day, the newest first; the ones without a readable day at the end. */
    fun yearGroups(doses: List<Vaccination>): List<VaccinationYearGroup> = doses
        .groupBy { it.dayKey?.take(4) ?: VaccinationYearGroup.undated }
        .map { (year, doses) -> VaccinationYearGroup(year, doses) }
        .sortedByDescending { it.year }

    /**
     * One group for each antigen, so a combined dose stands under every one of
     * its own, with its place in that series. A dose the server cannot place
     * stands under its name. The antigens come first, both by name.
     */
    fun vaccineGroups(doses: List<Vaccination>): List<VaccinationGroup> {
        val placed = doses.flatMap { dose ->
            dose.series.mapNotNull { at -> at.antigen?.let { VaccinationGroup.Row(dose, at) to it } }.ifEmpty { listOf(VaccinationGroup.Row(dose, null) to null) }
        }
        return placed.groupBy { (row, antigen) -> (antigen != null) to (antigen ?: title(row.dose)) }
            .map { (key, rows) -> VaccinationGroup("${key.first}:${key.second}", VaccineCatalog.name(key.second) ?: key.second, rows.map { it.first }) to key.first }
            .sortedWith(compareByDescending<Pair<VaccinationGroup, Boolean>> { it.second }.thenBy(localizedCaseInsensitiveOrder()) { it.first.title })
            .map { it.first }
    }

    /** Under the name of its vaccine a dose says its place in the series and its day, and what was given when that was more. */
    fun lines(row: VaccinationGroup.Row, heading: String): Pair<String, String?> {
        val given = title(row.dose).takeIf { it != heading }
        val place = row.place?.let(::placeText) ?: return day(row.dose) to given
        return place to HLRowDetail.joined(listOf(day(row.dose), given))
    }

    /** From 1900 to today: a dose that was given is never in the future. */
    fun pickerRange(calendar: Calendar = Calendar.current, now: Instant = HLClock.now()): ClosedRange<Instant> {
        val earliest = CalendarDate.earliestAccepted(calendar)
        return earliest..maxOf(earliest, now)
    }

    /** What is printed may lie years ahead, or long past on an old card. */
    fun expiryRange(calendar: Calendar = Calendar.current, now: Instant = HLClock.now()): ClosedRange<Instant> =
        CalendarDate.earliestAccepted(calendar)..now.atZone(calendar.timeZone).plusYears(20).toInstant()

    fun trimmed(text: String?): String? = text?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }

    /** The doctor with the practice as a second line, else the practice alone. */
    fun practitionerLines(name: String?, practice: String?): Pair<String, String?>? {
        val person = trimmed(name)
        val place = trimmed(practice)
        val title = person ?: place ?: return null
        return title to (if (person == null || place == person) null else place)
    }
}

/** The doses against one antigen. */
data class VaccinationGroup(val id: String, val title: String, val rows: List<Row>) {
    /** [place] is null for a dose the server cannot place. */
    data class Row(val dose: Vaccination, val place: Vaccination.SeriesPosition?)
}

/** The doses of one year. */
data class VaccinationYearGroup(val year: String, val doses: List<Vaccination>) {
    val id: String get() = year

    val title: String get() = if (year == undated) localized("vaccinations.title") else year

    companion object {
        /** Of doses whose day cannot be read. */
        const val undated = ""
    }
}
