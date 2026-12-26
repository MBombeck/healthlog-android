package dev.healthlog.android.screens.labs

import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.localized

/**
 * A marker the form for a new one can start from. Choosing it fills in name,
 * unit and a range the person can change; nothing is written before they save.
 * The bounds are common ones for a fasting adult, no verdict: they differ by
 * laboratory, sex and age, and the form says so.
 */
data class BiomarkerSeed(
    /** The same in every language, and the end of the key of its text in [BiomarkerExplainer]. */
    val slug: String,
    val panel: BiomarkerSeedPanel,
    val unit: String,
    /** Null where the range is open below. */
    val lowerBound: Double?,
    /** Null where it is open above. */
    val upperBound: Double?,
) {
    val id: String get() = slug

    val displayName: String
        get() {
            val key = "labs.catalog.$slug"
            return localized(key).takeIf { it != key } ?: slug
        }

    /** The name a marker made from it gets: with plain spaces, as the web stores it. */
    val markerName: String get() = displayName.replace('\u00A0', ' ')

    /** The markers of the eye and the hearing test have no text; the page of one shows its own note. */
    val hasExplainer: Boolean get() = !panel.isUndescribed
}

/** The panels of the catalogue. */
enum class BiomarkerSeedPanel(override val rawValue: String) : RawRepresentable {
    lipids("lipids"),
    glucose("glucose"),
    thyroid("thyroid"),
    iron("iron"),
    vitamins("vitamins"),
    inflammation("inflammation"),
    renal("renal"),
    liver("liver"),
    electrolytes("electrolytes"),
    bloodCount("bloodCount"),
    vision("vision"),
    hearing("hearing"),
    ;

    /** Its markers have no text of their own. */
    val isUndescribed: Boolean get() = this == vision || this == hearing

    /** Also what is written into a marker that starts from the catalogue: the server keeps a panel as text. */
    val displayName: String get() = localized("labs.catalog.panel.$rawValue")
}

object BiomarkerSeedCatalog {
    /** All 48, in the order of the web. */
    val all: List<BiomarkerSeed> = listOf(
        BiomarkerSeed("total-cholesterol", BiomarkerSeedPanel.lipids, "mg/dL", null, 200.0),
        BiomarkerSeed("ldl", BiomarkerSeedPanel.lipids, "mg/dL", null, 116.0),
        BiomarkerSeed("hdl", BiomarkerSeedPanel.lipids, "mg/dL", 40.0, null),
        BiomarkerSeed("triglycerides", BiomarkerSeedPanel.lipids, "mg/dL", null, 150.0),
        BiomarkerSeed("apob", BiomarkerSeedPanel.lipids, "mg/dL", null, 90.0),
        BiomarkerSeed("lp-a", BiomarkerSeedPanel.lipids, "nmol/L", null, 125.0),
        BiomarkerSeed("omega-3-index", BiomarkerSeedPanel.lipids, "%", 8.0, null),
        BiomarkerSeed("fasting-glucose", BiomarkerSeedPanel.glucose, "mg/dL", 70.0, 100.0),
        BiomarkerSeed("hba1c", BiomarkerSeedPanel.glucose, "%", null, 5.7),
        BiomarkerSeed("fasting-insulin", BiomarkerSeedPanel.glucose, "µIU/mL", 2.5, 13.0),
        BiomarkerSeed("tsh", BiomarkerSeedPanel.thyroid, "mIU/L", 0.4, 4.0),
        BiomarkerSeed("ft3", BiomarkerSeedPanel.thyroid, "pg/mL", 2.3, 4.2),
        BiomarkerSeed("ft4", BiomarkerSeedPanel.thyroid, "ng/dL", 0.8, 1.8),
        BiomarkerSeed("ferritin", BiomarkerSeedPanel.iron, "ng/mL", 30.0, 400.0),
        BiomarkerSeed("transferrin-saturation", BiomarkerSeedPanel.iron, "%", 20.0, 50.0),
        BiomarkerSeed("vitamin-d", BiomarkerSeedPanel.vitamins, "ng/mL", 30.0, 100.0),
        BiomarkerSeed("vitamin-b12", BiomarkerSeedPanel.vitamins, "pg/mL", 200.0, 900.0),
        BiomarkerSeed("folate", BiomarkerSeedPanel.vitamins, "ng/mL", 3.0, 20.0),
        BiomarkerSeed("hs-crp", BiomarkerSeedPanel.inflammation, "mg/L", null, 3.0),
        BiomarkerSeed("creatinine", BiomarkerSeedPanel.renal, "mg/dL", 0.6, 1.3),
        BiomarkerSeed("egfr", BiomarkerSeedPanel.renal, "mL/min/1.73m²", 90.0, null),
        BiomarkerSeed("alt", BiomarkerSeedPanel.liver, "U/L", null, 40.0),
        BiomarkerSeed("ast", BiomarkerSeedPanel.liver, "U/L", null, 40.0),
        BiomarkerSeed("ggt", BiomarkerSeedPanel.liver, "U/L", null, 55.0),
        BiomarkerSeed("sodium", BiomarkerSeedPanel.electrolytes, "mmol/L", 135.0, 145.0),
        BiomarkerSeed("potassium", BiomarkerSeedPanel.electrolytes, "mmol/L", 3.5, 5.1),
        BiomarkerSeed("hemoglobin", BiomarkerSeedPanel.bloodCount, "g/dL", 12.0, 17.5),
        BiomarkerSeed("hematocrit", BiomarkerSeedPanel.bloodCount, "%", 36.0, 50.0),
        BiomarkerSeed("wbc", BiomarkerSeedPanel.bloodCount, "10³/µL", 4.0, 11.0),
        BiomarkerSeed("platelets", BiomarkerSeedPanel.bloodCount, "10³/µL", 150.0, 400.0),
        BiomarkerSeed("visual-acuity-right", BiomarkerSeedPanel.vision, LabUnit.unity, null, null),
        BiomarkerSeed("visual-acuity-left", BiomarkerSeedPanel.vision, LabUnit.unity, null, null),
        BiomarkerSeed("sphere-right", BiomarkerSeedPanel.vision, "dpt", null, null),
        BiomarkerSeed("sphere-left", BiomarkerSeedPanel.vision, "dpt", null, null),
        BiomarkerSeed("cylinder-right", BiomarkerSeedPanel.vision, "dpt", null, null),
        BiomarkerSeed("cylinder-left", BiomarkerSeedPanel.vision, "dpt", null, null),
    ) + hearingSeeds()

    /** The hearing test: the threshold per octave and ear. The upper bound is the line of the WHO for normal hearing. */
    private fun hearingSeeds(): List<BiomarkerSeed> = listOf(250, 500, 1000, 2000, 4000, 8000).flatMap { hertz ->
        listOf("right", "left").map { ear -> BiomarkerSeed("hearing-$hertz-$ear", BiomarkerSeedPanel.hearing, "dB HL", null, 20.0) }
    }

    fun seeds(`in`: BiomarkerSeedPanel): List<BiomarkerSeed> = all.filter { it.panel == `in` }

    fun seed(slug: String): BiomarkerSeed? = all.firstOrNull { it.slug == slug }
}
