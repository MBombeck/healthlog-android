package dev.healthlog.android.services.ai

import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.isAtLeast
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import kotlinx.serialization.Serializable

/** Null when there is nothing behind the answer, or nothing that may be shown. */
suspend fun CoachServerService.trail(conversationID: String, messageID: String): CoachServerService.CoachTrail? {
    if (!isPathSafe(conversationID) || !isPathSafe(messageID)) throw CoachServerError.Decode("unsafe trail id")
    return api.send(APIRequest.get<CoachTrailPayload>("/api/insights/chat/$conversationID/messages/$messageID/trail")).trail
}

private val pathSafe = Regex("[A-Za-z0-9_-]{1,64}")

/** The ids of the server look like this. Nothing else gets into a path. */
internal fun isPathSafe(id: String): Boolean = pathSafe.matches(id)

@Serializable
data class CoachTrailPayload(val trail: CoachServerService.CoachTrail? = null)

/** Why a step brought nothing: everything lies further back than the coach may look. */
object CoachReachReason {
    const val outsideReach = "outside_reach"

    /** Before it, servers said the same of something else. */
    const val minimumServerVersion = "1.47.1"

    fun serverSendsReach(defaults: UserDefaults = UserDefaults.standard): Boolean = KnownServerVersion.isAtLeast(minimumServerVersion, defaults)

    fun sentence(`for`: String?, serverSendsReach: Boolean): String? =
        if (`for` == outsideReach && serverSendsReach) localized("coach.reach.outsideReach") else null

    fun sentence(`for`: String?, defaults: UserDefaults = UserDefaults.standard): String? = sentence(`for`, serverSendsReach(defaults))
}

// inlined: CoachActivity, CoachMemoryNote, CoachPlanProposal, TurnDecision, MemoryAnswer, PlanAnswer, CoachTrail: inside CoachServerService
// inlined: Entry, entries, recalled, accept, category, fact, id, ifCue, label, memory, messageId, phase, plan, planId, proposal: fields of the types there
// inlined: proposalId, reason, reviewInDays, status, target, text, thenAction, title: fields of the types there
// inlined: LenientFrameValue, value: `tryDecode`
