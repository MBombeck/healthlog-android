package dev.healthlog.android.screens.glp1

import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.SideEffectTaxonomy

/** What the picker of a side effect offers: the list of the server where it sends one, else the one of the app. */
data class SideEffectChoices(val groups: List<SideEffectTaxonomy.Group>, val noteLimit: Int) {
    constructor(taxonomy: SideEffectTaxonomy) : this(taxonomy.groups.filter { it.entries.isNotEmpty() }, taxonomy.noteMaxLength)

    constructor(builtIn: List<SideEffectKind.Category>, headacheOffered: Boolean) : this(
        builtIn.map { category ->
            SideEffectTaxonomy.Group(
                key = category.rawValue,
                label = SideEffectsLogbookSection.categoryLabel(category),
                entries = category.pickerKinds(headacheOffered).map { SideEffectTaxonomy.Entry(it.rawValue, SideEffectsLogbookSection.kindLabel(it)) },
            )
        },
        SideEffectTaxonomy.noteLimit,
    )

    val first: String
        get() = groups.firstOrNull()?.entries?.firstOrNull()?.entry ?: SideEffectKind.nausea.rawValue

    fun entry(name: String): SideEffectTaxonomy.Entry? = groups.firstNotNullOfOrNull { group -> group.entries.firstOrNull { it.entry == name } }

    /** "Something else" says nothing without a note. */
    fun needsNote(entry: String): Boolean = entry(entry)?.noteRequired == true

    fun canSave(entry: String, note: String): Boolean = !needsNote(entry) || note.isNotEmpty()

    companion object {
        fun offered(taxonomy: SideEffectTaxonomy?, builtIn: List<SideEffectKind.Category>, featureKeys: String?): SideEffectChoices =
            if (taxonomy != null && ServerFeatureKeys.isOpen(ServerFeatureKey.sideEffectTaxonomy, stored = featureKeys)) {
                SideEffectChoices(taxonomy)
            } else {
                SideEffectChoices(builtIn, headacheOffered = ServerFeatureKeys.isOpen(ServerFeatureKey.sideEffectHeadache, stored = featureKeys))
            }
    }
}
