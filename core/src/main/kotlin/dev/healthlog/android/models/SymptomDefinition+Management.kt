package dev.healthlog.android.models

import dev.healthlog.android.models.cycle.CycleCustomSymptomDTO
import kotlinx.serialization.Serializable

// Adding, renaming, hiding and ordering the person's own symptoms:
// `POST /api/symptoms/definitions` and `PATCH`, `DELETE /api/symptoms/definitions/{id}`.

/** The icons a symptom may carry: the server's list, so any other name would be refused. */
object SymptomIcon {
    const val fallback = "Tag"

    val allowList: List<String> = listOf(
        "Tag", "Activity", "Heart", "HeartPulse", "Brain", "Zap", "Flame", "Snowflake", "Droplet", "CircleDot",
        "BatteryLow", "MoonStar", "PersonStanding", "Drama", "Frown", "Cookie", "Soup", "Pill", "Thermometer", "Stethoscope",
    )

    /** The same symbols the symptoms of the cycle show for these names. */
    fun systemImage(icon: String?): String = CycleCustomSymptomDTO.systemImage(forIcon = icon)
}

@Serializable
data class SymptomDefinitionCreate(val label: String, val icon: String)

/** Only what changed is sent. */
@Serializable
data class SymptomDefinitionPatch(
    val label: String? = null,
    val icon: String? = null,
    val isActive: Boolean? = null,
    val sortOrder: Int? = null,
) {
    val isEmpty: Boolean
        get() = this == SymptomDefinitionPatch()

    companion object {
        /** The edit between the stored symptom and what the sheet holds. A symptom without an icon shows the fallback, which is no edit. */
        fun between(stored: SymptomDefinition, label: String, icon: String) = SymptomDefinitionPatch(
            label = label.takeIf { it != stored.label },
            icon = icon.takeIf { it != (stored.icon ?: SymptomIcon.fallback) },
        )
    }
}

/** The order the person gives the list. */
object SymptomOrder {
    data class Change(val id: String, val sortOrder: Int)

    /**
     * The writes that move [moving] by one place among the shown symptoms: its
     * place is swapped with the neighbour's. Two with the same place cannot be
     * told apart by the server, so then the whole list is numbered anew and only
     * the places that differ are written.
     */
    fun changes(shown: List<SymptomDefinition>, moving: String, by: Int): List<Change> {
        val from = shown.indexOfFirst { it.id == moving }
        val to = from + by
        if (from < 0 || to !in shown.indices) return emptyList()
        val places = shown.map { it.sortOrder }
        if (places.zipWithNext().all { (first, second) -> first < second }) {
            return listOf(Change(id = shown[from].id, sortOrder = places[to]), Change(id = shown[to].id, sortOrder = places[from]))
        }
        val moved = shown.toMutableList()
        moved[from] = shown[to]
        moved[to] = shown[from]
        return moved.mapIndexedNotNull { index, definition ->
            if (definition.sortOrder == index) null else Change(id = definition.id, sortOrder = index)
        }
    }
}

/** Whether the record on screen lets this person define symptoms: the server asks for the right to manage the illnesses, and the own record always may. */
val AccountAccess.canManageSymptoms: Boolean
    get() = active == null || active.level == AccountAccessLevel.manage && active.allows(section = AccountAccessSection.illness, write = true)
