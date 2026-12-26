package dev.healthlog.android.stores

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/**
 * The answer of `POST /api/search`: groups, the best first, each with its
 * hits. The server names a record in its own words and says where it opens;
 * the app ranks, filters and rewords nothing. What it cannot read is left out
 * and the rest stays.
 */
@Serializable(with = RecordSearchAnswer.Serializer::class)
data class RecordSearchAnswer(
    val groups: List<RecordSearchGroup>,
    /** The server stopped before it had read every entry; older ones may match. */
    val isTruncated: Boolean = false,
) {
    /** Without the hits whose page a shared record cannot open. */
    val forSharedRecord: RecordSearchAnswer
        get() = copy(
            groups = groups.mapNotNull { group ->
                group.hits.filter { it.page?.isOwnRecordOnly != true }.ifEmpty { null }?.let { group.copy(hits = it) }
            },
        )

    internal object Serializer : HandWrittenCodable<RecordSearchAnswer>("RecordSearchAnswer") {
        override fun init(c: KeyedDecodingContainer): RecordSearchAnswer {
            c.requireValue("groups")
            return RecordSearchAnswer(c.decodeLossyArray<RecordSearchGroup>("groups").filter { it.hits.isNotEmpty() }, c.tryDecode<Boolean>("truncated") ?: false)
        }
    }
}

/** The hits of one kind. [hasMore]: more of it matched than was asked for. */
@Serializable(with = RecordSearchGroup.Serializer::class)
data class RecordSearchGroup(val kind: RecordSearchKind, val hits: List<RecordSearchHit>, val hasMore: Boolean = false) {
    internal object Serializer : HandWrittenCodable<RecordSearchGroup>("RecordSearchGroup") {
        override fun init(c: KeyedDecodingContainer): RecordSearchGroup {
            c.requireValue("hits")
            return RecordSearchGroup(
                RecordSearchKind(c.decode<String>("kind")),
                // A hit without a place to open would be a dead row.
                c.decodeLossyArray<RecordSearchHit>("hits").filter { it.page != null },
                c.tryDecode<Boolean>("more") ?: false,
            )
        }
    }
}

/** `decode` of a list that has to be there. */
private fun KeyedDecodingContainer.requireValue(key: String) = require(contains(key) && !decodeNil(key)) { "no $key" }

/** What a hit is. An open set: one without a name here keeps its hits as long as their path leads somewhere. */
data class RecordSearchKind(val rawValue: String) {
    companion object {
        val visit = RecordSearchKind("visit")
        val condition = RecordSearchKind("condition")
        val document = RecordSearchKind("document")
        val vaccination = RecordSearchKind("vaccination")
        val lab = RecordSearchKind("lab")
        val imaging = RecordSearchKind("imaging")
        val medication = RecordSearchKind("medication")
        val symptom = RecordSearchKind("symptom")
        val workout = RecordSearchKind("workout")
        val note = RecordSearchKind("note")
    }
}

/** One record that matched. */
@Serializable(with = RecordSearchHit.Serializer::class)
data class RecordSearchHit(
    /** Unique within one answer. */
    val id: String,
    val kind: RecordSearchKind,
    /** The name of the record. Null when its kind has to name it. */
    val title: RecordSearchText?,
    /** Short facts beside the name: a practice, a body site, a dose. */
    val context: List<RecordSearchText> = emptyList(),
    /** The part of the text the word was found in. */
    val snippet: RecordSearchText? = null,
    /** `YYYY-MM-DD`. */
    val day: String? = null,
    /** The page of the web app that opens it; [page] reads it. */
    val path: String,
    /** For a note, the entry it was written on: `mood`, `measurement`, `illness`. */
    val source: String? = null,
) {
    /** The page the hit opens. Null when the app has none for it. */
    val page: RecordSearchPage? = RecordSearchPage.of(path, title?.text.orEmpty(), day)

    internal object Serializer : HandWrittenCodable<RecordSearchHit>("RecordSearchHit") {
        override fun init(c: KeyedDecodingContainer) = RecordSearchHit(
            id = c.decode<String>("id"),
            kind = RecordSearchKind(c.decode<String>("kind")),
            path = c.decode<String>("path"),
            title = c.tryDecode<RecordSearchText>("title"),
            context = tryOrNull { c.decodeLossyArray<RecordSearchText>("context") }.orEmpty(),
            snippet = c.tryDecode<RecordSearchText>("snippet"),
            day = c.tryDecode<String>("day"),
            source = c.tryDecode<String>("source"),
        )
    }
}

/** Text with the places a word matched, half open. The server counts in UTF-16 units, as Kotlin does. */
@ConsistentCopyVisibility
@Serializable(with = RecordSearchText.Serializer::class)
data class RecordSearchText private constructor(val text: String, val marks: List<IntRange>) {
    val isMarked: Boolean get() = marks.isNotEmpty()

    /** From shortly before the first match, so it stands in view on a line that is cut at its end. Cut at a word, with "…". */
    fun startingNearMatch(lead: Int = 12): RecordSearchText {
        val match = marks.firstOrNull()?.first ?: return this
        if (match <= lead) return this
        val gap = text.substring(match - lead, match).indexOf(' ')
        val start = if (gap < 0) match else match - lead + gap + 1
        return RecordSearchText("…" + text.substring(start), marks.map { it.first - start + 1..it.last - start + 1 })
    }

    companion object {
        /** [marks] as pairs of start and end. One past the end, or an empty one, marks nothing. */
        fun of(text: String, vararg marks: Pair<Int, Int>): RecordSearchText =
            RecordSearchText(text, marks.filter { (from, to) -> from >= 0 && from < to && to <= text.length }.map { (from, to) -> from until to })
    }

    internal object Serializer : HandWrittenCodable<RecordSearchText>("RecordSearchText") {
        override fun init(c: KeyedDecodingContainer): RecordSearchText {
            val marks = c.tryDecode<List<List<Int>>>("marks").orEmpty().filter { it.size == 2 }.map { it[0] to it[1] }
            return of(c.decode<String>("text"), *marks.toTypedArray())
        }
    }
}

// inlined: emphasised: RecordSearchSections.kt
// inlined: RecordSearchLossy: decodeLossyArray
