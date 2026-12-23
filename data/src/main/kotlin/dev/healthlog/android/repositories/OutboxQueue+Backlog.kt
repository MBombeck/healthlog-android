package dev.healthlog.android.repositories

/** Why the replay holds a row back instead of sending it by itself. */
sealed interface OutboxHoldReason {
    data class ServerRefused(val status: Int) : OutboxHoldReason
    data class ModuleDisabled(val module: String) : OutboxHoldReason
    data object Unmappable : OutboxHoldReason
    data object RefusalNotRecorded : OutboxHoldReason

    /** Every attempt is used up. */
    data object RetryBudgetExhausted : OutboxHoldReason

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

/** Null when the replay will send it, perhaps a little later. */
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

/** "N entries wait for a connection". */
internal fun OutboxQueue.waitingCount(ops: List<OutboxQueue.Operation>, maxAttempts: Int = OutboxReplayService.defaultMaxAttempts): Int {
    val user = currentOwnerProvider()
    return ops.count { it.id !in liveSendIDs && it.belongs(to = user) && it.holdReason(maxAttempts) == null }
}

/** The held rows of the account by reason, the largest group first. */
internal suspend fun OutboxQueue.heldGroups(maxAttempts: Int = OutboxReplayService.defaultMaxAttempts): List<OutboxHeldGroup> {
    val user = currentOwnerProvider()
    return snapshot().filter { it.belongs(to = user) }.mapNotNull { it.holdReason(maxAttempts) }
        .groupingBy { it }.eachCount().map { OutboxHeldGroup(it.key, it.value) }
        .sortedWith(compareByDescending<OutboxHeldGroup> { it.count }.thenBy { it.reason.toString() })
}

/** "Send again": what the server still refuses is held again with its reason. */
internal suspend fun OutboxQueue.rearmHeld(maxAttempts: Int = OutboxReplayService.defaultMaxAttempts): Int {
    val user = currentOwnerProvider()
    val held = snapshot().filter { it.belongs(to = user) && it.holdReason(maxAttempts) != null }
    if (held.isEmpty()) return 0
    return kotlinx.coroutines.withContext(isolation) {
        held.count { resolvedStore().rearm(it.id) }.also { broadcast() }
    }
}

internal suspend fun OutboxQueue.takeUnreadableDiscards(ownedBy: String): List<OutboxUnreadableDiscard> =
    kotlinx.coroutines.withContext(isolation) { resolvedStore().takeUnreadableDiscards(ownedBy) }

internal suspend fun OutboxQueue.resetAttempts(ownedBy: String): Int = kotlinx.coroutines.withContext(isolation) {
    val markers = listOf(OutboxHoldReason.parkedPrefix, OutboxReplayService.unconfirmedPrefix)
    resolvedStore().resetAttempts(ownedBy, keepingMarkers = markers).also { if (it > 0) broadcast() }
}

// omitted: requeueRetriableRowsOverBudget: see OutboxStore+Held.kt
