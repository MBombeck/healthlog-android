package dev.healthlog.android.models.lifecircumstances

import dev.healthlog.android.models.lenient
import dev.healthlog.android.models.lenientList
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/** The questionnaire about alcohol, AUDIT-C. The server scores it and judges the score. */
@Serializable(with = LifeAuditC.Serializer::class)
data class LifeAuditC(
    /** The newest entry the server can open. */
    val latest: AuditCResult?,
    /** Every entry by its sum, the newest first, at most 20. */
    val history: List<AuditCHistoryEntry>,
    /** There is no entry, or the newest one is a year old. */
    val offerDue: Boolean,
    /** The questions, null when the server sent none this app can show. */
    val instrument: AuditCInstrument?,
) {
    internal object Serializer : HandWrittenCodable<LifeAuditC>("LifeAuditC") {
        override fun init(c: KeyedDecodingContainer) = LifeAuditC(
            latest = c.lenient<AuditCResult>("latest"),
            history = c.lenientList<AuditCHistoryEntry>("history"),
            offerDue = c.lenient<Boolean>("offerDue") ?: false,
            instrument = c.lenient<AuditCInstrument>("instrument"),
        )
    }
}

/** The three questions as the server words them. */
@Serializable(with = AuditCInstrument.Serializer::class)
data class AuditCInstrument(
    val items: List<Item>,
    /** The language of the wording. It goes back with the answers as it is. */
    val locale: String,
    /** False: there is no validated translation, the wording is English. */
    val validatedLocale: Boolean,
    /** What counts as one drink. */
    val standardDrink: String,
    /** The note the WHO asks for. */
    val attribution: String,
) {
    @Serializable
    data class Item(val stem: String, val options: List<Option>)

    @Serializable
    data class Option(
        /** The points of the answer. */
        val value: Int,
        val label: String,
    ) {
        val id: Int get() = value
    }

    companion object {
        val pointRange = 0..4
    }

    internal object Serializer : HandWrittenCodable<AuditCInstrument>("AuditCInstrument") {
        /** Three questions, each with answers of 0 to 4 points, or none at all. */
        override fun init(c: KeyedDecodingContainer): AuditCInstrument {
            val items = c.decode<List<Item>>("items")
            val locale = c.decode<String>("locale")
            val usable = items.size == 3 && items.all { item ->
                item.stem.isNotEmpty() && item.options.isNotEmpty() && item.options.all { it.value in pointRange && it.label.isNotEmpty() }
            }
            if (!usable || locale.isEmpty()) throw SerializationException("not a three-item AUDIT-C")
            return AuditCInstrument(
                items = items,
                locale = locale,
                validatedLocale = c.decode<Boolean>("validatedLocale"),
                standardDrink = c.lenient<String>("standardDrink") ?: "",
                attribution = c.lenient<String>("attribution") ?: "",
            )
        }
    }
}

/** One entry, scored by the server. */
@Serializable(with = AuditCResult.Serializer::class)
data class AuditCResult(
    val id: String,
    val takenAt: Instant,
    val totalScore: Int,
    val locale: String,
    val cutoff: Cutoff,
    /** The verdict as the server gave it. Null says nothing. */
    val aboveCutoff: Boolean?,
    val validatedLocale: Boolean,
) {
    sealed interface Cutoff {
        /** For the language of the entry and the sex in the profile. */
        data class Known(val cutoff: AuditCCutoff) : Cutoff

        /** The profile names no sex, so there is only the sum. */
        data object NoSex : Cutoff

        /** One this app cannot read: only the sum, and nothing about why. */
        data object Unreadable : Cutoff
    }

    internal object Serializer : HandWrittenCodable<AuditCResult>("AuditCResult") {
        override fun init(c: KeyedDecodingContainer) = AuditCResult(
            id = c.decode<String>("id"),
            takenAt = c.decodeDate("takenAt"),
            totalScore = c.decode<Int>("totalScore"),
            locale = c.lenient<String>("locale") ?: "",
            cutoff = when {
                c.contains("cutoff") && c.decodeNil("cutoff") -> Cutoff.NoSex
                else -> tryOrNull { c.decode<AuditCCutoff>("cutoff") }?.let { Cutoff.Known(it) } ?: Cutoff.Unreadable
            },
            aboveCutoff = c.lenient<Boolean>("aboveCutoff"),
            validatedLocale = c.lenient<Boolean>("validatedLocale") ?: true,
        )
    }
}

/** From which sum on, and by which guideline. */
@Serializable
data class AuditCCutoff(
    val value: Int,
    val sex: String,
    val source: String,
    val sourceLabel: String,
    val sourceUrl: String,
) {
    /** Nothing but `https` is opened. */
    val sourceURL: String? get() = httpsOnly(sourceUrl)
}

internal fun httpsOnly(url: String): String? = url.takeIf { it.startsWith("https://") && dev.healthlog.android.util.url(it) != null }

@Serializable
data class AuditCHistoryEntry(val id: String, val takenAt: WireDate, val totalScore: Int)
// inlined: known, noSex: `Known` and `NoSex`, cases of an interface
