package dev.healthlog.android.stores

import dev.healthlog.android.models.RelatedLink
import java.net.URLDecoder

/**
 * Where a hit opens, read from the path the server sends with it. The path
 * decides and not the kind, so a kind the server adds later opens as soon as
 * it points at a page listed here. A path that names no page of the app has
 * none, and its hit is not shown.
 */
sealed interface RecordSearchPage {
    /** A visit, an illness, a document, a medication or a vaccination. */
    data class Record(val link: RelatedLink) : RecordSearchPage

    /** A lab marker, by its id in the catalogue or by the name on the report. */
    data class LabMarker(val id: String?, val name: String) : RecordSearchPage
    data class ImagingExam(val id: String) : RecordSearchPage
    data class Workout(val id: String) : RecordSearchPage

    /** Where the notes on the mood stand. */
    data object MoodHistory : RecordSearchPage

    /** The page of an area, for an entry without a page of its own. */
    data class Area(val place: Place) : RecordSearchPage

    enum class Place { checkups, visits, illness, documents, vaccinations, labs, imaging, measurements, seizures, cycle, mentalWellbeing, timeline }

    /** The workouts are read for the person themselves only: from the search of a shared record the entry would be looked for in the wrong one. */
    val isOwnRecordOnly: Boolean get() = this is Workout

    companion object {
        /** [title] heads the page until the record is read. */
        fun of(path: String, title: String, day: String? = null): RecordSearchPage? {
            if (!isSafePushPath(path)) return null
            val parts = path.substringBefore('#').substringBefore('?').split('/').filter { it.isNotEmpty() }
            val page = parts.firstOrNull() ?: return null
            val query = path.substringBefore('#').substringAfter('?', "").split('&').filter { it.isNotEmpty() }
                .map { decoded(it.substringBefore('=')) to decoded(it.substringAfter('=', "")) }.reversed().toMap()
            return record(page, parts, query, title, day) ?: areas[page]?.let(::Area) ?: MoodHistory.takeIf { page == "mood" }
        }

        /** `/illness/<id>`, `/documents?doc=<id>` */
        private fun record(page: String, parts: List<String>, query: Map<String, String>, title: String, day: String?): RecordSearchPage? {
            val second = if (parts.size == 2) recordID(parts[1]) else null
            fun link(kind: RelatedLink.Kind, id: String?) = id?.let { Record(RelatedLink(kind, recordID = it, label = title, date = day)) }
            return when (page) {
                "checkups", "care" -> link(RelatedLink.Kind.encounter, recordID(query["visit"]))
                "illness" -> link(RelatedLink.Kind.conditionEpisode, second)
                "documents" -> link(RelatedLink.Kind.document, recordID(query["doc"]))
                "medications" -> link(RelatedLink.Kind.medication, second)
                "vaccinations" -> link(RelatedLink.Kind.vaccination, recordID(query["dose"]))
                "imaging" -> recordID(query["exam"])?.let(::ImagingExam)
                "labs" -> if (second != null) LabMarker(second, title) else query["analyte"]?.ifEmpty { null }?.let { LabMarker(null, it) }
                "insights" -> if (parts.size == 3 && parts[1] == "workouts") recordID(parts[2])?.let(::Workout) else null
                else -> null
            }
        }

        private val areas = mapOf(
            "checkups" to Place.checkups,
            "care" to Place.visits,
            "illness" to Place.illness,
            "documents" to Place.documents,
            "vaccinations" to Place.vaccinations,
            "labs" to Place.labs,
            "imaging" to Place.imaging,
            "measurements" to Place.measurements,
            "seizures" to Place.seizures,
            "cycle" to Place.cycle,
            "mental-wellbeing" to Place.mentalWellbeing,
            "timeline" to Place.timeline,
        )

        /** A plus is a plus here, as in the address of iOS. */
        private fun decoded(part: String): String = runCatching { URLDecoder.decode(part.replace("+", "%2B"), "UTF-8") }.getOrDefault(part)

        // From `DeepLinkRoute.swift`: what every link into the app has to pass.

        private val idAllowlist = Regex("[A-Za-z0-9_-]{1,64}")

        private fun recordID(raw: String?): String? = raw?.takeIf(idAllowlist::matches)

        /** One slash in front, no second one, no backslash, no blank and no control character. */
        fun isSafePushPath(value: String): Boolean =
            value.length <= 512 && value.startsWith("/") && !value.startsWith("//") && value.none { it == '\\' || it.isWhitespace() || it.isISOControl() }
    }
}

// inlined: RecordSearchHit.page: RecordSearch.kt
// inlined: SidebarDestination: Place
// omitted: sidebarDestination: the sidebar of a wide window
