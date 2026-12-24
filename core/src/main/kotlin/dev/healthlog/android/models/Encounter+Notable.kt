package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** `GET /api/day/notable`: what stood out before the next visit. The app words it and works out nothing. */
@Serializable(with = DayNotableWindow.Serializer::class)
data class DayNotableWindow(
    /** The first day of the window the server chose. */
    val from: String,
    val to: String,
    /** `nextVisit`, `lastVisit`, `requested`, `fallback`. */
    val anchor: String?,
    val observations: List<Observation>,
    val changes: List<Change>,
) {
    /** `extremeHigh`, `extremeLow`, `firstValue` or `gap`. */
    @Serializable(with = Observation.Serializer::class)
    data class Observation(
        val date: String,
        val kind: String,
        /** The server's name of what is measured. */
        val type: String?,
        /** For an extreme. */
        val since: String? = null,
        /** For a gap. */
        val days: Int? = null,
    ) {
        internal object Serializer : HandWrittenCodable<Observation>("DayNotableWindow.Observation") {
            override fun init(c: KeyedDecodingContainer): Observation {
                val params = tryOrNull { c.nestedContainer("params") }
                return Observation(
                    date = c.decode<String>("date"),
                    kind = c.decode<String>("kind"),
                    type = tryOrNull { c.decodeIfPresent<String>("type") },
                    since = tryOrNull { params?.decodeIfPresent<String>("since") },
                    days = tryOrNull { params?.decodeIfPresent<Int>("days") },
                )
            }
        }
    }

    /** A dose, a course, an illness, a day of labs. [title] is the record's own name for it. */
    @Serializable(with = Change.Serializer::class)
    data class Change(val date: String, val kind: String, val id: String, val title: String, val count: Int = 1) {
        internal object Serializer : HandWrittenCodable<Change>("DayNotableWindow.Change") {
            override fun init(c: KeyedDecodingContainer) = Change(
                date = c.decode<String>("date"),
                kind = c.decode<String>("kind"),
                id = c.decode<String>("id"),
                title = c.decode<String>("title"),
                count = tryOrNull { c.decodeIfPresent<Int>("count") } ?: 1,
            )
        }
    }

    internal object Serializer : HandWrittenCodable<DayNotableWindow>("DayNotableWindow") {
        override fun init(c: KeyedDecodingContainer) = DayNotableWindow(
            from = c.decode<String>("from"),
            to = c.decode<String>("to"),
            anchor = tryOrNull { c.decodeIfPresent<String>("anchor") },
            observations = tryOrNull { c.decodeLossyArray<Observation>("observations") }.orEmpty(),
            changes = tryOrNull { c.decodeLossyArray<Change>("changes") }.orEmpty(),
        )
    }
}

// omitted: ParamKeys: the keys stand where they are read
