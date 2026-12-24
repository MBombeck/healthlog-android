package dev.healthlog.android.screens.vaccinations

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.calendarDate
import dev.healthlog.android.models.Vaccination
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.localizedCaseInsensitiveOrder
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import java.time.LocalDate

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

    /** In the order of the language the app speaks. */
    fun sortedByName(): List<Pair<String, String>> =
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
        if (first != null) {
            if (first.booster) return localized("vaccinations.series.booster")
            val total = first.total ?: return localized("vaccinations.series.doseN %lld", first.position)
            return localized("vaccinations.series.ofTotal %lld %lld", first.position, total)
        }
        val number = dose.doseNumber ?: return null
        val total = dose.seriesDoses ?: return localized("vaccinations.series.doseN %lld", number)
        return localized("vaccinations.series.ofTotal %lld %lld", number, total)
    }

    fun detail(dose: Vaccination, calendar: Calendar = Calendar.current, defaults: UserDefaults = UserDefaults.standard): String? =
        HLRowDetail.joined(listOf(day(dose, calendar, defaults), seriesText(dose)))

    fun lotExpiry(dose: Vaccination, calendar: Calendar = Calendar.current, defaults: UserDefaults = UserDefaults.standard): String? =
        dose.lotExpiry?.let { HLDateFormat.calendarDate(it, calendar = calendar, defaults = defaults) }

    /** By the year of the day, the newest first; the ones without a readable day at the end. */
    fun yearGroups(doses: List<Vaccination>): List<VaccinationYearGroup> = doses
        .groupBy { it.dayKey?.take(4) ?: VaccinationYearGroup.undated }
        .map { (year, doses) -> VaccinationYearGroup(year, doses) }
        .sortedByDescending { it.year }

    /** From 1900 to today: a dose that was given is never in the future. */
    fun pickerRange(calendar: Calendar = Calendar.current, now: Instant = HLClock.now()): ClosedRange<Instant> {
        val earliest = earliest(calendar)
        return earliest..maxOf(earliest, now)
    }

    /** What is printed may lie years ahead, or long past on an old card. */
    fun expiryRange(calendar: Calendar = Calendar.current, now: Instant = HLClock.now()): ClosedRange<Instant> =
        earliest(calendar)..now.atZone(calendar.timeZone).plusYears(20).toInstant()

    private fun earliest(calendar: Calendar): Instant = LocalDate.of(1900, 1, 1).atTime(12, 0).atZone(calendar.timeZone).toInstant()

    fun trimmed(text: String?): String? = text?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }

    /** Reason or note with every line as it was typed, whatever ended it. */
    fun note(text: String?): String? = trimmed(text?.replace("\r\n", "\n")?.replace('\r', '\n'))

    /** The doctor with the practice as a second line, else the practice alone. */
    fun practitionerLines(name: String?, practice: String?): Pair<String, String?>? {
        val person = trimmed(name)
        val place = trimmed(practice)
        val title = person ?: place ?: return null
        return title to (if (person == null || place == person) null else place)
    }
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
// inlined: VisitsPresentation: its `note` stands here until the visits have pages of their own
