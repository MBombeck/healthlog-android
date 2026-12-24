package dev.healthlog.android.models

import dev.healthlog.android.models.illness.IllnessEpisodeDTO
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import kotlin.math.abs
import kotlinx.serialization.Serializable

/** A field of an edit that can also be cleared. */
sealed interface SymptomFieldChange<out Value> {
    data class Set<out Value>(val value: Value) : SymptomFieldChange<Value>
    data object Clear : SymptomFieldChange<Nothing>
}

/** `PATCH /api/symptoms/events/{id}`: only what changed. */
@Serializable(with = SymptomEventPatch.Serializer::class)
data class SymptomEventPatch(
    val occurredAt: String? = null,
    val intensity: Int? = null,
    val note: SymptomFieldChange<String>? = null,
    val episodeId: SymptomFieldChange<String>? = null,
) {
    val isEmpty: Boolean
        get() = occurredAt == null && intensity == null && note == null && episodeId == null

    companion object {
        /** What differs between the entry of the server and the form. */
        fun between(original: SymptomEvent, occurredAt: Instant, intensity: Int, note: String, episodeId: String?): SymptomEventPatch {
            val originalDate = original.occurredDate
            val moved = originalDate == null || abs(originalDate.timeIntervalSince(occurredAt)) >= 1
            val trimmed = note.trimmingWhitespacesAndNewlines()
            return SymptomEventPatch(
                occurredAt = if (moved) SymptomEventCreate.wireInstant(occurredAt) else null,
                intensity = intensity.takeIf { it != original.intensity },
                note = if (trimmed == (original.note ?: "")) null else if (trimmed.isEmpty()) SymptomFieldChange.Clear else SymptomFieldChange.Set(trimmed),
                episodeId = if (episodeId == original.episodeId) null else episodeId?.let { SymptomFieldChange.Set(it) } ?: SymptomFieldChange.Clear,
            )
        }
    }

    internal object Serializer : HandWrittenCodable<SymptomEventPatch>("SymptomEventPatch") {
        override fun init(c: KeyedDecodingContainer): SymptomEventPatch = error("only sent")

        override fun encode(value: SymptomEventPatch, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.occurredAt, "occurredAt")
            c.encodeIfPresent(value.intensity, "intensity")
            encode(value.note, "note", c)
            encode(value.episodeId, "episodeId", c)
        }

        private fun encode(change: SymptomFieldChange<String>?, forKey: String, c: KeyedEncodingContainer) = when (change) {
            null -> Unit
            SymptomFieldChange.Clear -> c.encodeNil(forKey)
            is SymptomFieldChange.Set -> c.encode(change.value, forKey)
        }
    }
}

/** `POST /api/symptoms/events`. Read again from the outbox when it was written without a network. */
@Serializable
data class SymptomEventCreate(
    val definitionId: String,
    val occurredAt: String,
    val intensity: Int,
    val note: String? = null,
    val episodeId: String? = null,
) {
    constructor(definitionId: String, occurredAt: Instant, intensity: Int, note: String, episodeId: String?) : this(
        definitionId = definitionId,
        occurredAt = wireInstant(occurredAt),
        intensity = intensity,
        note = note.trimmingWhitespacesAndNewlines().ifEmpty { null },
        episodeId = episodeId,
    )

    companion object {
        /** Whole seconds: the server takes no fraction. */
        internal fun wireInstant(date: Instant): String = iso8601(date)
    }
}

/** Which episodes an occurrence may be linked to, as the server judges it: one that runs always, an ended one within its time. */
object SymptomEpisodeLink {
    fun isLinkable(episode: IllnessEpisodeDTO, at: Instant): Boolean {
        val resolvedRaw = episode.resolvedAt
        if (resolvedRaw.isNullOrEmpty()) return true
        val onset = iso8601WithFractional(episode.onsetAt) ?: return false
        val resolved = iso8601WithFractional(resolvedRaw) ?: return false
        return at in onset..resolved
    }

    /** What the picker offers, in the order of the list. The stored link of an old entry stays a choice. */
    fun options(from: List<IllnessEpisodeDTO>, at: Instant, keep: String? = null): List<IllnessEpisodeDTO> =
        from.filter { it.id == keep || isLinkable(it, at) }

    /** The choice while it is still offered. */
    fun effective(chosen: String?, options: List<IllnessEpisodeDTO>): String? = chosen?.takeIf { id -> options.any { it.id == id } }
}
