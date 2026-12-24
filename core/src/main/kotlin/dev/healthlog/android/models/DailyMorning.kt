package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.safeServerInt
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.util.unlessBlank
import kotlin.math.floor
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/** `GET /api/daily/morning`: the morning on the start page, one sentence and at most two cards, all of it worded by the server. */
@Serializable(with = DailyMorning.Serializer::class)
data class DailyMorning(
    val lead: Lead,
    val cards: List<Card>,
    /** The name of the third card, which the app fills from the digest. */
    val toDo: CardTitle? = null,
    val scores: Scores? = null,
    /** The row of scores as the server resolved it, from 1.51 on. */
    val heroRings: HeroRings? = null,
    val generatedAt: String,
) {
    @Serializable(with = Lead.Serializer::class)
    data class Lead(
        /** The rule that chose the sentence, 0 to 10. */
        val rank: Int,
        val key: String,
        val text: String,
        val language: String,
    ) {
        val keyToken: Key?
            get() = Key.entries.fromRawValue(key)

        enum class Key(override val rawValue: String) : RawRepresentable {
            floor("floor"),
            restMode("rest_mode"),
            coincident("coincident"),
            vitalOutside("vital_outside"),
            sleepPending("sleep_pending"),
            sourceQuiet("source_quiet"),
            readiness("readiness"),
            nightNotable("night_notable"),
            inRange("in_range"),
            planned("planned"),
            nothing("nothing"),
            ;

            val rank: Int
                get() = ordinal
        }

        internal object Serializer : HandWrittenCodable<Lead>("DailyMorning.Lead") {
            override fun init(c: KeyedDecodingContainer) = Lead(
                rank = c.tryDecode<Int>("rank") ?: Key.nothing.rank,
                key = c.tryDecode<String>("key") ?: "",
                text = c.decode<String>("text"),
                language = c.tryDecode<String>("language") ?: "",
            )
        }
    }

    /** An empty name is none: then the app says its own. */
    @Serializable(with = CardTitle.Serializer::class)
    data class CardTitle(val titleKey: String?, val title: String?) {
        internal object Serializer : HandWrittenCodable<CardTitle>("DailyMorning.CardTitle") {
            override fun init(c: KeyedDecodingContainer) =
                CardTitle(titleKey = c.tryDecode<String>("titleKey"), title = c.tryDecode<String>("title")?.ifEmpty { null })
        }
    }

    @Serializable(with = Card.Serializer::class)
    data class Card(
        val kind: String,
        val heading: CardTitle? = null,
        /** Null when the card shows values instead. */
        val ring: Ring?,
        val lines: List<Line>,
        /** Under the name and on the scale of the device, without a band. */
        val sourceValues: List<SourceValue>,
        val href: String,
    ) {
        val kindToken: Kind?
            get() = Kind.entries.fromRawValue(kind)

        enum class Kind(override val rawValue: String) : RawRepresentable { night("night"), todayDifferent("today_different") }

        internal object Serializer : HandWrittenCodable<Card>("DailyMorning.Card") {
            override fun init(c: KeyedDecodingContainer) = Card(
                kind = c.decode<String>("kind"),
                // The two fields of the name stand on the card itself.
                heading = CardTitle(titleKey = c.tryDecode<String>("titleKey"), title = c.tryDecode<String>("title")?.ifEmpty { null })
                    .takeUnless { it.title == null && it.titleKey == null },
                ring = c.tryDecode<Ring>("ring"),
                lines = c.lossy<Line>("lines").take(maxLines),
                sourceValues = c.lossy<SourceValue>("sourceValues"),
                href = c.tryDecode<String>("href") ?: "",
            )
        }

        companion object {
            const val maxLines = 3
        }
    }

    /** A value of an earlier day has no number and no band. The app never judges a score itself. */
    @Serializable(with = Ring.Serializer::class)
    data class Ring(val score: Int?, val band: String?, val fresh: Boolean, val asOfDay: String?) {
        val shownScore: Int?
            get() = if (fresh) score else null

        val shownBand: String?
            get() = if (fresh) band else null

        internal object Serializer : HandWrittenCodable<Ring>("DailyMorning.Ring") {
            override fun init(c: KeyedDecodingContainer) = Ring(
                score = c.tryDecode<Double>("score")?.let(::safeServerInt)?.toInt(),
                band = c.tryDecode<String>("band"),
                fresh = c.tryDecode<Boolean>("fresh") ?: false,
                asOfDay = c.tryDecode<String>("asOfDay"),
            )
        }
    }

    @Serializable(with = Line.Serializer::class)
    data class Line(val text: String, val href: String?) {
        internal object Serializer : HandWrittenCodable<Line>("DailyMorning.Line") {
            override fun init(c: KeyedDecodingContainer) = Line(text = c.decode<String>("text"), href = c.tryDecode<String>("href"))
        }
    }

    /** What a device worked out, on its own scale: 100, or 6 for the nightly recharge of Polar. */
    @Serializable(with = SourceValue.Serializer::class)
    data class SourceValue(val source: String, val label: String, val value: Double, val scaleMax: Double, val measuredAt: String) {
        internal object Serializer : HandWrittenCodable<SourceValue>("DailyMorning.SourceValue") {
            override fun init(c: KeyedDecodingContainer) = SourceValue(
                source = c.tryDecode<String>("source") ?: "",
                label = c.decode<String>("label"),
                value = c.decode<Double>("value"),
                scaleMax = c.decode<Double>("scaleMax"),
                measuredAt = c.tryDecode<String>("measuredAt") ?: "",
            )
        }
    }

    // From DailyAsk.swift

    /** The tiles of the row of scores. Null: the record gives no such score, so there is no tile. */
    @Serializable(with = Scores.Serializer::class)
    data class Scores(
        val sleep: Score?,
        val readiness: Score?,
        /** The device's own, without a band; its line names the maker. */
        val recovery: Score? = null,
        /** Today's doses; the line is the count for the middle of the ring. */
        val medications: Score? = null,
        /** The way through the cycle, never judged. */
        val cycle: Score? = null,
    ) {
        internal object Serializer : HandWrittenCodable<Scores>("DailyMorning.Scores") {
            override fun init(c: KeyedDecodingContainer) = Scores(
                sleep = c.tryDecode<Score>("sleep"),
                readiness = c.tryDecode<Score>("readiness"),
                recovery = c.tryDecode<Score>("recovery"),
                medications = c.tryDecode<Score>("medications"),
                // Without its facts the tile has no day to show.
                cycle = c.tryDecode<Score>("cycle")?.takeIf { it.cycle != null },
            )
        }
    }

    @Serializable(with = Score.Serializer::class)
    data class Score(
        val ring: Ring,
        val line: String?,
        val shortLabel: String? = null,
        val href: String,
        val cycle: CycleFacts? = null,
    ) {
        internal object Serializer : HandWrittenCodable<Score>("DailyMorning.Score") {
            override fun init(c: KeyedDecodingContainer) = Score(
                ring = c.decode<Ring>("ring"),
                line = c.tryDecode<String>("line")?.unlessBlank(),
                shortLabel = c.tryDecode<String>("shortLabel")?.unlessBlank(),
                href = c.tryDecode<String>("href") ?: "",
                cycle = c.tryDecode<CycleFacts>("cycle"),
            )
        }
    }

    // From DailyMorning+HeroRings.swift

    /** Drawn as given; the app never works a row out itself. */
    @Serializable(with = HeroRings.Serializer::class)
    data class HeroRings(
        val chosen: List<String>,
        /** The chosen ones with a value today. */
        val shown: List<String>,
        val choices: List<String>,
    ) {
        val shownRings: List<HeroRingID>
            get() = shown.mapNotNull { HeroRingID.entries.fromRawValue(it) }

        val chosenRings: List<HeroRingID>
            get() = chosen.mapNotNull { HeroRingID.entries.fromRawValue(it) }

        val choiceRings: List<HeroRingID>
            get() = choices.mapNotNull { HeroRingID.entries.fromRawValue(it) }

        internal object Serializer : HandWrittenCodable<HeroRings>("DailyMorning.HeroRings") {
            override fun init(c: KeyedDecodingContainer): HeroRings {
                // A row that is missing is another server, not an empty row.
                if (!c.contains("shown") || c.decodeNil("shown")) throw SerializationException("no shown rings")
                return HeroRings(
                    chosen = c.lossy<String>("chosen"),
                    shown = c.decodeLossyArray<String>("shown"),
                    choices = c.lossy<String>("choices"),
                )
            }
        }
    }

    @Serializable(with = CycleFacts.Serializer::class)
    data class CycleFacts(
        /** From 1; the number in the ring. */
        val day: Int,
        /** Null while the cycle is still being learnt. */
        val phase: String?,
        val nextStart: String?,
    ) {
        internal object Serializer : HandWrittenCodable<CycleFacts>("DailyMorning.CycleFacts") {
            override fun init(c: KeyedDecodingContainer) =
                CycleFacts(day = c.decode<Int>("day"), phase = c.tryDecode<String>("phase"), nextStart = c.tryDecode<String>("nextStart"))
        }
    }

    internal object Serializer : HandWrittenCodable<DailyMorning>("DailyMorning") {
        override fun init(c: KeyedDecodingContainer) = DailyMorning(
            lead = c.decode<Lead>("lead"),
            cards = c.lossy<Card>("cards").take(maxCards),
            toDo = c.tryDecode<CardTitle>("toDo"),
            scores = c.tryDecode<Scores>("scores"),
            heroRings = c.tryDecode<HeroRings>("heroRings"),
            generatedAt = c.decodeIfPresent<String>("generatedAt") ?: "",
        )
    }

    companion object {
        const val maxCards = 2
    }
}

/** The elements that decode; no list at all is an empty one. */
internal inline fun <reified T : Any> KeyedDecodingContainer.lossy(forKey: String): List<T> = tryOrNull { decodeLossyArray<T>(forKey) }.orEmpty()
