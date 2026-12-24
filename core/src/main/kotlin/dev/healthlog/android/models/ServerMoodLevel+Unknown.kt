package dev.healthlog.android.models

import kotlinx.serialization.SerializationException
import kotlinx.serialization.encoding.Encoder

/** A new level of the server costs an entry its score, never the list its place. */
internal object ServerMoodLevelSerializer :
    TolerantServerEnum<ServerMoodLevel>(ServerMoodLevel.serverCases, unknownFallback = ServerMoodLevel.unknown, wireVocabulary = "mood level") {
    /** Refuses to send [ServerMoodLevel.unknown]: the server would store a level nobody chose. */
    override fun serialize(encoder: Encoder, value: ServerMoodLevel) {
        if (value == ServerMoodLevel.unknown) {
            throw SerializationException("ServerMoodLevel.unknown is a decode-only sentinel and must never be sent.")
        }
        super.serialize(encoder, value)
    }
}

/** Every level the server can send. Pickers offer these. */
val ServerMoodLevel.Companion.serverCases: List<ServerMoodLevel>
    get() = ServerMoodLevel.entries.filter { it != ServerMoodLevel.unknown }

/** An entry together with its level. */
data class ScoredMood(val entry: MoodEntry, val score: Int)

/** The entries whose level has a name, in the order they came. Anything that calculates starts here. */
fun MoodEntry.Companion.scored(entries: List<MoodEntry>): List<ScoredMood> = entries.mapNotNull { entry -> entry.score?.let { ScoredMood(entry, it) } }

/** The newest entry with a level: what a place for a single mood shows. */
fun MoodEntry.Companion.latestNameable(entries: List<MoodEntry>): ScoredMood? = scored(entries).maxByOrNull { it.entry.recordedAt }

/** Null when no entry has a level. */
fun MoodEntry.Companion.averageScore(of: List<MoodEntry>): Double? = scored(of).takeIf { it.isNotEmpty() }?.map { it.score.toDouble() }?.average()
// omitted: vocabulary, consequence: the tolerant serializer logs an unknown word
