package dev.healthlog.android.screens.cycle

/** The symptoms every server knows, in its order and its groups. */
internal object CycleSymptomCatalog {
    /** [key] goes over the wire, [labelKey] is shown. */
    data class Item(val key: String, val labelKey: String)

    data class Section(val id: String, val titleKey: String, val items: List<Item>)

    val seedSections: List<Section> = listOf(
        section("physical", "cramps", "headache", "bloating", "acne", "breast_tenderness", "fatigue", "back_pain", "insomnia"),
        section("emotional", "libido_high", "libido_low", "mood_swings"),
        section("digestive", "food_cravings", "nausea", "diarrhea", "constipation"),
    )

    private fun section(id: String, vararg keys: String) =
        Section(id, "cycle.capture.symptoms.category.$id", keys.map { Item(it, "cycle.symptom.$it") })

    val labelsByKey: Map<String, String> = seedSections.flatMap { it.items }.associate { it.key to it.labelKey }
}
