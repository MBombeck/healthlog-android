package dev.healthlog.android.models

import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.util.unlessBlank
import kotlinx.serialization.Serializable

/** `GET /api/daily/digest`: what the start page says about today. The server chooses and words it, the page shows it. */
@Serializable(with = DailyDigest.Serializer::class)
data class DailyDigest(
    val generatedAt: String,
    /** `final` once the night is in. Any other word reads as provisional. */
    val phase: String,
    /** Sleep is recorded here, but last night is not in yet. */
    val sleepPending: Boolean,
    /** Null: no score, and no ring either. */
    val score: Score?,
    val topSignal: TopSignal?,
    val briefingLead: String?,
    /** The line for a notification, and the floor of [lead]. */
    val line: String,
    val worthALook: List<DailyPriorityItem>,
    /** Null on a server before 1.39: nothing is held back then. */
    val ai: DigestAI? = null,
    /** The first sentence as the server resolved it. [deliversLead] tells a null from a server that sends none. */
    val resolvedLead: Lead? = null,
    val deliversLead: Boolean = false,
    /** The muted line below it. [deliversSignalLine] and null together mean "no line", never "build one". */
    val signalLine: SignalLine? = null,
    val deliversSignalLine: Boolean = false,
    val today: List<TodayFact> = emptyList(),
    val restMode: RestMode? = null,
    /** The language each text is in. Null: every text is shown as sent. */
    val languages: TextLanguages? = null,
    /** What the page asks of the person, in the order of the server. */
    val asks: List<DailyAsk> = emptyList(),
) {
    /** [source] is `reaction`, `briefing` or `signal`. */
    @Serializable(with = Lead.Serializer::class)
    data class Lead(val text: String, val source: String, val language: String? = null) {
        internal object Serializer : HandWrittenCodable<Lead>("DailyDigest.Lead") {
            override fun init(c: KeyedDecodingContainer) = Lead(
                text = AIEvidenceBlock.stripped(c.decodeIfPresent<String>("text") ?: ""),
                source = c.decodeIfPresent<String>("source") ?: "",
                language = c.tryDecode<String>("language"),
            )
        }
    }

    /** Both halves are shown as they come. No headline: the lead already speaks of that metric. */
    @Serializable(with = SignalLine.Serializer::class)
    data class SignalLine(val headline: String?, val delta: String?, val language: String? = null) {
        internal object Serializer : HandWrittenCodable<SignalLine>("DailyDigest.SignalLine") {
            override fun init(c: KeyedDecodingContainer) =
                SignalLine(c.tryDecode<String>("headline"), c.tryDecode<String>("delta"), c.tryDecode<String>("language"))
        }
    }

    @Serializable(with = TodayFact.Serializer::class)
    data class TodayFact(val kind: String, val label: String, val value: String, val href: String?, val moduleKey: String?) {
        internal object Serializer : HandWrittenCodable<TodayFact>("DailyDigest.TodayFact") {
            override fun init(c: KeyedDecodingContainer) = TodayFact(
                kind = c.decodeIfPresent<String>("kind") ?: "",
                label = c.decodeIfPresent<String>("label") ?: "",
                value = c.decodeIfPresent<String>("value") ?: "",
                href = c.tryDecode<String>("href"),
                moduleKey = c.tryDecode<String>("moduleKey"),
            )
        }
    }

    /** The day of the illness, from 1. */
    @Serializable
    data class RestMode(val day: Int)

    /** The abilities whose text or card the digest carries. */
    @Serializable(with = DigestAI.Serializer::class)
    data class DigestAI(
        val briefing: AICapabilityState? = null,
        val coach: AICapabilityState? = null,
        val reactionLines: AICapabilityState? = null,
    ) {
        internal object Serializer : HandWrittenCodable<DigestAI>("DailyDigest.DigestAI") {
            override fun init(c: KeyedDecodingContainer) = DigestAI(
                briefing = c.tryDecode<AICapabilityState>("briefing"),
                coach = c.tryDecode<AICapabilityState>("coach"),
                reactionLines = c.tryDecode<AICapabilityState>("reactionLines"),
            )
        }
    }

    @Serializable(with = Score.Serializer::class)
    data class Score(
        val value: Double,
        val band: String,
        val delta: Double?,
        /** The person chose what counts. The number stands alone here, so this place has to say so. */
        val configured: Boolean? = null,
        val steadyWeeks: Int? = null,
        /** [steadyWeeks] is a lower bound. */
        val steadyAtLeast: Boolean? = null,
        /** The part in a worse band than the score, with its band and the line of the server that names it. */
        val bandSetter: String? = null,
        val bandSetterBand: String? = null,
        val bandSetterLine: String? = null,
        val numberBand: String? = null,
        val shortLabel: String? = null,
    ) {
        /** The band of the ring where [bandSetterLine] stands under it. */
        val ringBand: HealthScoreBand?
            get() = HealthScoreBand.worse(numberBand, null) ?: HealthScoreBand.worse(band, null)

        /** The band of every colour and word about the day: the worse of the two. */
        val dayBand: HealthScoreBand?
            get() = HealthScoreBand.worse(band, bandSetterBand)

        val runsOnChosenComposition: Boolean
            get() = configured == true

        internal object Serializer : HandWrittenCodable<Score>("DailyDigest.Score") {
            override fun init(c: KeyedDecodingContainer) = Score(
                value = c.decodeIfPresent<Double>("value") ?: 0.0,
                band = c.decodeIfPresent<String>("band") ?: "",
                delta = c.decodeIfPresent<Double>("delta"),
                configured = c.tryDecode<Boolean>("configured"),
                steadyWeeks = c.tryDecode<Int>("steadyWeeks"),
                steadyAtLeast = c.tryDecode<Boolean>("steadyAtLeast"),
                bandSetter = c.tryDecode<String>("bandSetter"),
                bandSetterBand = c.tryDecode<String>("bandSetterBand"),
                bandSetterLine = c.tryDecode<String>("bandSetterLine")?.unlessBlank(),
                numberBand = c.tryDecode<String>("numberBand"),
                shortLabel = c.tryDecode<String>("shortLabel")?.ifEmpty { null },
            )
        }
    }

    /** [delta] is a finished text, "+3" or "−2 bpm". */
    @Serializable(with = TopSignal.Serializer::class)
    data class TopSignal(val sourceMetric: String, val tone: String, val headline: String, val nudge: String, val delta: String?) {
        internal object Serializer : HandWrittenCodable<TopSignal>("DailyDigest.TopSignal") {
            override fun init(c: KeyedDecodingContainer) = TopSignal(
                sourceMetric = c.decodeIfPresent<String>("sourceMetric") ?: "",
                tone = c.decodeIfPresent<String>("tone") ?: "info",
                headline = c.decodeIfPresent<String>("headline") ?: "",
                nudge = c.decodeIfPresent<String>("nudge") ?: "",
                delta = c.decodeIfPresent<String>("delta"),
            )
        }
    }

    /**
     * From `DailyDigest+TextLanguage.swift`. [response] is what the server
     * words in this request, [briefing] and [reaction] are stored texts.
     */
    @Serializable(with = TextLanguages.Serializer::class)
    data class TextLanguages(val response: String?, val briefing: String?, val reaction: String?) {
        internal object Serializer : HandWrittenCodable<TextLanguages>("DailyDigest.TextLanguages") {
            override fun init(c: KeyedDecodingContainer) =
                TextLanguages(c.tryDecode<String>("response"), c.tryDecode<String>("briefing"), c.tryDecode<String>("reaction"))
        }
    }

    val isProvisional: Boolean
        get() = phase != "final"

    /** The server empties both texts itself while the briefing is not available; this holds against a body that says otherwise. */
    val showsBriefingText: Boolean
        get() = ai?.briefing?.isAvailable ?: true

    /** The first sentence: the server's own, else the briefing, else [line]. */
    val lead: String
        get() = lead(AppLanguage.current)

    val admittedResolvedLead: Lead?
        get() {
            val lead = resolvedLead?.takeIf { it.text.isNotEmpty() } ?: return null
            return when (lead.source) {
                "briefing" -> lead.takeIf { showsBriefingText }
                "reaction" -> lead.takeIf { ai?.reactionLines?.isAvailable ?: true }
                else -> lead
            }
        }

    val signalText: String?
        get() = signalText(AppLanguage.current)

    val hasBriefingLead: Boolean
        get() = showsBriefingText && !briefingLead.isNullOrEmpty()

    val visibleTopSignal: TopSignal?
        get() = if (showsBriefingText) topSignal else null

    /** An account with nothing in it. The tiles below have their own first step to offer. */
    val isEmptyDegrade: Boolean
        get() = score == null && worthALook.isEmpty() && !hasBriefingLead

    /** At most three, and no card of the coach while there is no coach. */
    val rail: List<DailyPriorityItem>
        get() {
            val coachAvailable = ai?.coach?.isAvailable ?: true
            return worthALook.filter { coachAvailable || it.kindToken != DailyPriorityItem.Kind.coachCheckin }.take(3)
        }

    internal object Serializer : HandWrittenCodable<DailyDigest>("DailyDigest") {
        override fun init(c: KeyedDecodingContainer) = DailyDigest(
            generatedAt = c.decodeIfPresent<String>("generatedAt") ?: "",
            phase = c.decodeIfPresent<String>("phase") ?: "provisional",
            sleepPending = c.decodeIfPresent<Boolean>("sleepPending") ?: false,
            score = c.decodeIfPresent<Score>("score"),
            topSignal = c.decodeIfPresent<TopSignal>("topSignal"),
            briefingLead = c.decodeIfPresent<String>("briefingLead"),
            line = c.decodeIfPresent<String>("line") ?: "",
            worthALook = c.decodeLossyArray<DailyPriorityItem>("worthALook"),
            ai = c.tryDecode<DigestAI>("ai"),
            // What came with 1.40 and later never costs the page.
            resolvedLead = c.tryDecode<Lead>("lead"),
            deliversLead = c.contains("lead"),
            signalLine = c.tryDecode<SignalLine>("signalLine"),
            deliversSignalLine = c.contains("signalLine"),
            today = tryOrNull { c.decodeLossyArray<TodayFact>("today") }.orEmpty(),
            restMode = c.tryDecode<RestMode>("restMode"),
            languages = c.tryDecode<TextLanguages>("languages"),
            asks = tryOrNull { c.decodeLossyArray<DailyAsk>("asks") }.orEmpty(),
        )
    }

    companion object {
        /** Either half alone, or both with a comma. */
        internal fun joinSignal(headline: String?, delta: String?): String? =
            listOfNotNull(headline, delta).filter { it.isNotEmpty() }.joinToString(", ").ifEmpty { null }
    }
}

// omitted: Delivered, absent, delivered, isDelivered: only the Swift initialiser used it; the digest holds the value and whether it came

/** One line of "worth a look". The texts come worded; only the names of the actions are looked up here. */
@Serializable(with = DailyPriorityItem.Serializer::class)
data class DailyPriorityItem(
    val kind: String,
    /** What a dismissal names. Only an observation has one. */
    val itemKey: String?,
    val title: String,
    val body: String?,
    val status: String?,
    val actions: List<Action>,
    val moduleKey: String?,
) {
    /** [href] is a page of the web app, [labelKey] a key of the catalogue. */
    @Serializable(with = Action.Serializer::class)
    data class Action(val labelKey: String, val intent: String, val href: String?) {
        internal object Serializer : HandWrittenCodable<Action>("DailyPriorityItem.Action") {
            override fun init(c: KeyedDecodingContainer) = Action(
                labelKey = c.decodeIfPresent<String>("labelKey") ?: "",
                intent = c.decodeIfPresent<String>("intent") ?: "",
                href = c.decodeIfPresent<String>("href"),
            )
        }
    }

    enum class Kind(override val rawValue: String) : RawRepresentable {
        coachCheckin("coach_checkin"),
        doseWindow("dose_window"),
        preventiveCare("preventive_care"),
        syncIssue("sync_issue"),
        milestone("milestone"),
        ecgNewRecording("ecg_new_recording"),
        tensionWindow("tension_window"),

        /** Today against the usual standing at this hour. The card carries no number. */
        sameTimeBaseline("same_time_baseline"),
        upcomingVisit("upcoming_visit"),
    }

    enum class Status(override val rawValue: String) : RawRepresentable {
        success("success"), warning("warning"), info("info"), destructive("destructive")
    }

    /** Null for a kind this app does not know: it is shown without a symbol. */
    val kindToken: Kind?
        get() = Kind.entries.fromRawValue(kind)

    val statusToken: Status?
        get() = Status.entries.fromRawValue(status)

    /** What asks for something cannot be waved away, only what was observed. */
    val isDismissible: Boolean
        get() = !itemKey.isNullOrEmpty() &&
            kindToken in listOf(Kind.milestone, Kind.ecgNewRecording, Kind.tensionWindow, Kind.sameTimeBaseline)

    val boundedActions: List<Action>
        get() = actions.take(3)

    internal object Serializer : HandWrittenCodable<DailyPriorityItem>("DailyPriorityItem") {
        override fun init(c: KeyedDecodingContainer) = DailyPriorityItem(
            kind = c.decodeIfPresent<String>("kind") ?: "",
            itemKey = c.decodeIfPresent<String>("itemKey"),
            title = c.decodeIfPresent<String>("title") ?: "",
            body = c.decodeIfPresent<String>("body"),
            status = c.decodeIfPresent<String>("status"),
            actions = c.decodeLossyArray<Action>("actions"),
            moduleKey = c.decodeIfPresent<String>("moduleKey"),
        )
    }
}
