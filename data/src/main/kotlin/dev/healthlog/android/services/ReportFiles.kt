package dev.healthlog.android.services

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Writes a report where another app can be given it. iOS does this in `ExportPersistence.swift`; what may lie here and for how long says [DoctorReportTmpSweeper]. */
object ReportFiles {
    /** The cache of the app, in a folder of its own, because only this folder is ever handed out. */
    val directory: File
        get() = File(System.getProperty("java.io.tmpdir") ?: ".", "exports")

    /** Whole or not at all: a file cut off by a full disk must not go to a doctor. */
    suspend fun write(data: ByteArray, filename: String, directory: File): File = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val partial = File(directory, "$filename.part")
        try {
            partial.writeBytes(data)
            File(directory, filename).also { check(partial.renameTo(it)) { "The file could not be put in its place" } }
        } finally {
            partial.delete()
        }
    }
}
