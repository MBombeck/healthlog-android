package dev.healthlog.android.stores

import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.BiomarkerMergeResult
import dev.healthlog.android.models.labs.BiomarkerPatch
import dev.healthlog.android.models.labs.BiomarkerUnitFactor
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.models.labs.LabsRefusal
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.util.Locale

// MARK: - Merge

/** What the merge would do. Null after a failure, with the sentence in `lastError`. */
suspend fun LabsStore.previewMerge(into: String, sources: List<String>): BiomarkerMergeResult? =
    runBiomarkerMerge(into, sources = sources, dryRun = true)

/** Nothing takes it back. From then on the sources lead to the marker that stayed. */
suspend fun LabsStore.merge(into: String, sources: List<String>): BiomarkerMergeResult? {
    val result = runBiomarkerMerge(into, sources = sources, dryRun = false)
    if (result != null) load()
    return result
}

internal fun LabsStore.recordMerge(into: String, sources: List<String>) {
    mergedMarkerRedirects = mergedMarkerRedirects + sources.associateWith { into }
}

/** A write to a marker that was merged elsewhere says where it went. */
internal fun LabsStore.noteMergedMarker(error: Throwable, oldId: String) {
    val target = LabsRefusal.mergedTarget(of = error)?.takeIf { it != oldId } ?: return
    mergedMarkerRedirects = mergedMarkerRedirects + (oldId to target)
}

/** The marker to show for [marker]: the one it went into, else its entry of now, else itself. */
fun LabsStore.resolvedBiomarker(marker: BiomarkerDTO): BiomarkerDTO {
    var id = marker.id
    val seen = mutableSetOf(id)
    while (true) {
        val next = mergedMarkerRedirects[id] ?: break
        if (!seen.add(next)) break
        id = next
    }
    return biomarkers.firstOrNull { it.id == id } ?: marker
}

// MARK: - Aliases

/** The whole list. A spelling that belongs to another marker is refused with a sentence of its own. */
suspend fun LabsStore.setAliases(aliases: List<String>, `for`: String): Boolean =
    updateBiomarker(id = `for`, BiomarkerPatch(aliases = LabsStore.cleanAliases(aliases)))

internal val LabsStore.Companion.maxAliases: Int
    get() = 50

/** Trimmed, without blanks and repetitions. */
fun LabsStore.Companion.cleanAliases(aliases: List<String>): List<String> =
    aliases.map { it.trimmingWhitespacesAndNewlines() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase(Locale.ROOT) }.take(maxAliases)

// MARK: - Further units

/** [into] is the unit the factors point into, as the person saw it. */
suspend fun LabsStore.setUnits(units: List<BiomarkerUnitFactor>, `for`: String, into: String? = null): Boolean =
    updateBiomarker(id = `for`, BiomarkerPatch(units = units.take(BiomarkerUnitFactor.limit), numbersUnit = into?.let(LabUnit::ofNumbers)))
