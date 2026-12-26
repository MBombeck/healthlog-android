package dev.healthlog.android.screens.labs

import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.text.Normalizer
import java.util.Locale

/**
 * What a lab value measures, in a few sentences: the note the person wrote for
 * the marker, else the text of the catalogue for its name, else nothing. The
 * texts say what a value measures and what a deviation can indicate, never what
 * to do.
 */
object BiomarkerExplainer {
    fun text(context: String?, name: String): String? =
        context?.takeIf { it.trimmingWhitespacesAndNewlines().isNotEmpty() } ?: catalogExplainer(forName = name)

    fun catalogExplainer(forName: String): String? {
        val key = "biomarker.explainer.${slug(ofMarkerNamed = forName) ?: return null}"
        return localized(key).takeIf { it != key }
    }

    /** The place of a name in the catalogue, by its spelling in any of its languages, case, accents and signs aside. */
    fun slug(forName: String): String? = nameToSlug[normalize(forName)]

    /**
     * The place of a marker of the person's own list. Beyond [slug] it knows the
     * name the catalogue gave the marker in the language of the app, so one made
     * from "Глюкоза натощак" keeps its text and its sources. The scan does not
     * ask here: a printed name that says nothing about fasting is not the fasting value.
     */
    fun slug(ofMarkerNamed: String, seedNames: Map<String, String> = currentSeedNames): String? =
        slug(forName = ofMarkerNamed) ?: seedNames[normalize(ofMarkerNamed)]

    /** The names of the seeds that have a text. */
    fun seedNames(name: (BiomarkerSeed) -> String): Map<String, String> = buildMap {
        // Up to iOS 1.7.3 the Russian names did not say "fasting". A marker made then keeps its name: it is the person's text.
        put(normalize("Глюкоза"), "fasting-glucose")
        put(normalize("Инсулин"), "fasting-insulin")
        put(normalize("СРБ (С-реактивный белок)"), "hs-crp")
        for (seed in BiomarkerSeedCatalog.all) if (seed.hasExplainer) put(normalize(name(seed).replace('\u00A0', ' ')), seed.slug)
    }

    /** Read each time: the language can change while the app runs. */
    val currentSeedNames: Map<String, String> get() = seedNames(BiomarkerSeed::markerName)

    /** The name a value is filed under when its printed spelling is one of the catalogue. */
    fun canonicalDisplayName(forSlug: String): String? = catalogEntries.firstOrNull { it.slug == forSlug }?.aliases?.first()

    /** "ALT (GPT)", "alt-gpt" and "ALTGPT" are one. */
    fun normalize(raw: String): String =
        Normalizer.normalize(raw, Normalizer.Form.NFD).replace(marks, "").lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    private val marks = Regex("\\p{Mn}+")

    private data class CatalogEntry(val slug: String, val aliases: List<String>)

    /** The markers of the catalogue of the web and every spelling that leads to them. */
    private val catalogEntries: List<CatalogEntry> = listOf(
        CatalogEntry("total-cholesterol", listOf("Gesamtcholesterin", "Total cholesterol", "Cholesterin", "Cholesterol", "Totaal cholesterol")),
        CatalogEntry("ldl", listOf("LDL-Cholesterin", "LDL cholesterol", "LDL")),
        CatalogEntry("hdl", listOf("HDL-Cholesterin", "HDL cholesterol", "HDL")),
        CatalogEntry("triglycerides", listOf("Triglyceride", "Triglycerides", "Trigs", "Triglyceriden")),
        CatalogEntry("apob", listOf("Apolipoprotein B (ApoB)", "Apolipoprotein B", "ApoB", "Apo B")),
        CatalogEntry("lp-a", listOf("Lipoprotein(a)", "Lp(a)", "Lipoprotein a", "Lpa")),
        CatalogEntry("omega-3-index", listOf("Omega-3-Index", "Omega-3 index", "Omega 3 Index", "O3I")),
        CatalogEntry("fasting-glucose", listOf("Nüchternglukose", "Fasting glucose", "Glukose", "Glucose", "Blutzucker", "Nuchtere glucose", "Nuchter glucose", "Bloedsuiker")),
        CatalogEntry("hba1c", listOf("HbA1c", "Langzeitzucker")),
        CatalogEntry("fasting-insulin", listOf("Nüchtern-Insulin", "Fasting insulin", "Nüchterninsulin", "Insulin (nüchtern)", "Nuchter insuline", "Nuchtere insuline")),
        CatalogEntry("homa-ir", listOf("HOMA-IR", "HOMA IR", "HOMA", "Insulinresistenz (HOMA-IR)", "Insulineresistentie (HOMA-IR)")),
        CatalogEntry("tsh", listOf("TSH", "Thyreotropin")),
        CatalogEntry("ft3", listOf("Freies T3", "Free T3", "FT3", "Vrij T3")),
        CatalogEntry("ft4", listOf("Freies T4", "Free T4", "FT4", "Vrij T4")),
        CatalogEntry("ferritin", listOf("Ferritin", "Ferritine")),
        CatalogEntry("transferrin-saturation", listOf("Transferrinsättigung", "Transferrin saturation", "TSAT", "Transferrineverzadiging")),
        CatalogEntry("vitamin-d", listOf("Vitamin D (25-OH)", "Vitamin D", "25-OH-Vitamin-D", "Vitamin D3", "Vitamine D", "Vitamine D (25-OH)")),
        CatalogEntry("vitamin-b12", listOf("Vitamin B12", "B12", "Cobalamin", "Vitamine B12", "Cobalamine")),
        CatalogEntry("folate", listOf("Folsäure", "Folate", "Folat", "Folsaeure", "Foliumzuur", "Folaat")),
        CatalogEntry("hs-crp", listOf("hs-CRP", "CRP", "C-reaktives Protein", "C-reactive protein", "C-reactief proteïne")),
        CatalogEntry("creatinine", listOf("Kreatinin", "Creatinine")),
        CatalogEntry("egfr", listOf("eGFR", "GFR")),
        CatalogEntry("alt", listOf("ALT (GPT)", "ALT", "GPT", "Alanin-Aminotransferase", "Alanine-aminotransferase")),
        CatalogEntry("ast", listOf("AST (GOT)", "AST", "GOT", "Aspartat-Aminotransferase", "Aspartaat-aminotransferase")),
        CatalogEntry("ggt", listOf("GGT", "Gamma-GT", "γ-GT", "Gamma-Glutamyltransferase", "Gamma-glutamyltransferase")),
        CatalogEntry("sodium", listOf("Natrium", "Sodium", "Na")),
        CatalogEntry("potassium", listOf("Kalium", "Potassium", "K")),
        CatalogEntry("hemoglobin", listOf("Hämoglobin", "Hemoglobin", "Hb", "Haemoglobin", "Hemoglobine")),
        CatalogEntry("hematocrit", listOf("Hämatokrit", "Hematocrit", "Hkt", "Haematokrit", "Hematocriet", "Ht")),
        CatalogEntry("wbc", listOf("Leukozyten", "White blood cells", "WBC", "Leukocytes", "Leukocyten", "Witte bloedcellen")),
        CatalogEntry("platelets", listOf("Thrombozyten", "Platelets", "PLT", "Trombocyten", "Bloedplaatjes")),
    )

    private val nameToSlug: Map<String, String> = catalogEntries.flatMap { entry -> entry.aliases.map { normalize(it) to entry.slug } }.toMap()

    val knownSlugs: List<String> = catalogEntries.map { it.slug }
}
