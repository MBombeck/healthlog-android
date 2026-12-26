package dev.healthlog.android.cache

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * What became of each reminder: when it was planned, when it rang, how it was
 * set and what woke the app. Whether a phone rings on time shows only over
 * days, on the phone itself, so the person who has it can look and pass it on.
 *
 * No medication, no dose, nothing that names an account. Lies in the storage
 * that is open before the first unlock, because the phone may ring then too.
 */
class ReminderLog(private val url: File) {
    /** How the alarm was set. */
    enum class Way { exact, alarmClock, inexact }

    /** What let the app look. */
    enum class Cause { alarm, boot, lockedBoot, update, clock, timeZone, access, refresh, change, launch }

    enum class Outcome {
        /** The notification came. */
        shown,

        /** The phone was locked since its start: the neutral one came. */
        shownLocked,

        /** Taken or skipped before it rang. */
        settled,

        /** The phone could not ring in time, and the dose was over. */
        missed,

        /** Notifications are off. */
        blocked,
    }

    @Serializable
    data class Entry(
        val planned: WireDate,
        val rang: WireDate,
        val way: Way?,
        val cause: Cause,
        val outcome: Outcome,
        val isCritical: Boolean = false,
        val isSnoozed: Boolean = false,
    ) {
        /** Seconds. */
        val deviation: Double
            get() = rang.timeIntervalSince(planned)
    }

    fun read(): List<Entry> = synchronized(lock) { stored() }

    fun note(entry: Entry, now: Instant = HLClock.now()) = synchronized(lock) {
        val since = now.addingTimeInterval(-keptFor)
        write((stored() + entry).filter { it.planned >= since }.takeLast(capacity))
    }

    fun clear() {
        synchronized(lock) { url.delete() }
    }

    /** For whoever measures: one line per ring, times in UTC. [about] says on which phone and with which access. */
    fun text(about: List<String>): String {
        val head = about + "planned | rang | deviation | set | woken by | result"
        val rows = read().map { entry ->
            val kind = listOfNotNull("critical".takeIf { entry.isCritical }, "again".takeIf { entry.isSnoozed })
            (listOf(iso8601(entry.planned), iso8601(entry.rang), "${entry.deviation.toLong()} s", entry.way?.name ?: "unknown", entry.cause.name, entry.outcome.name) + kind)
                .joinToString(" | ")
        }
        return (head + rows).joinToString("\n", postfix = "\n")
    }

    private fun stored(): List<Entry> = tryOrNull { hlJson.decodeFromString<List<Entry>>(url.readText()) }.orEmpty()

    private fun write(entries: List<Entry>) = writeWhole(hlJson.encodeToString(entries), to = url)

    companion object {
        const val filename = "reminder-log.json"

        /** Seconds, two weeks. */
        internal const val keptFor = 14.0 * 24 * 60 * 60
        internal const val capacity = 1000
        private val lock = Any()
    }
}

/** Through a second file that lies on the disk before it takes the name, so neither a crash nor an empty battery leaves half of one. False when nothing was written. */
fun writeWhole(text: String, to: File): Boolean = tryOrNull {
    to.parentFile?.mkdirs()
    val temporary = File(to.path + ".tmp")
    FileOutputStream(temporary).use {
        it.write(text.encodeToByteArray())
        it.fd.sync()
    }
    temporary.renameTo(to).also { if (!it) temporary.delete() }
} ?: false
