package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/** Every source and every channel in one list, set up or not. A row nobody can read is left out. */
@Serializable(with = IntegrationOverview.Serializer::class)
data class IntegrationOverview(val items: List<IntegrationOverviewItem>) {
    fun setUp(group: IntegrationOverviewItem.Group): List<IntegrationOverviewItem> = items.filter { it.setUp && it.knownGroup == group }

    /** What could still be connected. The channel of this app is not something a person sets up. */
    val addable: List<IntegrationOverviewItem>
        get() = items.filter { !it.setUp && it.offered && it.knownGroup != null && it.key != "apns" }

    fun item(key: String): IntegrationOverviewItem? = items.firstOrNull { it.key == key }

    internal object Serializer : HandWrittenCodable<IntegrationOverview>("IntegrationOverview") {
        override fun init(c: KeyedDecodingContainer): IntegrationOverview {
            // A missing list is another answer, and the page then shows the single services.
            if (!c.contains("items") || c.decodeNil("items")) throw SerializationException("No items")
            return IntegrationOverview(c.decodeLossyArray<IntegrationOverviewItem>("items"))
        }
    }
}

@Serializable(with = IntegrationOverviewItem.Serializer::class)
data class IntegrationOverviewItem(
    val key: String,
    val group: String,
    val setUp: Boolean,
    val status: String? = null,
    val reason: String? = null,
    val lastAt: Instant? = null,
    val offered: Boolean = true,
    val setupNote: String? = null,
) {
    val id: String
        get() = key

    enum class Group(override val rawValue: String) : RawRepresentable {
        source("source"),
        channel("channel"),
    }

    enum class Status(override val rawValue: String) : RawRepresentable {
        active("active"),
        error("error"),
        off("off"),
    }

    val knownGroup: Group?
        get() = Group.entries.fromRawValue(group)
    val knownStatus: Status?
        get() = Status.entries.fromRawValue(status)

    internal object Serializer : HandWrittenCodable<IntegrationOverviewItem>("IntegrationOverviewItem") {
        override fun init(c: KeyedDecodingContainer) = IntegrationOverviewItem(
            key = c.decode<String>("key"),
            group = tryOrNull { c.decode<String>("group") }.orEmpty(),
            setUp = tryOrNull { c.decode<Boolean>("setUp") } ?: false,
            status = tryOrNull { c.decodeIfPresent<String>("status") },
            reason = tryOrNull { c.decodeIfPresent<String>("reason") },
            lastAt = tryOrNull { c.decodeDateIfPresent("lastAt") },
            offered = tryOrNull { c.decode<Boolean>("offered") } ?: false,
            setupNote = tryOrNull { c.decodeIfPresent<String>("setupNote") },
        )
    }
}

// inlined: FailableItem: decodeLossyArray
