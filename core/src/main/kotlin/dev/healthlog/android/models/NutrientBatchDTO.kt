package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import kotlinx.serialization.Serializable

/** The nutrients of the server's catalogue. */
@Serializable(with = NutrientCodeSerializer::class)
enum class NutrientCode(override val rawValue: String) : RawRepresentable {
    vitaminA("vitamin_a"),
    thiamin("thiamin"),
    riboflavin("riboflavin"),
    niacin("niacin"),
    pantothenicAcid("pantothenic_acid"),
    vitaminB6("vitamin_b6"),
    biotin("biotin"),
    folate("folate"),
    vitaminB12("vitamin_b12"),
    vitaminC("vitamin_c"),
    vitaminD("vitamin_d"),
    vitaminE("vitamin_e"),
    vitaminK("vitamin_k"),
    calcium("calcium"),
    iron("iron"),
    magnesium("magnesium"),
    phosphorus("phosphorus"),
    zinc("zinc"),
    copper("copper"),
    manganese("manganese"),
    selenium("selenium"),
    chromium("chromium"),
    molybdenum("molybdenum"),
    iodine("iodine"),
    water("water"),
    caffeine("caffeine"),

    /** In a supplement only. No health store has them. */
    dha("dha"),
    epa("epa"),

    /** Energy and what it comes from, where the server takes them. */
    energy("energy"),
    protein("protein"),
    carbohydrates("carbohydrates"),
    fat("fat"),
    saturatedFat("saturated_fat"),
    monounsaturatedFat("monounsaturated_fat"),
    polyunsaturatedFat("polyunsaturated_fat"),
    sugar("sugar"),
    fiber("fiber"),
    cholesterol("cholesterol"),
    sodium("sodium"),
    potassium("potassium"),

    /**
     * What a meal of Health Connect or an access token brings beside the codes
     * above. Only ever read here: named, so a row reads as a word instead of
     * the code of the server.
     */
    alcohol("alcohol"),
    chloride("chloride"),
    folicAcid("folic_acid"),
    transFat("trans_fat"),
    unsaturatedFat("unsaturated_fat"),
    energyFromFat("energy_from_fat"),

    /** A code of a newer server. Only ever read. */
    unknown("__UNKNOWN__"),
    ;

    companion object
}

/** The total of one day. [unit] is the one of the catalogue; the server skips any other. */
@Serializable
data class NutrientIntakeEntryDTO(
    /** `YYYY-MM-DD` in the zone of the account. */
    val day: String,
    val nutrient: NutrientCode,
    val unit: String,
    val amount: Double,
    val externalSourceVersion: String? = null,
)

/** `POST /api/nutrients/batch`, 500 at most. The same day once more replaces the total. */
@ConsistentCopyVisibility
@Serializable
data class NutrientBatchRequestDTO private constructor(val entries: List<NutrientIntakeEntryDTO>) {
    companion object {
        /** Whatever was collected: only what a health store can have goes out. */
        fun of(entries: List<NutrientIntakeEntryDTO>): NutrientBatchRequestDTO = NutrientBatchRequestDTO(entries.filter { it.nutrient.isSyncable })
    }
}

@Serializable(with = NutrientEntryStatus.Serializer::class)
enum class NutrientEntryStatus(override val rawValue: String) : RawRepresentable {
    inserted("inserted"),
    updated("updated"),
    skipped("skipped"),
    unknown("unknown"),
    ;

    object Serializer : TolerantServerEnum<NutrientEntryStatus>(NutrientEntryStatus.entries, unknownFallback = unknown, wireVocabulary = "nutrient entry status")
}

/** What became of each entry. One that was skipped is not sent again. */
@Serializable
data class NutrientBatchResponseDTO(
    val processed: Int,
    val inserted: Int,
    val updated: Int,
    val skipped: List<SkippedEntry>,
    val entries: List<EntryResult>,
) {
    @Serializable
    data class SkippedEntry(val index: Int, val reason: String)

    @Serializable
    data class EntryResult(val index: Int, val status: NutrientEntryStatus, val reason: String? = null)
}

data class NutrientCatalogItem(
    val code: NutrientCode,
    /** The name Apple Health has for it. The sync module has the one of Health Connect. */
    val hkIdentifier: String,
    /** Never IU. */
    val unit: String,
)

object NutrientCatalog {
    /** Vitamins, minerals, water and caffeine, in the order of the server. */
    val all: List<NutrientCatalogItem> = listOf(
        NutrientCatalogItem(NutrientCode.vitaminA, hkIdentifier = "HKQuantityTypeIdentifierDietaryVitaminA", unit = "ug"),
        NutrientCatalogItem(NutrientCode.thiamin, hkIdentifier = "HKQuantityTypeIdentifierDietaryThiamin", unit = "mg"),
        NutrientCatalogItem(NutrientCode.riboflavin, hkIdentifier = "HKQuantityTypeIdentifierDietaryRiboflavin", unit = "mg"),
        NutrientCatalogItem(NutrientCode.niacin, hkIdentifier = "HKQuantityTypeIdentifierDietaryNiacin", unit = "mg"),
        NutrientCatalogItem(NutrientCode.pantothenicAcid, hkIdentifier = "HKQuantityTypeIdentifierDietaryPantothenicAcid", unit = "mg"),
        NutrientCatalogItem(NutrientCode.vitaminB6, hkIdentifier = "HKQuantityTypeIdentifierDietaryVitaminB6", unit = "mg"),
        NutrientCatalogItem(NutrientCode.biotin, hkIdentifier = "HKQuantityTypeIdentifierDietaryBiotin", unit = "ug"),
        NutrientCatalogItem(NutrientCode.folate, hkIdentifier = "HKQuantityTypeIdentifierDietaryFolate", unit = "ug"),
        NutrientCatalogItem(NutrientCode.vitaminB12, hkIdentifier = "HKQuantityTypeIdentifierDietaryVitaminB12", unit = "ug"),
        NutrientCatalogItem(NutrientCode.vitaminC, hkIdentifier = "HKQuantityTypeIdentifierDietaryVitaminC", unit = "mg"),
        NutrientCatalogItem(NutrientCode.vitaminD, hkIdentifier = "HKQuantityTypeIdentifierDietaryVitaminD", unit = "ug"),
        NutrientCatalogItem(NutrientCode.vitaminE, hkIdentifier = "HKQuantityTypeIdentifierDietaryVitaminE", unit = "mg"),
        NutrientCatalogItem(NutrientCode.vitaminK, hkIdentifier = "HKQuantityTypeIdentifierDietaryVitaminK", unit = "ug"),
        NutrientCatalogItem(NutrientCode.calcium, hkIdentifier = "HKQuantityTypeIdentifierDietaryCalcium", unit = "mg"),
        NutrientCatalogItem(NutrientCode.iron, hkIdentifier = "HKQuantityTypeIdentifierDietaryIron", unit = "mg"),
        NutrientCatalogItem(NutrientCode.magnesium, hkIdentifier = "HKQuantityTypeIdentifierDietaryMagnesium", unit = "mg"),
        NutrientCatalogItem(NutrientCode.phosphorus, hkIdentifier = "HKQuantityTypeIdentifierDietaryPhosphorus", unit = "mg"),
        NutrientCatalogItem(NutrientCode.zinc, hkIdentifier = "HKQuantityTypeIdentifierDietaryZinc", unit = "mg"),
        NutrientCatalogItem(NutrientCode.copper, hkIdentifier = "HKQuantityTypeIdentifierDietaryCopper", unit = "mg"),
        NutrientCatalogItem(NutrientCode.manganese, hkIdentifier = "HKQuantityTypeIdentifierDietaryManganese", unit = "mg"),
        NutrientCatalogItem(NutrientCode.selenium, hkIdentifier = "HKQuantityTypeIdentifierDietarySelenium", unit = "ug"),
        NutrientCatalogItem(NutrientCode.chromium, hkIdentifier = "HKQuantityTypeIdentifierDietaryChromium", unit = "ug"),
        NutrientCatalogItem(NutrientCode.molybdenum, hkIdentifier = "HKQuantityTypeIdentifierDietaryMolybdenum", unit = "ug"),
        NutrientCatalogItem(NutrientCode.iodine, hkIdentifier = "HKQuantityTypeIdentifierDietaryIodine", unit = "ug"),
        NutrientCatalogItem(NutrientCode.water, hkIdentifier = "HKQuantityTypeIdentifierDietaryWater", unit = "ml"),
        NutrientCatalogItem(NutrientCode.caffeine, hkIdentifier = "HKQuantityTypeIdentifierDietaryCaffeine", unit = "mg"),
    )

    val macros: List<NutrientCatalogItem> = listOf(
        NutrientCatalogItem(NutrientCode.energy, hkIdentifier = "HKQuantityTypeIdentifierDietaryEnergyConsumed", unit = "kcal"),
        NutrientCatalogItem(NutrientCode.protein, hkIdentifier = "HKQuantityTypeIdentifierDietaryProtein", unit = "g"),
        NutrientCatalogItem(NutrientCode.carbohydrates, hkIdentifier = "HKQuantityTypeIdentifierDietaryCarbohydrates", unit = "g"),
        NutrientCatalogItem(NutrientCode.fat, hkIdentifier = "HKQuantityTypeIdentifierDietaryFatTotal", unit = "g"),
        NutrientCatalogItem(NutrientCode.saturatedFat, hkIdentifier = "HKQuantityTypeIdentifierDietaryFatSaturated", unit = "g"),
        NutrientCatalogItem(NutrientCode.monounsaturatedFat, hkIdentifier = "HKQuantityTypeIdentifierDietaryFatMonounsaturated", unit = "g"),
        NutrientCatalogItem(NutrientCode.polyunsaturatedFat, hkIdentifier = "HKQuantityTypeIdentifierDietaryFatPolyunsaturated", unit = "g"),
        NutrientCatalogItem(NutrientCode.sugar, hkIdentifier = "HKQuantityTypeIdentifierDietarySugar", unit = "g"),
        NutrientCatalogItem(NutrientCode.fiber, hkIdentifier = "HKQuantityTypeIdentifierDietaryFiber", unit = "g"),
        NutrientCatalogItem(NutrientCode.cholesterol, hkIdentifier = "HKQuantityTypeIdentifierDietaryCholesterol", unit = "mg"),
        NutrientCatalogItem(NutrientCode.sodium, hkIdentifier = "HKQuantityTypeIdentifierDietarySodium", unit = "mg"),
        NutrientCatalogItem(NutrientCode.potassium, hkIdentifier = "HKQuantityTypeIdentifierDietaryPotassium", unit = "mg"),
    )

    fun syncItems(includingMacros: Boolean): List<NutrientCatalogItem> = if (includingMacros) all + macros else all
}

// omitted: computedAt, replaces: daily totals of this phone go out with the health sync, which sends both with every total (WireAggregate and SentTotals in :core-sync)
