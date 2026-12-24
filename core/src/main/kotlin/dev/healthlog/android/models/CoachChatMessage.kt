package dev.healthlog.android.models

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.RawRepresentable
import java.time.Instant
import java.util.UUID

/** One turn of the conversation as the phone keeps it. */
data class CoachChatMessage(
    val id: UUID = UUID.randomUUID(),
    /** Whose it is. Another account on this phone never sees it. */
    val userID: String,
    val role: CoachChatRole,
    val text: String,
    val createdAt: Instant = HLClock.now(),
) {
    companion object {
        /** While nobody is signed in. No id of an account looks like it. */
        const val signedOutUserID = "__standalone__"
    }
}

enum class CoachChatRole(override val rawValue: String) : RawRepresentable { user("user"), assistant("assistant") }

// omitted: CoachChatSchemaV1, versionIdentifier, models: the table comes with the store of the coach, which iOS is rebuilding
// inlined: roleRaw: the role itself, an unknown word reads as the assistant
