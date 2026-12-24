package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

/** The levels of the server, worst first. */
@Serializable(with = ServerMoodLevelSerializer::class)
enum class ServerMoodLevel(override val rawValue: String) : RawRepresentable {
    lousy("LAUSIG"),
    bad("SCHLECHT"),
    okay("OKAY"),
    good("GUT"),
    great("SUPER_GUT"),

    /** Only ever read: a level this build cannot name. */
    unknown("__UNKNOWN__"),
    ;

    /** 1 to 5, null for [unknown]. A default here would invent a mood. */
    val score: Int?
        get() = when (this) {
            lousy -> 1
            bad -> 2
            okay -> 3
            good -> 4
            great -> 5
            unknown -> null
        }

    companion object {
        /** Swift: `init(score:)`. */
        fun of(score: Int): ServerMoodLevel = when (score.coerceIn(1, 5)) {
            1 -> lousy
            2 -> bad
            3 -> okay
            4 -> good
            else -> great
        }
    }
}

/** One check-in. A note once travelled as a tag "note:…"; it is read from there and never written that way. */
@Serializable(with = MoodEntry.Serializer::class)
data class MoodEntry(
    val id: String,
    val mood: ServerMoodLevel,
    val tags: List<String>,
    /** The keys of the structured tags. */
    val tagKeys: List<String> = emptyList(),
    val moodLoggedAt: Instant,
    val source: String? = null,
    val note: String? = null,
    /** The factors with their score, as the server gives them back. */
    val ratedFactors: List<RatedFactorOutput> = emptyList(),
    /** Keys the server left out of this write; the entry itself is saved. */
    val droppedTagKeys: List<String> = emptyList(),
    val droppedFactorKeys: List<String> = emptyList(),
    /** The sample of an entry that came from the health data of the phone. */
    val externalId: String? = null,
) {
    /** An entry made here. */
    constructor(id: String, recordedAt: Instant, score: Int, tags: List<String> = emptyList(), tagKeys: List<String> = emptyList(), note: String? = null) : this(
        id = id,
        mood = ServerMoodLevel.of(score = score),
        tags = withoutNotes(tags),
        tagKeys = tagKeys,
        moodLoggedAt = recordedAt,
        source = "MANUAL",
        note = note ?: legacyNote(tags),
    )

    /** The tags first, then the factors. */
    val droppedKeys: List<String>
        get() = droppedTagKeys + droppedFactorKeys

    /** Null for a level this build cannot name. */
    val score: Int?
        get() = mood.score
    val recordedAt: Instant
        get() = moodLoggedAt

    internal object Serializer : HandWrittenCodable<MoodEntry>("MoodEntry") {
        override fun init(c: KeyedDecodingContainer): MoodEntry {
            val rawTags = c.decodeIfPresent<List<String>>("tags").orEmpty()
            return MoodEntry(
                id = c.decode<String>("id"),
                mood = c.decode<ServerMoodLevel>("mood"),
                tags = withoutNotes(rawTags),
                tagKeys = c.decodeIfPresent<List<String>>("tagKeys").orEmpty(),
                moodLoggedAt = c.decodeDate("moodLoggedAt"),
                source = c.decodeIfPresent<String>("source"),
                note = c.decodeIfPresent<String>("note") ?: legacyNote(rawTags),
                ratedFactors = c.decodeIfPresent<List<RatedFactorOutput>>("ratedFactors").orEmpty(),
                // Missing, null or broken all mean that nothing was left out.
                droppedTagKeys = tryOrNull { c.decodeIfPresent<List<String>>("droppedTagKeys") }.orEmpty(),
                droppedFactorKeys = tryOrNull { c.decodeIfPresent<List<String>>("droppedFactorKeys") }.orEmpty(),
                externalId = tryOrNull { c.decodeIfPresent<String>("externalId") },
            )
        }

        override fun encode(value: MoodEntry, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encode(value.mood, "mood")
            c.encode(value.tags, "tags")
            if (value.tagKeys.isNotEmpty()) c.encode(value.tagKeys, "tagKeys")
            c.encodeDate(value.moodLoggedAt, "moodLoggedAt")
            c.encodeIfPresent(value.source, "source")
            c.encodeIfPresent(value.note, "note")
            if (value.ratedFactors.isNotEmpty()) c.encode(value.ratedFactors, "ratedFactors")
            if (value.droppedTagKeys.isNotEmpty()) c.encode(value.droppedTagKeys, "droppedTagKeys")
            if (value.droppedFactorKeys.isNotEmpty()) c.encode(value.droppedFactorKeys, "droppedFactorKeys")
            c.encodeIfPresent(value.externalId, "externalId")
        }
    }

    companion object {
        private const val notePrefix = "note:"

        private fun withoutNotes(tags: List<String>) = tags.filter { !it.startsWith(notePrefix) }

        private fun legacyNote(tags: List<String>) = tags.firstOrNull { it.startsWith(notePrefix) }?.replace(notePrefix, "")
    }
}

/** A factor and its score, read back with the entry. */
@Serializable
data class RatedFactorOutput(val key: String, val rating: Int) {
    val id: String
        get() = key
}

/** A factor and its score, on the way to the server. */
@Serializable
data class RatedFactorInput(val key: String, val rating: Int)

/** The body of an edit. Everything is optional; what is missing stays as it is. */
@Serializable(with = MoodEntryPatch.Serializer::class)
data class MoodEntryPatch(
    val mood: ServerMoodLevel? = null,
    val tags: List<String>? = null,
    val tagKeys: List<String>? = null,
    val ratedFactors: List<RatedFactorInput>? = null,
    val moodLoggedAt: WireDate? = null,
    val note: String? = null,
    /** Sends `note: null`, which removes the note. A missing note leaves it. */
    val clearsNote: Boolean = false,
) {
    internal object Serializer : HandWrittenCodable<MoodEntryPatch>("MoodEntryPatch") {
        override fun init(c: KeyedDecodingContainer) = MoodEntryPatch(
            mood = c.decodeIfPresent<ServerMoodLevel>("mood"),
            tags = c.decodeIfPresent<List<String>>("tags"),
            tagKeys = c.decodeIfPresent<List<String>>("tagKeys"),
            ratedFactors = c.decodeIfPresent<List<RatedFactorInput>>("ratedFactors"),
            moodLoggedAt = c.decodeDateIfPresent("moodLoggedAt"),
            note = c.decodeIfPresent<String>("note"),
            // A stored row: an explicit null is the clearing somebody asked for.
            clearsNote = c.contains("note") && c.decodeNil("note"),
        )

        override fun encode(value: MoodEntryPatch, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.mood, "mood")
            c.encodeIfPresent(value.tags, "tags")
            c.encodeIfPresent(value.tagKeys, "tagKeys")
            if (!value.ratedFactors.isNullOrEmpty()) c.encode(value.ratedFactors, "ratedFactors")
            value.moodLoggedAt?.let { c.encodeDate(it, "moodLoggedAt") }
            if (value.clearsNote) c.encodeNil("note") else c.encodeIfPresent(value.note, "note")
        }
    }

    companion object {
        /** Swift: the `init` with the fields as the form has them. */
        fun of(
            score: Int? = null,
            tags: List<String>? = null,
            tagKeys: List<String>? = null,
            ratedFactors: List<RatedFactorInput>? = null,
            recordedAt: Instant? = null,
            note: String? = null,
            clearsNote: Boolean = false,
        ) = MoodEntryPatch(
            mood = score?.let { ServerMoodLevel.of(score = it) },
            tags = tags,
            tagKeys = tagKeys,
            ratedFactors = ratedFactors,
            moodLoggedAt = recordedAt,
            note = note,
            clearsNote = clearsNote && note == null,
        )
    }
}
