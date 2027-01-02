package dev.healthlog.android.services.ai

import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.EmptyResponse
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * The coach on the server. An answer comes piece by piece: words, what it is
 * looking at right now, what it drew on, and at the end the id of the
 * message. Whoever stops collecting ends it. Nothing is sent a second time by
 * itself, "try again" is a new call.
 */
class CoachServerService(internal val api: APIClientProtocol) {
    /** One turn. [onToken] and [onActivity] are called where the caller runs, while the answer still arrives. */
    suspend fun respond(
        message: String,
        conversationId: String?,
        locale: String?,
        scope: CoachScopeWire? = null,
        prefill: String? = null,
        decision: TurnDecision? = null,
        onToken: (suspend (String) -> Unit)? = null,
        onActivity: (suspend (CoachActivity) -> Unit)? = null,
    ): Reply {
        val request = coachChat(ChatRequestBody(conversationId, message, locale, scope, prefill, decision))
        val acc = FrameAccumulator()
        val reassembler = SSEEventReassembler(isComplete = { frame(fromEventPayload = it) != null })
        suspend fun ingest(payload: String) {
            val frame = frame(fromEventPayload = payload) ?: return
            if (frame.type == "token" && !frame.token.isNullOrEmpty()) onToken?.invoke(frame.token)
            if (frame.type == "activity" && frame.activity != null) onActivity?.invoke(frame.activity)
            acc.ingest(frame)
        }
        api.streamLines(request).collect { line -> reassembler.feed(line)?.let { ingest(it) } }
        // The last event need not end with an empty line.
        reassembler.flush()?.let { ingest(it) }
        return acc.finalize()
    }

    data class Reply(
        /** What a model wrote. Empty when the server wrote the whole answer. */
        val text: String,
        val conversationId: String?,
        /** Null on a refusal. */
        val messageId: String? = null,
        val suggestion: CoachReminderSuggestion? = null,
        val provenance: CoachProvenance? = null,
        val usage: CoachUsage? = null,
        /** Something the coach remembered, or would like to. */
        val memoryNote: CoachMemoryNote? = null,
        val planProposal: CoachPlanProposal? = null,
        /** The end of the answer in the server's own words, as the numbers that help. No model had a part in it. */
        val fixedText: String? = null,
        /** The server shows [fixedText] and does not keep it. */
        val fixedIsUnsaved: Boolean = false,
    )

    /** What an answer drew on, in words of the contract. */
    @Serializable(with = CoachProvenance.Serializer::class)
    data class CoachProvenance(
        val windows: List<String>,
        val metrics: List<String>,
        val counts: Map<String, Int>? = null,
        val keyValues: List<CoachKeyValue>? = null,
    ) {
        val isEmpty: Boolean
            get() = metrics.isEmpty() && windows.isEmpty() && keyValues.isNullOrEmpty()

        internal object Serializer : HandWrittenCodable<CoachProvenance>("CoachProvenance") {
            override fun init(c: KeyedDecodingContainer) = CoachProvenance(
                windows = c.decodeIfPresent<List<String>>("windows").orEmpty(),
                metrics = c.decodeIfPresent<List<String>>("metrics").orEmpty(),
                counts = c.decodeIfPresent<Map<String, Int>>("counts"),
                keyValues = c.decodeIfPresent<List<CoachKeyValue>>("keyValues"),
            )
        }
    }

    @Serializable
    data class CoachKeyValue(val label: String, val value: String, val unit: String? = null, val window: String? = null) {
        val id: String
            get() = "$label|$value"
    }

    @Serializable
    data class CoachUsage(val totalTokens: Int? = null, val model: String? = null)

    /** The coach proposes to measure something regularly. */
    @Serializable
    data class CoachReminderSuggestion(val cadenceId: String, val measurementType: String, val label: String) {
        val id: String
            get() = cadenceId
    }

    /** [stop]: never propose this one again. */
    enum class SuggestionAction(override val rawValue: String) : RawRepresentable { accept("accept"), dismiss("dismiss"), stop("stop") }

    /** Only the id and the answer go out: the rhythm belongs to the server. */
    suspend fun actOnSuggestion(cadenceId: String, action: SuggestionAction) {
        val body = CoachSuggestionActionBody(cadenceId = cadenceId, action = action.rawValue)
        api.send(APIRequest.post<EmptyResponse, CoachSuggestionActionBody>("/api/coach/reminder-suggestions", body = body))
    }

    suspend fun nudgeStatus(): CoachNudgeStatus = api.send(APIRequest.get<CoachNudgeStatus>("/api/insights/coach/nudge-status"))

    /** The server sets the time itself, so the body is empty. */
    suspend fun markCoachSeen() {
        api.send(APIRequest.post<EmptyResponse, JsonObject>("/api/insights/coach/seen", body = JsonObject(emptyMap()), maxRetries = 0))
    }

    // From CoachServerService+Frames.swift

    /** One step of what the coach is doing. [label] is a text of the server, [title] and [text] are the model's. */
    @Serializable(with = CoachActivity.Serializer::class)
    data class CoachActivity(
        val id: String,
        val phase: String? = null,
        val status: String,
        val label: String,
        val title: String? = null,
        val text: String? = null,
        /** `outside_reach`: everything it found lies further back than it may look. */
        val reason: String? = null,
    ) {
        internal object Serializer : HandWrittenCodable<CoachActivity>("CoachActivity") {
            override fun init(c: KeyedDecodingContainer) = CoachActivity(
                id = c.decode<String>("id"),
                phase = c.decodeIfPresent<String>("phase"),
                status = c.decode<String>("status"),
                label = c.decode<String>("label"),
                title = c.decodeIfPresent<String>("title"),
                text = c.decodeIfPresent<String>("text"),
                reason = c.tryDecode<String>("reason"),
            )
        }
    }

    /** With [proposal] it asks first, and the answer to it goes with the next turn. */
    @Serializable
    data class CoachMemoryNote(val proposal: Boolean, val proposalId: String? = null, val category: String, val fact: String)

    /** "When this happens, I do that." */
    @Serializable
    data class CoachPlanProposal(
        val planId: String,
        val reviewInDays: Int,
        val ifCue: String,
        val thenAction: String,
        val target: String? = null,
    )

    sealed interface TurnDecision {
        data class Memory(val answer: MemoryAnswer) : TurnDecision
        data class Plan(val answer: PlanAnswer) : TurnDecision
    }

    @Serializable
    data class MemoryAnswer(val messageId: String, val proposalId: String, val accept: Boolean)

    @Serializable
    data class PlanAnswer(val messageId: String, val planId: String, val accept: Boolean)

    /** What stands behind one answer, fetched when somebody opens it. */
    @Serializable(with = CoachTrail.Serializer::class)
    data class CoachTrail(val entries: List<Entry>, val recalled: List<String> = emptyList()) {
        @Serializable(with = Entry.Serializer::class)
        data class Entry(val id: String, val title: String? = null, val text: String? = null, val reason: String? = null) {
            internal object Serializer : HandWrittenCodable<Entry>("CoachTrail.Entry") {
                override fun init(c: KeyedDecodingContainer) = Entry(
                    id = c.decode<String>("id"),
                    title = c.decodeIfPresent<String>("title"),
                    text = c.decodeIfPresent<String>("text"),
                    reason = c.tryDecode<String>("reason"),
                )
            }
        }

        internal object Serializer : HandWrittenCodable<CoachTrail>("CoachTrail") {
            override fun init(c: KeyedDecodingContainer) =
                CoachTrail(entries = c.tryDecode<List<Entry>>("entries").orEmpty(), recalled = c.tryDecode<List<String>>("recalled").orEmpty())
        }
    }

    /** Puts an answer together out of its events. A later one of a kind takes the place of an earlier, a kind from a later server is passed over. */
    private class FrameAccumulator {
        private val reply = StringBuilder()
        private var conversationId: String? = null
        private var messageId: String? = null
        private var suggestion: CoachReminderSuggestion? = null
        private var provenance: CoachProvenance? = null
        private var usage: CoachUsage? = null
        private var memoryNote: CoachMemoryNote? = null
        private var planProposal: CoachPlanProposal? = null
        private var fixedFrom: Int? = null
        private var fixedIsUnsaved = false
        private var sawAnyFrame = false
        private var providerErrorCode: String? = null

        fun ingest(frame: StreamFrame) {
            sawAnyFrame = true
            when (frame.type) {
                "token" -> frame.token?.let { reply.append(it) }
                "done" -> {
                    conversationId = frame.conversationId
                    messageId = frame.messageId
                    usage = frame.usage ?: usage
                    fixedFrom = frame.fixedFrom
                    fixedIsUnsaved = frame.fixedUnsaved == true
                }
                "error" -> providerErrorCode = frame.code ?: frame.message ?: "coach.provider.unavailable"
                "suggestion" -> suggestion = frame.suggestion ?: suggestion
                "provenance" -> provenance = frame.metricSource ?: provenance
                "memoryNote", "planProposal" -> {
                    memoryNote = frame.note ?: memoryNote
                    planProposal = frame.proposal ?: planProposal
                }
            }
        }

        fun finalize(): Reply {
            providerErrorCode?.let { throw CoachServerError.Provider(it) }
            if (!sawAnyFrame) throw CoachServerError.Decode("no SSE frames in body")
            val whole = reply.toString()
            // Counted before anything is trimmed. A place outside the answer marks nothing.
            val from = fixedFrom?.takeIf { it in 0..whole.length } ?: whole.length
            val text = whole.take(from).trimmingWhitespacesAndNewlines()
            val fixed = whole.drop(from).trimmingWhitespacesAndNewlines().ifEmpty { null }
            if (text.isEmpty() && fixed == null) throw CoachServerError.EmptyReply
            return Reply(text, conversationId, messageId, suggestion, provenance, usage, memoryNote, planProposal, fixed, fixedIsUnsaved)
        }
    }

    @Serializable(with = StreamFrame.Serializer::class)
    private data class StreamFrame(
        val type: String,
        val token: String?,
        val conversationId: String?,
        val messageId: String?,
        val code: String?,
        val message: String?,
        val suggestion: CoachReminderSuggestion?,
        val metricSource: CoachProvenance?,
        val usage: CoachUsage?,
        val activity: CoachActivity?,
        val note: CoachMemoryNote?,
        val proposal: CoachPlanProposal?,
        val fixedFrom: Int?,
        val fixedUnsaved: Boolean?,
    ) {
        /** The last five came later. A broken one of them is none and does not cost the event. */
        object Serializer : HandWrittenCodable<StreamFrame>("CoachServerService.StreamFrame") {
            override fun init(c: KeyedDecodingContainer) = StreamFrame(
                type = c.decode<String>("type"),
                token = c.decodeIfPresent<String>("token"),
                conversationId = c.decodeIfPresent<String>("conversationId"),
                messageId = c.decodeIfPresent<String>("messageId"),
                code = c.decodeIfPresent<String>("code"),
                message = c.decodeIfPresent<String>("message"),
                suggestion = c.decodeIfPresent<CoachReminderSuggestion>("suggestion"),
                metricSource = c.decodeIfPresent<CoachProvenance>("metricSource"),
                usage = c.decodeIfPresent<CoachUsage>("usage"),
                activity = c.tryDecode<CoachActivity>("activity"),
                note = c.tryDecode<CoachMemoryNote>("note"),
                proposal = c.tryDecode<CoachPlanProposal>("proposal"),
                fixedFrom = c.tryDecode<Int>("fixedFrom"),
                fixedUnsaved = c.tryDecode<Boolean>("fixedUnsaved"),
            )
        }
    }

    companion object {
        /** The whole body at once. */
        fun parseSSE(data: ByteArray): Reply {
            val acc = FrameAccumulator()
            val reassembler = SSEEventReassembler(isComplete = { frame(fromEventPayload = it) != null })
            for (line in data.decodeToString().lineSequence()) reassembler.feed(line)?.let(::frame)?.let(acc::ingest)
            reassembler.flush()?.let(::frame)?.let(acc::ingest)
            return acc.finalize()
        }

        /** Null for an event that is empty or that nobody can read. */
        private fun frame(fromEventPayload: String): StreamFrame? {
            val json = fromEventPayload.trimmingWhitespacesAndNewlines().ifEmpty { return null }
            return tryOrNull { hlJson.decodeFromString(StreamFrame.Serializer, json) }
        }

        /** One long answer: no second try by itself, and the patience of a stream. */
        internal fun coachChat(body: ChatRequestBody): APIRequest<ByteArray> = APIRequest<ByteArray>(
            method = HTTPMethod.post,
            path = "/api/insights/chat",
            body = encodeJSON(body),
            extraHeaders = mapOf("Accept" to "text/event-stream"),
            idempotencyKey = IdempotencyKey(),
            maxRetries = 0,
            streaming = true,
        )
    }
}

@Serializable
data class CoachSuggestionActionBody(val cadenceId: String, val action: String)

/** Whether the coach said something since it was last opened. The server knows, the phone does not count. */
@Serializable(with = CoachNudgeStatus.Serializer::class)
data class CoachNudgeStatus(val nudgedAt: Instant?, val unread: Boolean) {
    internal object Serializer : HandWrittenCodable<CoachNudgeStatus>("CoachNudgeStatus") {
        override fun init(c: KeyedDecodingContainer) =
            CoachNudgeStatus(nudgedAt = c.decodeDateIfPresent("nudgedAt"), unread = c.decodeIfPresent<Boolean>("unread") ?: false)
    }
}

sealed class CoachServerError : Exception() {
    data class Decode(val detail: String) : CoachServerError()

    /** The server ended the answer with an error. [code] is its word for it. */
    data class Provider(val code: String) : CoachServerError()

    /** It ended without a word. */
    data object EmptyReply : CoachServerError() { private fun readResolve(): Any = EmptyReply }
}

// omitted: CoachSuggestionActionAck, CoachSeenAck: nobody reads the answer, `EmptyResponse` takes any
