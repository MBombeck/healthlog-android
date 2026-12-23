package dev.healthlog.android.services

import android.content.Context
import dev.healthlog.android.cache.ReminderLog
import dev.healthlog.android.stores.LogoutClearable
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.tryOrNull
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/** A moment the phone rings at. Two fields, and a guard sees to it that no third one comes: this file is open before anybody has unlocked the phone. */
@Serializable
data class LockedReminder(
    val at: WireDate,
    /** Random. Says nothing about the dose. */
    val id: String,
)

/**
 * The next rings, for a phone that restarted at night and that nobody has
 * unlocked since. The medications lie in the storage that is still closed
 * then, so the notification only says that something is due.
 */
class LockedReminderStore(private val url: File) : LogoutClearable {
    fun read(): List<LockedReminder> = tryOrNull { hlJson.decodeFromString<List<LockedReminder>>(url.readText()) }.orEmpty()

    fun write(reminders: List<LockedReminder>) {
        tryOrNull {
            val temporary = File(url.path + ".tmp")
            temporary.writeText(hlJson.encodeToString(reminders))
            if (!temporary.renameTo(url)) temporary.delete()
        }
    }

    override fun clearOnLogout() {
        url.delete()
    }

    companion object {
        const val filename = "locked-reminders.json"

        /** The one folder of the app that is open before the first unlock. */
        fun directory(context: Context): File =
            context.createDeviceProtectedStorageContext().noBackupFilesDir.resolve("Reminders").also { it.mkdirs() }

        fun open(context: Context) = LockedReminderStore(directory(context).resolve(filename))

        fun log(context: Context) = ReminderLog(directory(context).resolve(ReminderLog.filename))
    }
}
