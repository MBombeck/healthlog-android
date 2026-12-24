package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

// What a person noted about a symptom of their own (`/api/symptoms/events`)
// and the symptoms they defined (`/api/symptoms/definitions`). An occurrence
// belongs to an episode only through `episodeId`, never because its time lies
// inside it.

@Serializable(with = SymptomEvent.Serializer::class)
data class SymptomEvent(
    val id: String,
    val definitionId: String,
    val occurredAt: String,
    /** 0 to 10. */
    val intensity: Int,
    val note: String?,
    val episodeId: String?,
    val doseOffset: DayDoseOffset? = null,
) {
    /** Null when the server sent something unreadable. */
    val occurredDate: Instant?
        get() = iso8601WithFractional(occurredAt)

    companion object {
        val intensityRange = 0..10
    }

    internal object Serializer : HandWrittenCodable<SymptomEvent>("SymptomEvent") {
        override fun init(c: KeyedDecodingContainer) = SymptomEvent(
            id = c.decodeIfPresent<String>("id") ?: "",
            definitionId = c.decodeIfPresent<String>("definitionId") ?: "",
            occurredAt = c.decodeIfPresent<String>("occurredAt") ?: "",
            intensity = c.decodeIfPresent<Int>("intensity") ?: 0,
            note = c.decodeIfPresent<String>("note"),
            episodeId = c.decodeIfPresent<String>("episodeId"),
            // What cannot be read costs the offset, never the row.
            doseOffset = tryOrNull { c.decodeIfPresent<DayDoseOffset>("doseOffset") },
        )
    }
}

/** The newest first. */
@Serializable(with = SymptomEventPage.Serializer::class)
data class SymptomEventPage(val events: List<SymptomEvent>, val hasMore: Boolean) {
    internal object Serializer : HandWrittenCodable<SymptomEventPage>("SymptomEventPage") {
        override fun init(c: KeyedDecodingContainer) =
            SymptomEventPage(events = c.decodeIfPresent<List<SymptomEvent>>("events") ?: emptyList(), hasMore = c.decodeIfPresent<Boolean>("hasMore") ?: false)
    }
}

/** A symptom the person defined. [label] is theirs; null when the server could not open it. */
@Serializable(with = SymptomDefinition.Serializer::class)
data class SymptomDefinition(
    val id: String,
    val label: String?,
    val sortOrder: Int = 0,
    val isActive: Boolean = true,
    val recent: SymptomRecentUse? = null,
    /** The name of the icon in the server's list; null for none. */
    val icon: String? = null,
    /** The code of a symptom the health store brought in (`FEVER`); null for one the person named. */
    val code: String? = null,
) {
    val isBuiltIn: Boolean
        get() = code != null

    internal object Serializer : HandWrittenCodable<SymptomDefinition>("SymptomDefinition") {
        override fun init(c: KeyedDecodingContainer) = SymptomDefinition(
            id = c.decodeIfPresent<String>("id") ?: "",
            label = c.decodeIfPresent<String>("label"),
            sortOrder = c.decodeIfPresent<Int>("sortOrder") ?: 0,
            isActive = c.decodeIfPresent<Boolean>("isActive") ?: true,
            recent = tryOrNull { c.decodeIfPresent<SymptomRecentUse>("recent") },
            icon = tryOrNull { c.decodeIfPresent<String>("icon") },
            code = tryOrNull { c.decodeIfPresent<String>("code") },
        )
    }
}

/** How a symptom was used in the last thirty days. */
@Serializable(with = SymptomRecentUse.Serializer::class)
data class SymptomRecentUse(
    val count30d: Int,
    /** Over all time, null for never. */
    val lastOccurredAt: String?,
) {
    val lastOccurredDate: Instant?
        get() = lastOccurredAt?.let(::iso8601WithFractional)

    internal object Serializer : HandWrittenCodable<SymptomRecentUse>("SymptomRecentUse") {
        override fun init(c: KeyedDecodingContainer) = SymptomRecentUse(
            count30d = tryOrNull { c.decodeIfPresent<Int>("count30d") } ?: 0,
            lastOccurredAt = tryOrNull { c.decodeIfPresent<String>("lastOccurredAt") },
        )
    }
}

/** The defined symptoms in their order, and how many there may be. */
@Serializable(with = SymptomDefinitionList.Serializer::class)
data class SymptomDefinitionList(val definitions: List<SymptomDefinition>, val limit: Int) {
    companion object {
        /** Of every server that does not name one. */
        const val legacyLimit = 8
    }

    internal object Serializer : HandWrittenCodable<SymptomDefinitionList>("SymptomDefinitionList") {
        override fun init(c: KeyedDecodingContainer) = SymptomDefinitionList(
            definitions = c.decodeIfPresent<List<SymptomDefinition>>("definitions") ?: emptyList(),
            limit = tryOrNull { c.decodeIfPresent<Int>("limit") }?.takeIf { it > 0 } ?: legacyLimit,
        )
    }
}
