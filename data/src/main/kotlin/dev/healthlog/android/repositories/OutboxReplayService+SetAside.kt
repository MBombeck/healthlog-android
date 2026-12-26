package dev.healthlog.android.repositories

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.util.tryOrNull
import java.time.Instant

// **A record set aside, and what was written on it.**
//
// A creation whose first send may have landed is set aside once the server no
// longer knows its key, and goes out only when the person says so. What was
// written on the record meanwhile shares its fate. Without that the change went
// to an id no server knows, was refused and was gone: "send again" then brought
// back the value the person had corrected, or the entry they had deleted.

/** The queue in the order and shape this pass works through it. */
internal suspend fun OutboxReplayService.rowsForPass(now: Instant): List<OutboxQueue.Operation> {
    val rows = outbox.snapshot()
    val user = currentUserProvider()
    val mine = rows.filter { it.belongs(to = user) }
    if (mine.none { it.touchesPhoneRecord }) return rows
    val setAside = outbox.deadLetteredOperations().filter { it.belongs(to = user) }
    var changed = false
    for ((create, note) in unconfirmedCreates(setAside)) {
        for (op in mine.filter { it.depends(on = create) }) {
            retainAsDeadLetter(op, OutboxDiscardNotice.Reason.responseUnreadable, lastError = note, now = now)
            changed = true
        }
    }
    val waiting = mine.mapNotNull { it.ownProvisionalID }
    for (op in setAside.filter { row -> waiting.any { row.depends(on = it) } }) {
        changed = tryOrNull { outbox.resubmitDeadLetter(op.id) } == true || changed
    }
    return (if (changed) outbox.snapshot() else rows).latestFirstPerInstant()
}

/** The phone's ids of the creations set aside unconfirmed, with their note. */
private fun unconfirmedCreates(setAside: List<OutboxQueue.Operation>): Map<String, String?> =
    setAside.filter { OutboxReplayService.unconfirmedSince(it.lastError) != null }
        .mapNotNull { op -> op.ownProvisionalID?.let { it to op.lastError } }.toMap()

/** Whether this row has to do with a record only this phone knows. */
internal val OutboxQueue.Operation.touchesPhoneRecord: Boolean
    get() = ownProvisionalID != null || clientEntityId?.let { OutboxQueue.isProvisionalEntityID(it) } == true || foreignProvisionalIDs.isNotEmpty()

/** The instant the server knows a reading or a mood by. It takes one entry for each and refuses the next. */
internal val OutboxQueue.Operation.instantKey: String?
    get() = when (kind) {
        OutboxKind.createMeasurement -> tryOrNull { OutboxQueue.Payloads.decode<Measurement>(payload) }
            ?.let { "reading:${ownerUserID.orEmpty()}|${it.kind.rawValue}|${it.source.rawValue}|${it.recordedAt.toEpochMilli()}" }
        OutboxKind.logMood -> tryOrNull { OutboxQueue.Payloads.decode<MoodEntry>(payload) }
            ?.let { "mood:${ownerUserID.orEmpty()}|${it.moodLoggedAt.toEpochMilli()}" }
        else -> null
    }

/**
 * Of several entries for one instant the server keeps the one it gets first, so
 * the one made last goes ahead. The others keep their rows: they follow, are
 * refused, and are told instead of vanishing.
 */
internal fun List<OutboxQueue.Operation>.latestFirstPerInstant(): List<OutboxQueue.Operation> {
    val slots = indices.groupBy { this[it].instantKey }.filter { it.key != null && it.value.size > 1 }
    if (slots.isEmpty()) return this
    val ordered = toMutableList()
    for (places in slots.values) places.zip(places.reversed()).forEach { (place, source) -> ordered[place] = this[source] }
    return ordered
}

// omitted: unstampedMetric, stampEntity, namedMetricID: heal rows of iOS 1.7.3; here a metric always carried its id
