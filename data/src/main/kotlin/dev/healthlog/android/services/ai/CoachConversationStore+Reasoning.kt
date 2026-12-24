package dev.healthlog.android.services.ai

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.util.UUID
import kotlinx.coroutines.CancellationException

/** What the coach is doing while it answers, what it proposes afterwards, and what stands behind an answer. Texts of the model go through the filter first. */
class CoachLiveTrail {
    data class Proposal(val kind: Kind, val messageID: String, val state: State) {
        sealed interface Kind {
            data class Memory(val note: CoachServerService.CoachMemoryNote) : Kind
            data class Plan(val plan: CoachServerService.CoachPlanProposal) : Kind
        }

        sealed interface State {
            data object Open : State
            data class Sending(val accept: Boolean) : State
            data class Answered(val accept: Boolean) : State

            /** Remembered without a question. */
            data object Saved : State

            /** The conversation went on without an answer. */
            data object Lapsed : State
        }
    }

    sealed interface TrailState {
        data object Loading : TrailState
        data class Loaded(val rows: List<TrailRow>) : TrailState
        data object Empty : TrailState
        data object Failed : TrailState
    }

    data class TrailRow(val id: String, val label: String, val detail: String?)

    /** The line under the running answer. */
    var statusLine: String? by mutableStateOf(null)
        private set

    /** Counts the settled turns, for a page that follows the end of one. */
    var settledRevision by mutableIntStateOf(0)
        private set
    var proposals: Map<UUID, Proposal> by mutableStateOf(emptyMap())
        internal set
    var trails: Map<UUID, TrailState> by mutableStateOf(emptyMap())
        internal set
    internal var labelsByEntity: Map<UUID, Map<String, String>> by mutableStateOf(emptyMap())
        private set
    internal var pendingDecision: CoachServerService.TurnDecision? = null
    private var running: List<CoachServerService.CoachActivity> = emptyList()
    private var turnIsRunning = false

    fun hasTrail(entityID: UUID): Boolean = !labelsByEntity[entityID].isNullOrEmpty()

    internal fun beginTurn() {
        running = emptyList()
        statusLine = null
        turnIsRunning = true
    }

    internal fun endTurn() {
        turnIsRunning = false
        statusLine = null
    }

    internal fun clear() {
        endTurn()
        running = emptyList()
        proposals = emptyMap()
        trails = emptyMap()
        labelsByEntity = emptyMap()
        pendingDecision = null
    }

    internal suspend fun apply(activity: CoachServerService.CoachActivity, defaults: UserDefaults = UserDefaults.standard) {
        running = if (running.any { it.id == activity.id }) running.map { if (it.id == activity.id) activity else it } else running + activity
        val line = CoachReachReason.sentence(`for` = activity.reason, defaults = defaults) ?: screened(activity.title) ?: activity.label
        if (turnIsRunning) statusLine = line.ifEmpty { null }
    }

    internal suspend fun settle(reply: CoachServerService.Reply, entityID: UUID) {
        if (running.isNotEmpty()) labelsByEntity = labelsByEntity + (entityID to running.associate { it.id to it.label })
        running = emptyList()
        try {
            proposals = proposals.mapValues { (id, proposal) ->
                if (id != entityID && proposal.state == Proposal.State.Open) proposal.copy(state = Proposal.State.Lapsed) else proposal
            }
            val messageID = reply.messageId ?: return
            val plan = reply.planProposal
            val note = reply.memoryNote
            if (plan != null && planIsClean(plan)) {
                proposals = proposals + (entityID to Proposal(Proposal.Kind.Plan(plan), messageID, Proposal.State.Open))
            } else if (note != null && screened(note.fact) != null) {
                val asks = note.proposal && note.proposalId != null
                proposals = proposals + (entityID to Proposal(Proposal.Kind.Memory(note), messageID, if (asks) Proposal.State.Open else Proposal.State.Saved))
            }
        } finally {
            settledRevision += 1
        }
    }

    companion object {
        /** A text of the model, or null when it is empty or may not be shown. */
        internal suspend fun screened(text: String?): String? =
            text?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }?.takeUnless { containsForbiddenPattern(it) }

        internal suspend fun planIsClean(plan: CoachServerService.CoachPlanProposal): Boolean =
            listOfNotNull(plan.ifCue, plan.thenAction, plan.target).all { screened(it) != null }
    }
}

/** One turn on the server. The words stand on the page as they come, up to the point where the filter finds something. */
internal suspend fun CoachConversationStore.respondOnServer(
    userText: String,
    conversationID: String?,
    scope: CoachScopeWire?,
    render: ServerStreamRender,
): CoachServerService.Reply {
    val decision = live.pendingDecision
    live.pendingDecision = null
    live.beginTurn()
    try {
        return service.respond(
            message = userText,
            conversationId = conversationID,
            locale = AppLanguage.current.chatServerCode(),
            scope = scope,
            decision = decision,
            onToken = { token ->
                if (!render.isHeld) {
                    render.append(token)
                    if (containsForbiddenPattern(render.text)) {
                        render.hold()
                    } else {
                        upsertStreamingAssistant(render.text, isFirstPartial = !render.didAppend)
                        render.markAppended()
                    }
                }
            },
            onActivity = { live.apply(it) },
        )
    } finally {
        live.endTurn()
    }
}

/** The answer to a proposal is a turn of its own. When it fails, the proposal is open again. */
suspend fun CoachConversationStore.answerProposal(`for`: UUID, accept: Boolean) {
    val proposal = live.proposals[`for`] ?: return
    if (proposal.state != CoachLiveTrail.Proposal.State.Open || isResponding) return
    val (decision, label) = when (val kind = proposal.kind) {
        is CoachLiveTrail.Proposal.Kind.Memory -> {
            val proposalID = kind.note.proposalId ?: return
            CoachServerService.TurnDecision.Memory(CoachServerService.MemoryAnswer(proposal.messageID, proposalID, accept)) to
                if (accept) "coach.proposal.memory.accept" else "coach.proposal.memory.decline"
        }
        is CoachLiveTrail.Proposal.Kind.Plan ->
            CoachServerService.TurnDecision.Plan(CoachServerService.PlanAnswer(proposal.messageID, kind.plan.planId, accept)) to
                if (accept) "coach.proposal.plan.accept" else "coach.proposal.plan.decline"
    }
    live.proposals = live.proposals + (`for` to proposal.copy(state = CoachLiveTrail.Proposal.State.Sending(accept)))
    live.pendingDecision = decision
    send(localized(label))
    live.pendingDecision = null
    val state = if (lastError == null) CoachLiveTrail.Proposal.State.Answered(accept) else CoachLiveTrail.Proposal.State.Open
    // A sign-out meanwhile took the proposal along.
    if (`for` in live.proposals) live.proposals = live.proposals + (`for` to proposal.copy(state = state))
}

/** What stands behind one answer, asked for when somebody opens it. */
suspend fun CoachConversationStore.loadTrail(`for`: UUID) {
    fun show(state: CoachLiveTrail.TrailState) {
        live.trails = live.trails + (`for` to state)
    }
    val conversationID = serverConversationID
    val messageID = messageIndex.messageID(forEntity = `for`)
    if (conversationID == null || messageID == null) return show(CoachLiveTrail.TrailState.Empty)
    if (live.trails[`for`] == CoachLiveTrail.TrailState.Loading) return
    show(CoachLiveTrail.TrailState.Loading)
    try {
        val rows = trailRows(service.trail(conversationID = conversationID, messageID = messageID), labels = live.labelsByEntity[`for`].orEmpty())
        show(if (rows.isEmpty()) CoachLiveTrail.TrailState.Empty else CoachLiveTrail.TrailState.Loaded(rows))
    } catch (cancellation: CancellationException) {
        live.trails = live.trails - `for`
        throw cancellation
    } catch (error: Exception) {
        HLLog.api.error("Coach trail failed: ${error::class.simpleName}")
        show(CoachLiveTrail.TrailState.Failed)
    }
}

internal suspend fun trailRows(
    trail: CoachServerService.CoachTrail?,
    labels: Map<String, String>,
    serverSendsReach: Boolean = CoachReachReason.serverSendsReach(),
): List<CoachLiveTrail.TrailRow> {
    if (trail == null) return emptyList()
    val steps = trail.entries.mapNotNull { entry ->
        val title = CoachLiveTrail.screened(entry.title)
        val text = CoachLiveTrail.screened(entry.text)
        val known = labels[entry.id]
        val detail = listOfNotNull(title.takeIf { known != null }, text, CoachReachReason.sentence(`for` = entry.reason, serverSendsReach = serverSendsReach))
        (known ?: title)?.let { CoachLiveTrail.TrailRow(id = entry.id, label = it, detail = detail.joinToString("\n").ifEmpty { null }) }
    }
    val recalled = trail.recalled.mapIndexedNotNull { index, fact ->
        CoachLiveTrail.screened(fact)?.let { CoachLiveTrail.TrailRow(id = "recalled-$index", label = localized("coach.trail.recalled"), detail = it) }
    }
    return steps + recalled
}

// inlined: dropPartialAnswer: CoachConversationStore+Helpers.kt
