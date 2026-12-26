package dev.healthlog.android.widgetshared

import dev.healthlog.android.cache.writeWhole
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.ReminderIntakeReceipt
import dev.healthlog.android.repositories.UnansweredIntake
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import java.io.File
import java.time.Instant
import kotlin.math.abs
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * Doses taken while the app was not on the screen. The next time it opens it
 * offers to undo the newest one, for a thumb that hit the wrong button.
 *
 * Each entry names the row this device wrote. A dose somebody else recorded in
 * the same slot is never offered.
 */
class ExternalTakeLog(private val url: File?) {
    /** Only a word in the file. */
    object Source {
        const val notification = "notification"
        const val alarm = "alarm"
    }

    /** What finds the row again: its id, or the key of a write that still waits. */
    data class Binding(
        val rowID: String?,
        val idempotencyKey: String?,
        /** The version the answer to the write named. An edit since then keeps the key. */
        val syncVersion: Int? = null,
    ) {
        val isEmpty: Boolean
            get() = rowID.isNullOrEmpty() && idempotencyKey.isNullOrEmpty()

        companion object {
            /** Null when nothing was written, or the dose is somebody else's. */
            fun forCommit(error: Throwable?, receipt: ReminderIntakeReceipt?, idempotencyKey: String): Binding? = when {
                error == null -> Binding(rowID = receipt?.rowID, idempotencyKey = idempotencyKey, syncVersion = receipt?.syncVersion)
                error is MedicationAlreadyTaken -> null
                error is HLError && error.shouldPersistToOutbox -> Binding(rowID = null, idempotencyKey = idempotencyKey)
                else -> null
            }
        }
    }

    @Serializable
    data class Entry(
        val medicationId: String,
        val scheduledFor: WireDate,
        val source: String,
        val at: WireDate,
        val rowID: String? = null,
        val idempotencyKey: String? = null,
        val syncVersion: Int? = null,
        /** When the dose was taken, as it was sent. */
        val takenAt: WireDate? = null,
    ) {
        /** What the undo has to prove. Null for an entry that says less: such a dose is never offered. */
        internal val ownMark: UnansweredIntake?
            get() = if (idempotencyKey == null || takenAt == null) {
                null
            } else {
                UnansweredIntake(
                    medicationId, idempotencyKey, rowId = rowID, slotAt = scheduledFor, takenAt = takenAt, isAnswered = rowID != null, syncVersion = syncVersion,
                )
            }
    }

    /** Without a binding nothing is noted. */
    fun record(
        medicationId: String,
        scheduledFor: Instant,
        source: String,
        binding: Binding?,
        takenAt: Instant,
        now: Instant = HLClock.now(),
    ) {
        if (binding == null || binding.isEmpty) return
        synchronized(lock) {
            val others = read().filterNot { it.medicationId == medicationId && abs(it.scheduledFor.timeIntervalSince(scheduledFor)) < 1 }
            val entry = Entry(medicationId, scheduledFor, source, now, binding.rowID, binding.idempotencyKey, binding.syncVersion, takenAt)
            write((others + entry).takeLast(capacity))
        }
    }

    fun read(): List<Entry> = url?.let { file -> tryOrNull { hlJson.decodeFromString<List<Entry>>(file.readText()) } }.orEmpty()

    /** The newest one that can be undone, once. A newer one whose row is not in the list yet waits for the next time. */
    fun takeOffer(now: Instant = HLClock.now(), isUndoable: (Entry) -> Boolean = { true }): Entry? = synchronized(lock) {
        val entries = read()
        if (entries.isEmpty()) return null
        val live = entries.filter { isInWindow(it, now) }
        val offer = live.filter(isUndoable).maxByOrNull { it.at }
        val kept = live.filter { offer == null || it.at > offer.at }
        if (kept.isEmpty()) clear() else if (kept != entries) write(kept)
        offer
    }

    /** The server refused it, or somebody else was first: there is nothing to undo. */
    fun forget(idempotencyKey: String) = synchronized(lock) {
        val entries = read()
        val kept = entries.filter { it.idempotencyKey != idempotencyKey }
        if (kept != entries) write(kept)
    }

    fun clear() {
        url?.delete()
    }

    private fun write(entries: List<Entry>) {
        writeWhole(hlJson.encodeToString(entries), to = url ?: return)
    }

    companion object {
        const val filename = "external-takes.json"

        /** Seconds. "Just now" is over after that. */
        const val offerWindow = 30.0 * 60
        internal const val capacity = 8
        private val lock = Any()

        internal fun isInWindow(entry: Entry, now: Instant): Boolean = now.timeIntervalSince(entry.at) in 0.0..offerWindow
    }
}

// omitted: widget, liveActivity, watch: come with those packages
// omitted: offer: takeOffer does it
// omitted: recordUnlocked, takeOfferUnlocked, locked: one process, so a lock in memory
