package dev.healthlog.android.screens.medications

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.repositories.MedicationCustomCategory
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.categoryLabelLimit
import dev.healthlog.android.repositories.categoryLimitReachedCode
import dev.healthlog.android.repositories.createCategory
import dev.healthlog.android.repositories.customCategories
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.prefixCharacters
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.isActive

/**
 * What the category row of both forms stands on: a built-in category, one of
 * the person's own, one this app does not know, or a new one still to be named.
 * Two are the same by their value, whatever word they were read with.
 */
class MedicationCategoryPick(
    /** The value a medication carries (`VITAMIN`, `custom:<uuid>`). */
    val wire: String,
    /** The row's word, null for a built-in category, which has one in the catalogue. */
    private val label: String?,
) {
    constructor(option: MedicationCategoryOption) : this(wire = option.wireValue, label = null)

    constructor(category: MedicationCustomCategory) : this(wire = category.key, label = category.label)

    val builtIn: MedicationCategoryOption?
        get() = MedicationCategoryOption.entries.fromRawValue(wire)

    val displayName: String
        get() = if (this == new) localized("medications.category.new") else builtIn?.displayName ?: label ?: MedicationCard.localizedCategory(wire, label = null)

    override fun equals(other: Any?): Boolean = other is MedicationCategoryPick && wire == other.wire

    override fun hashCode(): Int = wire.hashCode()

    companion object {
        val other = MedicationCategoryPick(MedicationCategoryOption.other)

        /** "New category": the name is asked for under the row. */
        val new = MedicationCategoryPick(wire = "", label = null)

        /** `init(_:stored:)`: the category as the medication has it. */
        fun of(state: EditMedicationFormState, stored: String?): MedicationCategoryPick =
            state.category?.let { MedicationCategoryPick(it) }
                ?: MedicationCategoryPick(wire = stored ?: MedicationCategoryOption.other.wireValue, label = state.unknownCategoryLabel)

        /**
         * The choice from top to bottom: the built-in ones, the person's own that
         * are not hidden, the way to a new one. The one the medication has always
         * stands in it, so opening the form never changes it. [own] is null until
         * the server answered, or for one without own categories: then none is
         * offered, and no new one.
         */
        fun options(own: List<MedicationCustomCategory>?, current: MedicationCategoryPick): List<MedicationCategoryPick> = buildList {
            MedicationCategoryOption.entries.forEach { add(MedicationCategoryPick(it)) }
            own.orEmpty().filter { it.isActive }.forEach { add(MedicationCategoryPick(it)) }
            if (current != new && current !in this) add(current)
            if (own != null) add(new)
        }

        /** The name to add, trimmed and within the server's limit; null for none. */
        fun name(raw: String): String? {
            val trimmed = raw.trimmingWhitespacesAndNewlines()
            return trimmed.takeIf { it.isNotEmpty() && it.prefixCharacters(MedicationsRepository.categoryLabelLimit) == it }
        }
    }
}

/** The person's own categories while a form is open, and the one being added. */
class MedicationCategoriesModel {
    /** Null until read, and with a server that has none. */
    var own: List<MedicationCustomCategory>? by mutableStateOf(null)
        private set

    /** The name typed for [MedicationCategoryPick.new]. */
    var newName by mutableStateOf("")

    suspend fun load(repo: MedicationsRepository?) {
        if (own != null || repo == null) return
        own = tryOrNull { repo.customCategories() }
    }

    /** Whether the form may be saved with this choice. */
    fun isValid(pick: MedicationCategoryPick): Boolean = pick != MedicationCategoryPick.new || MedicationCategoryPick.name(newName) != null

    /**
     * The category to save; a new one is added on the server first. A name the
     * person already uses takes that category instead of a second one, also a
     * hidden one. Throws the server's refusal.
     */
    suspend fun resolve(pick: MedicationCategoryPick, repo: MedicationsRepository?): MedicationCategoryPick {
        if (pick != MedicationCategoryPick.new) return pick
        val name = MedicationCategoryPick.name(newName) ?: return pick
        own?.firstOrNull { it.label.equals(name, ignoreCase = true) }?.let { return MedicationCategoryPick(it) }
        if (repo == null) throw HLError.NotPersisted("category")
        val created = repo.createCategory(label = name)
        own = own.orEmpty() + created
        return MedicationCategoryPick(created)
    }

    companion object {
        /** The error under the form. Nothing is queued here, so a lost connection says "not saved" and not that it will be sent. */
        fun shown(error: Exception): HLError = when {
            error is HLError.Server && error.code == MedicationsRepository.categoryLimitReachedCode ->
                HLError.Server(status = error.status, code = error.code, message = localized("medications.category.limitReached"))
            error is HLError.Network || error is HLError.Offline || error is HLError.IdempotencyReplayInFlight -> HLError.NotPersisted("category")
            error is HLError -> error
            else -> HLError.NotPersisted("category")
        }
    }
}
