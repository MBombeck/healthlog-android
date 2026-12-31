package dev.healthlog.android.services.ai

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.AICapabilityKey
import dev.healthlog.android.models.AICapabilityReading
import dev.healthlog.android.models.AIRefusal
import dev.healthlog.android.models.CoachCadenceSuggestion
import dev.healthlog.android.models.CoachChatMessage
import dev.healthlog.android.models.CoachChatRole
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.stores.LogoutClearable
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job

/** One bubble of the conversation. */
data class CoachChatEntry(val id: UUID = UUID.randomUUID(), val role: CoachChatRole, val content: String)

/**
 * The conversation with the coach. The person's own words stand at once; the
 * answer comes from the server piece by piece. Before anything is sent
 * [CrisisGate] reads what was written, and before anything is read
 * [MDRSafetyFilter] looks at what came back.
 *
 * iOS can also answer on the phone, or with a key of the person's own. Android
 * has neither, so every turn goes to the server.
 */
class CoachConversationStore(
    internal val service: CoachServerService,
    private val persistence: CoachChatStore? = null,
    /** Whether the person agreed that the provider of the account may read along. */
    internal val consentGate: () -> Boolean = { true },
    internal val aiCapabilities: AICapabilityReading? = null,
    internal val userIDProvider: () -> String = { CoachChatMessage.signedOutUserID },
    private val conversationIDDefaults: UserDefaults = UserDefaults.standard,
    /** False while somebody else's record is open. Its other guardians read it, and one day the child. */
    private val isOwnRecord: () -> Boolean = { true },
    /** The coach proposed to measure something regularly. */
    private val onSuggestion: ((CoachCadenceSuggestion) -> Unit)? = null,
) : LogoutClearable {
    var chat: List<CoachChatEntry> by mutableStateOf(emptyList())
        internal set
    var isResponding by mutableStateOf(false)
        private set

    /** Why the last turn has no answer. The page has a sentence for each. */
    var lastError: Exception? by mutableStateOf(null)
        internal set

    /** What the person wrote needs people, not a model. It covers the conversation until the next turn. */
    var crisisNotice: CrisisGateNotice? by mutableStateOf(null)
        internal set
    var pendingSuggestion: CoachServerService.CoachReminderSuggestion? by mutableStateOf(null)
        private set
    var lastSuggestionAction: CoachServerService.SuggestionAction? by mutableStateOf(null)
        private set

    /** What the answers drew on and what they cost, by bubble. */
    var provenanceByEntity: Map<UUID, CoachServerService.CoachProvenance> by mutableStateOf(emptyMap())
        private set
    var usageByEntity: Map<UUID, CoachServerService.CoachUsage> by mutableStateOf(emptyMap())
        private set

    /** What the person was looking at. It goes along with the first turn. */
    var launchScope: CoachLaunchScope? = null

    /** What stands in the field. It outlives the page, so nothing typed is lost. */
    var composer: CoachComposer by mutableStateOf(CoachComposer())

    val messageIndex = CoachMessageIndex()

    /** What the coach is doing, what it proposes, and what stands behind an answer. */
    val live = CoachLiveTrail()
    internal var serverConversationID: String? = null
    private var turnTask: Job? = null

    /** Counts the turns: one that was cancelled no longer says anything. */
    private var turn = 0
    private var hydratedFor: String? = null

    /** Shows what this phone kept, once for each account. */
    suspend fun hydrate() {
        val userID = userIDProvider()
        val persistence = persistence
        if (persistence == null || hydratedFor == userID) return
        hydratedFor = userID
        val kept = persistence.fetch(userID = userID)
        if (chat.isNotEmpty() || userIDProvider() != userID) return
        chat = kept.map { CoachChatEntry(role = it.role, content = it.text) }
        serverConversationID = if (kept.isEmpty()) null else conversationIDDefaults.string(forKey = conversationIDKey(userID))?.ifEmpty { null }
    }

    fun cancelInFlightTurn() {
        turn += 1
        turnTask?.cancel()
        turnTask = null
        isResponding = false
    }

    suspend fun send(text: String) {
        val trimmed = text.trimmingWhitespacesAndNewlines()
        if (trimmed.isEmpty()) return
        lastError = null
        pendingSuggestion = null
        lastSuggestionAction = null
        chat = chat + CoachChatEntry(role = CoachChatRole.user, content = trimmed)
        // Elsewhere the question waits for the answer: only then is it known whether the server keeps the turn.
        if (isOwnRecord()) persistMessage(CoachChatRole.user, trimmed)
        runHeldTurn(trimmed)
    }

    /** The last turn once more, after it failed. The person's words stand already. */
    suspend fun retryLastTurn() {
        val userText = chat.lastOrNull { it.role == CoachChatRole.user }?.content ?: return
        lastError = null
        runHeldTurn(userText)
    }

    /** The turn belongs to the store: a page that is left does not end it. */
    private suspend fun runHeldTurn(userText: String) {
        cancelInFlightTurn()
        val task = Task {
            if (applyCrisisGate(to = userText)) return@Task
            coachCapabilityRefusal()?.let {
                lastError = HLError.AiUnavailable(it)
                return@Task
            }
            if (!refusesOverlongServerMessage(userText)) runServerTurn(userText)
        }
        turnTask = task
        task.join()
        if (turnTask == task) turnTask = null
    }

    private suspend fun runServerTurn(userText: String) {
        val mine = turn
        val userID = userIDProvider()
        val isOwn = isOwnRecord()
        isResponding = true
        val prior = serverConversationID
        val render = ServerStreamRender()
        try {
            val reply = respondOnServer(userText = userText, conversationID = prior, scope = if (prior == null) launchScope?.wireScope else null, render = render)
            val model = reply.text.ifEmpty { null }?.let { filteredReply(it) }
            val replyText = shownReply(reply, model)
            serverConversationID = reply.conversationId?.ifEmpty { null } ?: prior
            rememberConversationID(serverConversationID)
            upsertStreamingAssistant(replyText, isFirstPartial = !render.didAppend)
            render.markAppended()
            pendingSuggestion = reply.suggestion
            reply.suggestion?.let { onSuggestion?.invoke(bridgeCadenceSuggestion(it)) }
            chat.lastOrNull()?.id?.let { entityID ->
                reply.messageId?.let { messageIndex.register(messageID = it, forEntity = entityID) }
                reply.provenance?.takeIf { !it.isEmpty }?.let { provenanceByEntity = provenanceByEntity + (entityID to it) }
                reply.usage?.takeIf { it.totalTokens != null }?.let { usageByEntity = usageByEntity + (entityID to it) }
                live.settle(reply, entityID = entityID)
            }
            val kept = if (isOwn) replyText else keptReply(reply, model)
            if (kept != null) {
                if (!isOwn) persistMessage(CoachChatRole.user, userText, userID = userID)
                persistMessage(CoachChatRole.assistant, kept, userID = userID)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            HLLog.api.error("CoachServerService turn failed: ${error::class.simpleName}")
            dropPartialAnswer(render)
            noteServerTurnFailure(error, prior = prior)
        } finally {
            if (mine == turn) isResponding = false
        }
    }

    suspend fun actOnSuggestion(action: CoachServerService.SuggestionAction) {
        val suggestion = pendingSuggestion ?: return
        try {
            service.actOnSuggestion(cadenceId = suggestion.cadenceId, action = action)
            lastSuggestionAction = action
            pendingSuggestion = null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            HLLog.api.error("Coach suggestion ${action.rawValue} failed: ${error::class.simpleName}")
            lastError = error
        }
    }

    internal suspend fun persistMessage(role: CoachChatRole, text: String, userID: String = userIDProvider()) {
        persistence?.insert(CoachChatMessage(userID = userID, role = role, text = text))
    }

    internal fun rememberConversationID(id: String?) {
        val key = conversationIDKey(userIDProvider())
        if (id != null) conversationIDDefaults.set(id, forKey = key) else conversationIDDefaults.removeObject(forKey = key)
    }

    /** A new conversation. What was typed stays in the field. */
    suspend fun reset() {
        clearInMemory()
        rememberConversationID(null)
        persistence?.clear(userID = userIDProvider())
    }

    /** The page was closed. In somebody else's record the next look shows what was kept, and nothing that was only shown. */
    fun pageClosed() {
        if (isOwnRecord()) return
        cancelInFlightTurn()
        chat = emptyList()
        lastError = null
        crisisNotice = null
        hydratedFor = null
    }

    private fun clearInMemory() {
        cancelInFlightTurn()
        chat = emptyList()
        lastError = null
        crisisNotice = null
        pendingSuggestion = null
        lastSuggestionAction = null
        serverConversationID = null
        launchScope = null
        messageIndex.clear()
        provenanceByEntity = emptyMap()
        usageByEntity = emptyMap()
        live.clear()
    }

    /** What the phone kept goes with [wipe], which the sign-out waits for. */
    override fun clearOnLogout() {
        clearInMemory()
        composer = CoachComposer()
        hydratedFor = null
    }

    /** The kept conversations of everybody, and where they stood. The account that leaves is asked for before its id is gone. */
    suspend fun wipe(partition: String? = null) {
        conversationIDDefaults.removeObject(forKey = conversationIDKey(partition ?: userIDProvider()))
        persistence?.clearAll()
    }

    companion object {
        /** The server takes no longer message, counted as it counts. */
        const val serverMessageLimit = 4000
        const val messageTooLongCode = "coach.message.tooLong"
        const val conversationGoneCode = "coach.conversation.notFound"

        internal fun conversationIDKey(partition: String): String = "coach.serverConversationID.$partition"

        internal fun bridgeCadenceSuggestion(inline: CoachServerService.CoachReminderSuggestion): CoachCadenceSuggestion =
            CoachCadenceSuggestion(id = inline.cadenceId, cadenceId = inline.cadenceId, measurementType = inline.measurementType, label = inline.label)
    }
}

/** Whether the coach may answer at all, as the refusal the page shows. */
fun CoachConversationStore.coachCapabilityRefusal(): AIRefusal? {
    val state = aiCapabilities?.state(AICapabilityKey.coach) ?: return null
    return if (state.isAvailable) null else AIRefusal.implied(by = state, capability = AICapabilityKey.coach)
}

/** The provider of the account may not read along yet: the page asks before the first turn. */
val CoachConversationStore.serverFallbackNeedsConsent: Boolean get() = !consentGate()

// inlined: setLaunchScope: the setter of launchScope
// inlined: respondToLastUserTurn: retryLastTurn, the page here writes every turn through send
// inlined: serverConsentGate: consentGate
// omitted: snapshotProvider, safetyFilter, prefersServerArm, programmaticSendInFlight, serverService, usingServerFallback, setIntendedArm: the choice between the phone and the server, which has one side here
// omitted: byoService, byoProviderResolver, shouldUseBYO, usingBYO, runBYOTurn: a key of one's own asks the provider from the phone; not taken over yet
// omitted: runOnDeviceTurn: a model on the phone, Android has none
