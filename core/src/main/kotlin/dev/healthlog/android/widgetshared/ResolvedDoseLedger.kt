package dev.healthlog.android.widgetshared

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import java.io.File
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * The doses that are settled, as this device learned them: by its own write,
 * or by a push. The card, the reminders and the widget read it. An entry older
 * than a day and a half goes with the next write, unless its own write still waits:
 * a phone can be without a connection for days.
 *
 * [listAsOf] is the server's moment of the newest list the app applied. What
 * the server recorded before it is in that list already.
 */
class ResolvedDoseLedger(private val url: File?) {
    /** What [record] did with an entry. */
    sealed interface RecordOutcome {
        /** Written; it speaks for its slot now. */
        data object Recorded : RecordOutcome

        /** Not written: the list is newer and says what is true. */
        data object KnownToList : RecordOutcome

        /** Not written: there is a newer word on the slot, this one came late. */
        data class Superseded(val by: ResolvedDose) : RecordOutcome
    }

    private data class Stored(val entries: List<ResolvedDose> = emptyList(), val listAsOf: Instant? = null)

    /** Writes [dose] as the word on its slot. */
    fun record(dose: ResolvedDose, now: Instant = HLClock.now()): RecordOutcome {
        var outcome: RecordOutcome = RecordOutcome.Recorded
        mutate { before ->
            val stored = before.copy(entries = before.entries.filter { (it.isAwaitingUpload && !it.isReopened) || now.timeIntervalSince(it.recordedAt) <= maxAge })
            val sameSlot = { entry: ResolvedDose -> entry.isSameSlot(medicationId = dose.medicationId, slotAt = dose.slotAt) }
            val asOf = dose.asOf
            if (asOf != null) {
                val newer = stored.entries.lastOrNull { entry -> sameSlot(entry) && entry.asOf?.let { it > asOf } == true }
                if (newer != null) {
                    outcome = RecordOutcome.Superseded(by = newer)
                    return@mutate stored
                }
                if (stored.listAsOf != null && !dose.isNewer(than = null, listAsOf = stored.listAsOf)) {
                    // What the ledger says about an earlier state goes with it.
                    outcome = RecordOutcome.KnownToList
                    return@mutate stored.copy(
                        entries = stored.entries.filterNot { sameSlot(it) && it.asOf != null && !it.isAwaitingUpload },
                    )
                }
            }
            val remaining = if (dose.isReopened) {
                stored.entries.filterNot { sameSlot(it) && !it.isAwaitingUpload }
            } else {
                stored.entries.filterNot { entry ->
                    if (entry.isReopened) return@filterNot !dose.isExtra && sameSlot(entry)
                    entry.medicationId == dose.medicationId && entry.isExtra == dose.isExtra && abs(entry.slotAt.timeIntervalSince(dose.slotAt)) < 1
                }
            }
            stored.copy(entries = remaining + dose)
        }
        return outcome
    }

    /**
     * The outbox is done with an own write. Landed, the entry stays like any
     * other. Given up, it goes and the dose is open again: one that was never
     * saved must not count as settled. True when there was such an entry.
     */
    fun settleOwnWrite(writeKey: String, landed: Boolean, now: Instant = HLClock.now()): Boolean {
        var found = false
        mutate { stored ->
            val index = stored.entries.indexOfFirst { it.writeKey == writeKey }
            if (index < 0) return@mutate stored
            found = true
            val entry = stored.entries[index]
            val rest = stored.entries.filterIndexed { position, _ -> position != index }
            if (!landed) return@mutate stored.copy(entries = rest)
            stored.copy(entries = rest + entry.copy(recordedAt = now, awaitsUpload = null))
        }
        return found
    }

    /** The dose was undone here: this device's own entries for the slot go. */
    fun removeOwnWrites(medicationId: String, slotAt: Instant) = mutate { stored ->
        stored.copy(
            entries = stored.entries.filterNot {
                it.origin == ResolvedDose.ownWriteOrigin && it.isSameSlot(medicationId = medicationId, slotAt = slotAt)
            },
        )
    }

    /** Every dose and skip of the slot goes, whoever wrote it. A note that it is open again stays. */
    fun forgetSlot(medicationId: String, slotAt: Instant) = mutate { stored ->
        stored.copy(entries = stored.entries.filterNot { !it.isReopened && it.isSameSlot(medicationId = medicationId, slotAt = slotAt) })
    }

    /** The settled doses, never a slot that is open again, and no extra take. */
    fun read(): List<ResolvedDose> = notes().filter { !it.isExtra }

    /** Every take and skip, on a slot or not: for who asks what became of a write. */
    fun notes(): List<ResolvedDose> = stored().entries.filter { !it.isReopened }

    /** The takes without a slot that a list from [recordedAfter] does not know yet. */
    fun extraTakes(recordedAfter: Instant?, listAsOf: Instant? = null): List<ResolvedDose> =
        notes().filter { it.isExtra && it.speaks(after = recordedAfter, listAsOf = listAsOf) }

    /** The slots a push reported open again. */
    fun reopenings(): List<ResolvedDose> = stored().entries.filter { it.isReopened }

    val listAsOf: Instant?
        get() = stored().listAsOf

    /** Whether the slot is settled, held against a state from [recordedAfter]: a newer one already has the server's answer. */
    fun contains(medicationId: String, slotAt: Instant, recordedAfter: Instant? = null, listAsOf: Instant? = null): Boolean =
        read().any { it.isSameSlot(medicationId = medicationId, slotAt = slotAt) && it.speaks(after = recordedAfter, listAsOf = listAsOf) }

    /** [listEnds] is the end of the day the list is of: about a dose after it the list says nothing. */
    fun entries(recordedAfter: Instant?, listAsOf: Instant? = null, listEnds: Instant? = null): List<ResolvedDose> =
        read().filter { it.isPast(listEnds) || it.speaks(after = recordedAfter, listAsOf = listAsOf) }

    private fun ResolvedDose.isPast(listEnds: Instant?): Boolean = listEnds != null && slotAt >= listEnds

    /**
     * A new list is there: what it already knows goes, so a dose deleted on
     * the web is open again everywhere. Says how many went. [listAsOf] is kept
     * and only moves forward.
     * A dose of midnight taken shortly before stays, see [entries]: today's list has no row for it.
     */
    fun prune(recordedBefore: Instant, listAsOf: Instant? = null, listEnds: Instant? = null): Int {
        var dropped = 0
        mutate { stored ->
            val kept = stored.entries.filter { it.isPast(listEnds) || it.speaks(after = recordedBefore, listAsOf = listAsOf) }
            dropped = stored.entries.size - kept.size
            stored.copy(entries = kept, listAsOf = if (listAsOf == null) stored.listAsOf else maxOf(stored.listAsOf ?: listAsOf, listAsOf))
        }
        return dropped
    }

    /** With the account that leaves. */
    fun clear() = mutate { Stored() }

    /** Read, change and write as one step. iOS locks a file, because extensions write too; here all writers share the process. */
    private fun mutate(change: (Stored) -> Stored) {
        val url = url ?: return
        synchronized(locks.computeIfAbsent(url.absolutePath) { Any() }) {
            val before = stored()
            val after = change(before)
            if (after.entries != before.entries) write(after.entries)
            if (after.listAsOf != before.listAsOf) write(listAsOf = after.listAsOf)
        }
    }

    private fun stored(): Stored {
        val url = url ?: return Stored()
        // Whoever shows a dose reads again when any writer changed the file. Nothing observes a file.
        revision
        val entries = tryOrNull { hlJson.decodeFromString<List<ResolvedDose>>(url.readText()) } ?: emptyList()
        val milliseconds = tryOrNull { listInstantURL(url).readText() }?.trimmingWhitespacesAndNewlines()?.toLongOrNull()
        return Stored(entries = entries, listAsOf = milliseconds?.let { Instant.ofEpochMilli(it) })
    }

    private fun write(entries: List<ResolvedDose>) {
        val url = url ?: return
        write(hlJson.encodeToString(entries), to = url)
        synchronized(locks) { revision += 1 }
    }

    /** Milliseconds as text; without a moment there is no file. */
    private fun write(listAsOf: Instant?) {
        val target = listInstantURL(url ?: return)
        if (listAsOf == null) {
            target.delete()
        } else {
            write(listAsOf.toEpochMilli().toString(), to = target)
        }
    }

    companion object {
        const val filename = "resolved-doses.json"

        /** Beside [filename]. Both are the account's and go with it. */
        const val listInstantFilename = "$filename.asof"

        /** Seconds. */
        const val maxAge = 36.0 * 60 * 60

        private val locks = ConcurrentHashMap<String, Any>()

        /** One for all ledgers: the reminders and the pages hold one each on the same file. */
        private var revision by mutableIntStateOf(0)

        private fun listInstantURL(url: File): File = File(url.path + ".asof")

        /** Through a second file, so a crash leaves the old one whole. A failed write is a missing entry, nothing more. */
        private fun write(data: String, to: File) {
            tryOrNull {
                val temporary = File(to.path + ".tmp")
                temporary.writeText(data)
                if (!temporary.renameTo(to)) temporary.delete()
            }
        }
    }
}
// omitted: sharedURL: the app hands in a file of its own directory, there is no App Group

/** Whether the push leaves its slot open: then no reminder is withdrawn. */
fun ResolvedDoseLedger.RecordOutcome.leavesSlotOpen(dose: ResolvedDose): Boolean =
    dose.isReopened || (this is ResolvedDoseLedger.RecordOutcome.Superseded && by.isReopened)

/** Which reminders a settled dose withdraws: those of the medication whose slot lies close to it. */
object ResolvedReminderPlan {
    /** Seconds. Two doses of one medication can lie half an hour apart. */
    const val driftTolerance = 5.0 * 60

    /** A notification, shown or planned, as far as it matters here. */
    data class Reminder(
        val identifier: String,
        val medicationId: String?,
        /** The slot it stands for, null when it cannot be told. */
        val slotAt: Instant?,
        val repeats: Boolean = false,
    )

    /** Null for the slot falls back to the moment it fires. */
    fun reminder(identifier: String, userInfo: Map<String, Any?>, firesAt: Instant?, repeats: Boolean = false): Reminder = Reminder(
        identifier = identifier,
        medicationId = userInfo["medicationId"] as? String,
        slotAt = if (repeats) firesAt else MedicationIntakeRecordedPush.date(userInfo["scheduledFor"]) ?: firesAt,
        repeats = repeats,
    )

    fun isResolved(reminder: Reminder, by: List<ResolvedDose>): Boolean {
        val medicationId = reminder.medicationId ?: return false
        val slotAt = reminder.slotAt ?: return false
        return by.any { it.medicationId == medicationId && abs(it.slotAt.timeIntervalSince(slotAt)) <= driftTolerance }
    }

    fun identifiersToRemove(reminders: List<Reminder>, doses: List<ResolvedDose>): List<String> =
        reminders.filter { isResolved(it, by = doses) }.map { it.identifier }
}
// omitted: carryHorizonDays, carryMaximumDays, pendingRequestLimit, pendingReserve, carryBudget, carryTailBody, carryDates: replace a repeating request within iOS's limit of 64; Android plans each alarm on its own
// omitted: ResolvedReminderWithdrawal, PendingScope, includingScheduler, outsideScheduler, request, trigger, schedulerPrefix, withdraw, replacePending, Carried, tailContent: notifications belong to platform
// omitted: plannedSlot, plannedSlotKey, accountTimeZoneKey: what a planned notification of iOS carries; an alarm here is planned with its slot
