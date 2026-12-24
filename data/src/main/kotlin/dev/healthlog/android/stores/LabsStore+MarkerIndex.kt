package dev.healthlog.android.stores

import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.LabOverviewCategory
import dev.healthlog.android.models.labs.LabOverviewResponse
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.models.labs.LabsListLayout
import dev.healthlog.android.util.localizedCaseInsensitiveOrder
import java.util.Locale

// The list as the page reads it: one entry per marker, under the categories of
// the server when it sends them, else flat and by name. Nothing here makes up
// a category, its order or its status.

data class MarkerIndexEntry(
    /** The key of the overview, or the name in lower case without one. */
    val id: String,
    /** By this name the page of the marker filters. */
    val analyte: String,
    val name: String,
    val biomarkerId: String?,
    val latest: LabResultDTO,
    val count: Int,
    /** The newest values, the oldest first, null for one in words. */
    val trend: List<Double?> = emptyList(),
)

val LabsStore.markerIndex: List<MarkerIndexEntry>
    get() = markerList.index

/** Built once per set of inputs. Reading all four here keeps the page informed of each. */
private val LabsStore.markerList: LabsMarkerMemo.MarkerList
    get() {
        val inputs = LabsMarkerMemo.Inputs(labs = labs, biomarkers = biomarkers, overview = markerOverview, layout = listLayout)
        markerMemo.list?.takeIf { it.inputs == inputs }?.let { return it }
        val index = buildMarkerIndex()
        val grouped = markerOverview?.grouped ?: false
        val list = LabsMarkerMemo.MarkerList(
            inputs = inputs,
            index = index,
            sections = LabMarkerSections.build(
                entries = index,
                categories = markerOverview?.categories.orEmpty(),
                grouped = listLayout?.groups(overviewGrouped = grouped) ?: grouped,
            ),
        )
        markerMemo.list = list
        markerMemo.builds += 1
        return list
    }

internal val LabsStore.markerListBuildCount: Int
    get() = markerMemo.builds

private val byName: Comparator<MarkerIndexEntry>
    get() = compareBy(localizedCaseInsensitiveOrder()) { it.name }

private fun LabsStore.buildMarkerIndex(): List<MarkerIndexEntry> {
    val names = biomarkers.asReversed().associate { it.id to it.name }
    val catalogName = { id: String? -> id?.let { names[it] } }
    val entries = markerOverview?.markers?.mapNotNull { marker ->
        val analyte = marker.latest.analyte.ifEmpty { return@mapNotNull null }
        val biomarkerId = marker.biomarkerId ?: marker.latest.biomarkerId
        MarkerIndexEntry(
            id = marker.key,
            analyte = analyte,
            name = catalogName(biomarkerId)?.ifEmpty { null } ?: analyte,
            biomarkerId = biomarkerId,
            latest = marker.latest,
            count = marker.count,
            trend = marker.trend,
        )
    } ?: pageEntries(catalogName)
    return entries.sortedWith(byName)
}

val LabsStore.markerSections: List<LabMarkerSection>
    get() = markerList.sections

/** Old readings without a name. They have no page and stand in the list themselves. */
val LabsStore.blankAnalyteRows: List<LabResultDTO>
    get() = labs.filter { it.analyte.isEmpty() }

/** All readings, the newest first. The texts of the server sort like the times they name. */
val LabsStore.sortedByDate: List<LabResultDTO>
    get() {
        val source = labs
        markerMemo.byDate?.takeIf { it.source == source }?.let { return it.rows }
        val rows = source.sortedByDescending { it.takenAt }
        markerMemo.byDate = LabsMarkerMemo.ByDate(source, rows)
        return rows
    }

/** The newest reading per name on the loaded page. "GGT" and "ggt" are one; the first spelling stays. */
private fun LabsStore.pageEntries(catalogName: (String?) -> String?): List<MarkerIndexEntry> =
    labs.filter { it.analyte.isNotEmpty() }.groupBy { it.analyte.lowercase(Locale.ROOT) }.map { (key, rows) ->
        val latest = rows.first()
        val biomarkerId = rows.firstNotNullOfOrNull { it.biomarkerId }
        MarkerIndexEntry(
            id = key,
            analyte = latest.analyte,
            name = catalogName(biomarkerId)?.ifEmpty { null } ?: latest.analyte,
            biomarkerId = biomarkerId,
            latest = latest,
            count = rows.size,
        )
    }

/** A category and its markers, or the whole list without a heading. */
data class LabMarkerSection(
    val id: String,
    /** As the server sent it. Null without a heading. */
    val title: String?,
    val entries: List<MarkerIndexEntry>,
    val status: LabRangeStatus? = null,
)

object LabMarkerSections {
    const val flatID = "labs.flat"

    /** Markers no category names. Not expected; they are shown rather than dropped. */
    const val unlistedID = "labs.unlisted"

    /** [entries] come sorted by name. Categories keep the order of the server; empty ones are left out. */
    fun build(entries: List<MarkerIndexEntry>, categories: List<LabOverviewCategory>, grouped: Boolean): List<LabMarkerSection> {
        if (entries.isEmpty()) return emptyList()
        if (!grouped || categories.isEmpty()) return listOf(LabMarkerSection(id = flatID, title = null, entries = entries))
        val byKey = entries.asReversed().associateBy { it.id }
        val placed = mutableSetOf<String>()
        val sections = mutableListOf<LabMarkerSection>()
        for (category in categories) {
            val members = category.markerKeys.mapNotNull { byKey[it] }.filter { placed.add(it.id) }.sortedWith(byName)
            if (members.isEmpty()) continue
            sections += LabMarkerSection(id = category.key, title = category.label, entries = members, status = category.status)
        }
        val unlisted = entries.filter { it.id !in placed }
        if (unlisted.isNotEmpty()) sections += LabMarkerSection(id = unlistedID, title = null, entries = unlisted)
        return sections
    }
}

object LabGroupsOpen {
    /** What was opened or closed by hand stays so. Else the choice of the person decides, and without one everything is open. */
    fun isOpen(section: LabMarkerSection, layout: LabsListLayout?, toggled: Map<String, Boolean>): Boolean {
        toggled[section.id]?.let { return it }
        if (layout == null || section.title == null) return true
        return layout.startsOpen(status = section.status ?: LabRangeStatus.unknown)
    }
}

internal class LabsMarkerMemo {
    data class Inputs(
        val labs: List<LabResultDTO>,
        val biomarkers: List<BiomarkerDTO>,
        val overview: LabOverviewResponse?,
        val layout: LabsListLayout?,
    )

    class MarkerList(val inputs: Inputs, val index: List<MarkerIndexEntry>, val sections: List<LabMarkerSection>)

    class ByDate(val source: List<LabResultDTO>, val rows: List<LabResultDTO>)

    var list: MarkerList? = null
    var byDate: ByDate? = null
    var builds = 0
}


/**
 * Which marker of the list a single reading belongs to, so the list by time
 * leads to the same history as the list by type. Made once for each drawing of
 * the list, then one look for each row.
 */
class LabReadingMarkers(entries: List<MarkerIndexEntry>) {
    private val byBiomarker = mutableMapOf<String, String>()
    private val byUnlinkedAnalyte = mutableMapOf<String, String>()
    private val byAnalyte = mutableMapOf<String, String>()

    init {
        for (entry in entries) {
            val analyte = entry.analyte.lowercase()
            if (entry.biomarkerId != null) byBiomarker.putIfAbsent(entry.biomarkerId, entry.id) else byUnlinkedAnalyte.putIfAbsent(analyte, entry.id)
            byAnalyte.putIfAbsent(analyte, entry.id)
        }
    }

    /**
     * Its marker of the catalogue, else the one of the same name without a link,
     * else any of that name. Null for a reading without a name or of a marker the
     * list does not hold.
     */
    fun entryID(`for`: LabResultDTO): String? {
        `for`.biomarkerId?.let { byBiomarker[it] }?.let { return it }
        val analyte = `for`.analyte.lowercase()
        if (analyte.isEmpty()) return null
        return byUnlinkedAnalyte[analyte] ?: byAnalyte[analyte]
    }

    /**
     * The reading the list by time marks beside the history of [markerID]: the
     * one that was tapped while it still belongs to that marker, else its newest.
     */
    fun highlightedReading(tapped: String?, markerID: String?, rows: List<LabResultDTO>): String? {
        if (markerID == null) return null
        if (tapped != null && rows.firstOrNull { it.id == tapped }?.let(::entryID) == markerID) return tapped
        return rows.firstOrNull { entryID(it) == markerID }?.id
    }
}

// omitted: resolvedEntry: the marker beside the list on a wide window, with the page
// inlined: List: LabsMarkerMemo.MarkerList, the name is Kotlin's own
