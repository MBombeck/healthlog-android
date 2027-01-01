package dev.healthlog.android.repositories

import dev.healthlog.android.util.tryOrNull

/** Why the replay holds a row back instead of sending it by itself. */
sealed interface OutboxHoldReason {
    data class ServerRefused(val status: Int) : OutboxHoldReason
    data class ModuleDisabled(val module: String) : OutboxHoldReason
    data object Unmappable : OutboxHoldReason
    data object RefusalNotRecorded : OutboxHoldReason

    /** Every attempt is used up. */
    data object RetryBudgetExhausted : OutboxHoldReason

    /** Its first send is without an answer for longer than the server knows its key. Only the person can say that it should go out. */
    data object UnconfirmedTooLong : OutboxHoldReason

    /** The server has an entry for the same moment. */
    data object TimeTaken : OutboxHoldReason

    /** A take stands near this dose that was entered after it. Only the person knows whether it is the same one. */
    data object TakenSince : OutboxHoldReason

    /** Set aside without an answer of the server: the app could not read its own row, or could not send it. */
    data object Unsendable : OutboxHoldReason

    companion object {
        internal const val parkedPrefix = "parked:"

        /** Reads the mark the replay left in the note of a row. Null for any other note. */
        fun of(parkedMarker: String?): OutboxHoldReason? {
            if (parkedMarker?.startsWith(parkedPrefix) != true) return null
            val body = parkedMarker.removePrefix(parkedPrefix)
            return when {
                body.startsWith("not_stored") -> ServerRefused(status = value("status=", body)?.toIntOrNull() ?: 0)
                body.startsWith("module_disabled") -> ModuleDisabled(module = value("module=", body).orEmpty())
                body.startsWith("unmappable_identifier") -> Unmappable
                else -> RefusalNotRecorded
            }
        }

        private fun value(after: String, body: String): String? =
            body.substringAfter(after, missingDelimiterValue = "").takeWhile { !it.isWhitespace() }.ifEmpty { null }
    }
}

data class OutboxHeldGroup(val reason: OutboxHoldReason, val count: Int)

/** Null when the replay sends it soon. One that used up its attempts goes out less often, and later writes do not wait for it. */
internal fun OutboxQueue.Operation.holdReason(maxAttempts: Int): OutboxHoldReason? =
    OutboxHoldReason.of(parkedMarker = lastError) ?: OutboxHoldReason.RetryBudgetExhausted.takeIf { attempts >= maxAttempts }

/** Whether the row is this account's and the replay would send it. */
internal fun OutboxQueue.Operation.belongs(to: String?): Boolean =
    !delivered && quarantineReason(currentUserID = to) == null && (ownerUserID == null || ownerUserID == to)

/** Why a row is neither sent nor touched. */
enum class OutboxQuarantineReason { unrecognizedKind, unownedWhileSignedIn }

/** A kind of a later version, or a row nobody can be named for while someone is signed in. */
internal fun OutboxQueue.Operation.quarantineReason(currentUserID: String?): OutboxQuarantineReason? = when {
    kind == OutboxKind.unrecognized -> OutboxQuarantineReason.unrecognizedKind
    ownerUserID == null && currentUserID != null -> OutboxQuarantineReason.unownedWhileSignedIn
    else -> null
}

/** "N entries wait for a connection". Also those that are held: the server does not have them, and the page must not say it has. */
internal fun OutboxQueue.waitingCount(ops: List<OutboxQueue.Operation>): Int {
    val user = currentOwnerProvider()
    return ops.count { it.id !in liveSendIDs && it.belongs(to = user) }
}

/** The held rows of the account by reason, the largest group first. [among] leaves out the kinds that are shown one by one. */
suspend fun OutboxQueue.heldGroups(maxAttempts: Int = OutboxReplayService.defaultMaxAttempts, among: (OutboxKind) -> Boolean = { true }): List<OutboxHeldGroup> {
    val user = currentOwnerProvider()
    val reasons = snapshot().filter { it.belongs(to = user) && among(it.kind) }.mapNotNull { it.holdReason(maxAttempts) } +
        unconfirmedSetAside(user).filter { among(it.kind) }.map { OutboxHoldReason.UnconfirmedTooLong }
    return reasons
        .groupingBy { it }.eachCount().map { OutboxHeldGroup(it.key, it.value) }
        .sortedWith(compareByDescending<OutboxHeldGroup> { it.count }.thenBy { it.reason.toString() })
}

/** Rows set aside with their first send unconfirmed. They go out only on the person's word: the server takes a deleted reading back when it comes again. */
internal suspend fun OutboxQueue.unconfirmedSetAside(user: String?): List<OutboxQueue.Operation> =
    deadLetteredOperations().filter { it.belongs(to = user) && OutboxReplayService.unconfirmedSince(it.lastError) != null }

/** "Send again": what the server still refuses is held again with its reason. What was written on a record set aside comes along with it. */
suspend fun OutboxQueue.rearmHeld(maxAttempts: Int = OutboxReplayService.defaultMaxAttempts, among: (OutboxKind) -> Boolean = { true }): Int {
    val user = currentOwnerProvider()
    val held = snapshot().filter { it.belongs(to = user) && among(it.kind) && it.holdReason(maxAttempts) != null }
    val setAside = unconfirmedSetAside(user).filter { among(it.kind) }
    if (held.isEmpty() && setAside.isEmpty()) return 0
    return kotlinx.coroutines.withContext(isolation) {
        (held.count { resolvedStore().rearm(it.id) } + setAside.count { resolvedStore().resubmit(it.id) }).also { broadcast() }
    }
}
internal suspend fun OutboxQueue.takeUnreadableDiscards(ownedBy: String): List<OutboxUnreadableDiscard> =
    kotlinx.coroutines.withContext(isolation) { resolvedStore().takeUnreadableDiscards(ownedBy) }

internal suspend fun OutboxQueue.gap(): OutboxGap = kotlinx.coroutines.withContext(isolation) {
    val store = resolvedStore()
    when {
        !store.isLasting || tryOrNull { store.snapshot() } == null -> OutboxGap.unknown
        store.lossMark?.exists() == true -> OutboxGap.lost
        else -> OutboxGap.landed
    }
}

internal suspend fun OutboxQueue.noteLostDoses(count: Int, ownerUserID: String) =
    kotlinx.coroutines.withContext(isolation) { resolvedStore().noteLostDoses(count, ownerUserID) }

internal suspend fun OutboxQueue.resetAttempts(ownedBy: String): Int = kotlinx.coroutines.withContext(isolation) {
    val markers = listOf(OutboxHoldReason.parkedPrefix, OutboxReplayService.unconfirmedPrefix)
    resolvedStore().resetAttempts(ownedBy, keepingMarkers = markers).also { if (it > 0) broadcast() }
}

// omitted: requeueRetriableRowsOverBudget: see OutboxStore+Held.kt
