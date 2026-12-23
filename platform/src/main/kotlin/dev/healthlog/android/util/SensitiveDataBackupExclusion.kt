package dev.healthlog.android.util

import android.content.Context
import java.io.File

/**
 * iOS marks every folder with health data as "not for the backup". On Android
 * the manifest says it once for the whole app, `allowBackup` and the rules of
 * the transfer to a new phone. What remains is the folder such files go to.
 */
object SensitiveDataBackupExclusion {
    fun prepareDirectory(context: Context): File = context.applicationContext.noBackupFilesDir.resolve("HealthLog").also { it.mkdirs() }
}
