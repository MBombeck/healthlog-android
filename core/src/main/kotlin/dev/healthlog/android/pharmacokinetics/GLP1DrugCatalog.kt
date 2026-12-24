package dev.healthlog.android.pharmacokinetics

import dev.healthlog.android.pharmacokinetics.GLP1DrugCatalog.CompartmentModel
import dev.healthlog.android.pharmacokinetics.GLP1DrugCatalog.DrugClass
import dev.healthlog.android.pharmacokinetics.GLP1DrugCatalog.DrugID
import dev.healthlog.android.pharmacokinetics.GLP1DrugCatalog.DrugRecord
import dev.healthlog.android.pharmacokinetics.GLP1DrugCatalog.InjectionFrequency
import dev.healthlog.android.pharmacokinetics.GLP1DrugCatalog.Pharmacology
import dev.healthlog.android.pharmacokinetics.GLP1DrugCatalog.Route
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/**
 * The GLP-1 medications approved in the EU, as the server's
 * `glp1-knowledge.ts` has them, from the product information of the EMA. For
 * display only: the app recommends no dose and predicts nothing for a person.
 */
object GLP1DrugCatalog {
    enum class DrugID(override val rawValue: String) : RawRepresentable {
        tirzepatide("tirzepatide"),
        semaglutide("semaglutide"),
        liraglutide("liraglutide"),
        dulaglutide("dulaglutide"),
        exenatide("exenatide"),
    }

    enum class Route(override val rawValue: String) : RawRepresentable {
        subcutaneous("subcutaneous"),
        oral("oral"),
    }

    enum class DrugClass(val label: String) {
        gipGlp1DualAgonist("GIP-GLP1 dual agonist"),
        glp1ReceptorAgonist("GLP-1 receptor agonist"),
    }

    enum class InjectionFrequency(override val rawValue: String) : RawRepresentable {
        daily("daily"),
        twiceDaily("twice-daily"),
        weekly("weekly"),
    }

    enum class CompartmentModel(override val rawValue: String) : RawRepresentable {
        oneCompartment("one-compartment"),
        twoCompartment("two-compartment"),
    }

    data class Pharmacology(
        val halfLifeDays: Double,
        val tmaxHours: Double,
        /** Null where the EMA publishes none. [Glp1PK] then derives it from [tmaxHours]. */
        val absorptionRateHourlyKa: Double?,
        /** 0 to 1. */
        val bioavailability: Double,
        val vdLitersPerKg: Double,
        val clearanceLPerHour70kg: Double,
        val steadyStateWeeks: Int,
        val compartmentModel: CompartmentModel,
    )

    data class DrugRecord(
        val id: DrugID,
        val inn: String,
        val brands: List<String>,
        val route: Route,
        /** Where a brand departs from [route]. */
        val brandRoutes: Map<String, Route>,
        val drugClass: DrugClass,
        val pharmacology: Pharmacology,
        /** Ascending. What the label says, never what a person should do next. */
        val titrationStepsMg: List<Double>,
        val titrationIntervalWeeks: Int,
        val maxDoseMg: Double,
        val standardInjectionFrequency: InjectionFrequency,
        /** Null for a pen whose doses are dialled. */
        val dosesPerPen: Int?,
        val penType: String,
        val sourceEMA: String,
        val sourceJournal: JournalCitation?,
    ) {
        data class JournalCitation(val citation: String, val doi: String)
    }

    val allDrugIDs: List<DrugID> = DrugID.entries

    val records: Map<DrugID, DrugRecord> by lazy {
        listOf(tirzepatide, semaglutide, liraglutide, dulaglutide, exenatide).associateBy { it.id }
    }

    fun drug(`for`: DrugID): DrugRecord = records.getValue(`for`)

    /** Null when the medication has no such brand. */
    fun route(`for`: DrugID, brand: String): Route? {
        val record = drug(`for` = `for`)
        val canonical = record.brands.firstOrNull { it.equals(brand, ignoreCase = true) } ?: return null
        return record.brandRoutes[canonical] ?: record.route
    }

    /** Null for a brand it does not know. Nobody then falls back to the curve of another. */
    fun findDrug(byBrand: String): DrugRecord? {
        val needle = byBrand.trimmingWhitespacesAndNewlines()
        if (needle.isEmpty()) return null
        return allDrugIDs.map { drug(`for` = it) }.firstOrNull { record -> record.brands.any { it.equals(needle, ignoreCase = true) } }
    }

    fun findDrugID(byBrand: String): DrugID? = findDrug(byBrand)?.id

    /** From the name somebody typed: "Ozempic Pen" is Ozempic. */
    fun detectDrugID(fromMedicationName: String): DrugID? = findDrugID(byBrand = fromMedicationName)
        ?: allDrugIDs.firstOrNull { id -> drug(`for` = id).brands.any { fromMedicationName.contains(it, ignoreCase = true) } }
}

private val tirzepatide = DrugRecord(
    id = DrugID.tirzepatide,
    inn = "Tirzepatide",
    brands = listOf("Mounjaro", "Zepbound"),
    route = Route.subcutaneous,
    brandRoutes = emptyMap(),
    drugClass = DrugClass.gipGlp1DualAgonist,
    pharmacology = Pharmacology(
        halfLifeDays = 5.0,
        tmaxHours = 24.0,
        absorptionRateHourlyKa = 0.0373,
        bioavailability = 0.8,
        vdLitersPerKg = 0.09,
        clearanceLPerHour70kg = 0.0329,
        steadyStateWeeks = 4,
        compartmentModel = CompartmentModel.twoCompartment,
    ),
    titrationStepsMg = listOf(2.5, 5.0, 7.5, 10.0, 12.5, 15.0),
    titrationIntervalWeeks = 4,
    maxDoseMg = 15.0,
    standardInjectionFrequency = InjectionFrequency.weekly,
    dosesPerPen = 4,
    penType = "KwikPen",
    sourceEMA = "https://www.ema.europa.eu/en/documents/product-information/mounjaro-epar-product-information_en.pdf",
    sourceJournal = DrugRecord.JournalCitation(citation = "Schneck KB, Urva S. CPT Pharmacometrics Syst Pharmacol. 2024;13(3):494-503.", doi = "10.1002/psp4.13099"),
)

private val semaglutide = DrugRecord(
    id = DrugID.semaglutide,
    inn = "Semaglutide",
    brands = listOf("Ozempic", "Wegovy", "Rybelsus"),
    route = Route.subcutaneous,
    brandRoutes = mapOf("Ozempic" to Route.subcutaneous, "Wegovy" to Route.subcutaneous, "Rybelsus" to Route.oral),
    drugClass = DrugClass.glp1ReceptorAgonist,
    pharmacology = Pharmacology(
        halfLifeDays = 7.0,
        tmaxHours = 24.0,
        absorptionRateHourlyKa = null,
        bioavailability = 0.89,
        vdLitersPerKg = 0.18,
        clearanceLPerHour70kg = 0.05,
        steadyStateWeeks = 5,
        compartmentModel = CompartmentModel.twoCompartment,
    ),
    titrationStepsMg = listOf(0.25, 0.5, 1.0, 2.0),
    titrationIntervalWeeks = 4,
    maxDoseMg = 2.0,
    standardInjectionFrequency = InjectionFrequency.weekly,
    dosesPerPen = 4,
    penType = "FlexTouch",
    sourceEMA = "https://www.ema.europa.eu/en/documents/product-information/ozempic-epar-product-information_en.pdf",
    sourceJournal = null,
)

private val liraglutide = DrugRecord(
    id = DrugID.liraglutide,
    inn = "Liraglutide",
    brands = listOf("Saxenda", "Victoza"),
    route = Route.subcutaneous,
    brandRoutes = emptyMap(),
    drugClass = DrugClass.glp1ReceptorAgonist,
    pharmacology = Pharmacology(
        halfLifeDays = 13.0 / 24.0,
        tmaxHours = 11.0,
        absorptionRateHourlyKa = null,
        bioavailability = 0.55,
        vdLitersPerKg = 0.22,
        clearanceLPerHour70kg = 1.2,
        steadyStateWeeks = 1,
        compartmentModel = CompartmentModel.twoCompartment,
    ),
    titrationStepsMg = listOf(0.6, 1.2, 1.8, 2.4, 3.0),
    titrationIntervalWeeks = 1,
    maxDoseMg = 3.0,
    standardInjectionFrequency = InjectionFrequency.daily,
    dosesPerPen = null,
    penType = "Pre-filled pen",
    sourceEMA = "https://www.ema.europa.eu/en/documents/product-information/saxenda-epar-product-information_en.pdf",
    sourceJournal = null,
)

private val dulaglutide = DrugRecord(
    id = DrugID.dulaglutide,
    inn = "Dulaglutide",
    brands = listOf("Trulicity"),
    route = Route.subcutaneous,
    brandRoutes = emptyMap(),
    drugClass = DrugClass.glp1ReceptorAgonist,
    pharmacology = Pharmacology(
        halfLifeDays = 5.0,
        tmaxHours = 48.0,
        absorptionRateHourlyKa = null,
        bioavailability = 0.47,
        vdLitersPerKg = 0.27,
        clearanceLPerHour70kg = 0.107,
        steadyStateWeeks = 2,
        compartmentModel = CompartmentModel.twoCompartment,
    ),
    titrationStepsMg = listOf(0.75, 1.5, 3.0, 4.5),
    titrationIntervalWeeks = 4,
    maxDoseMg = 4.5,
    standardInjectionFrequency = InjectionFrequency.weekly,
    dosesPerPen = 1,
    penType = "Single-dose pen",
    sourceEMA = "https://www.ema.europa.eu/en/documents/product-information/trulicity-epar-product-information_en.pdf",
    sourceJournal = null,
)

private val exenatide = DrugRecord(
    id = DrugID.exenatide,
    inn = "Exenatide",
    brands = listOf("Byetta", "Bydureon"),
    route = Route.subcutaneous,
    brandRoutes = emptyMap(),
    drugClass = DrugClass.glp1ReceptorAgonist,
    pharmacology = Pharmacology(
        halfLifeDays = 2.4 / 24.0,
        tmaxHours = 2.1,
        absorptionRateHourlyKa = null,
        bioavailability = 0.65,
        vdLitersPerKg = 0.4,
        clearanceLPerHour70kg = 9.1,
        steadyStateWeeks = 1,
        compartmentModel = CompartmentModel.twoCompartment,
    ),
    titrationStepsMg = listOf(0.005, 0.01),
    titrationIntervalWeeks = 4,
    maxDoseMg = 0.01,
    standardInjectionFrequency = InjectionFrequency.twiceDaily,
    dosesPerPen = 60,
    penType = "Pre-filled pen (Byetta) / weekly suspension (Bydureon)",
    sourceEMA = "https://www.ema.europa.eu/en/documents/product-information/byetta-epar-product-information_en.pdf",
    sourceJournal = null,
)

// omitted: makeURL: the address is a text here
