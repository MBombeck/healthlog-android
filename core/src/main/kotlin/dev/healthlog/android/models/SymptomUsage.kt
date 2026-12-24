package dev.healthlog.android.models

import java.time.Instant

/** In which order the symptoms are offered, and with which intensity a picked one begins. */
object SymptomUsage {
    /** The ones used lately first, the most used in front; the rest in the order of the server. */
    fun orderedByUse(definitions: List<SymptomDefinition>): List<SymptomDefinition> {
        fun uses(definition: SymptomDefinition) = definition.recent?.count30d ?: 0
        // sortedWith keeps the order of equals, as the place in the list does on iOS.
        val used = definitions.filter { uses(it) > 0 }.sortedWith(
            compareByDescending<SymptomDefinition> { uses(it) }.thenByDescending { it.recent?.lastOccurredDate ?: Instant.MIN },
        )
        return used + definitions.filter { uses(it) == 0 }
    }

    /** [events] stand the newest first. */
    fun latestIntensities(events: List<SymptomEvent>): Map<String, Int> {
        val latest = mutableMapOf<String, Int>()
        for (event in events) if (event.definitionId.isNotEmpty()) latest.putIfAbsent(event.definitionId, event.intensity)
        return latest
    }
}

/** What is picked for one entry: the symptoms in the order of the taps, each with its intensity. */
data class SymptomPicks(
    val picked: List<String> = emptyList(),
    val intensities: Map<String, Int> = emptyMap(),
    /** The ones that still stand on their last value. */
    val presets: Set<String> = emptySet(),
    /** An intensity chosen before the first symptom. */
    val draft: Int? = null,
) {
    fun toggle(id: String, last: Int?): SymptomPicks {
        if (id in picked) return copy(picked = picked - id)
        val next = when {
            picked.isEmpty() && draft != null -> copy(intensities = intensities + (id to draft), presets = presets - id)
            last != null && id !in intensities -> copy(intensities = intensities + (id to last), presets = presets + id)
            else -> this
        }
        return next.copy(picked = picked + id)
    }

    /** What the person sets is theirs and no longer the last value. */
    fun setIntensity(id: String, value: Int?): SymptomPicks =
        copy(presets = presets - id, intensities = if (value == null) intensities - id else intensities + (id to value))

    val isComplete: Boolean
        get() = picked.isNotEmpty() && picked.all { it in intensities }

    val holdsPreset: Boolean
        get() = picked.any { it in presets }

    /** After a save that stopped half way: what has not arrived. */
    fun keepOnly(ids: List<String>): SymptomPicks = copy(picked = picked.filter { it in ids })
}
// omitted: afterPick: gone in iOS 1.7.3
