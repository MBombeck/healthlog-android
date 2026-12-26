package dev.healthlog.android.stores

import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.DoctorReportTmpSweeper
import dev.healthlog.android.services.ExportService
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.addingTimeInterval
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Fetches a file and puts it where another app can be given it. */
class ExportStore(private val api: APIClientProtocol, private val directory: File = defaultDirectory) {
    suspend fun downloadFullBackup(format: ExportService.BackupFormat, elevation: String? = null): File {
        val export = ExportService(api).downloadFullBackup(format, elevation)
        return persistExport(export.data, filename = "healthlog-export-${dayStamp()}.${format.rawValue}")
    }

    suspend fun downloadDomainCSV(domain: ExportService.Domain): File {
        val export = ExportService(api).downloadCSV(domain)
        return persistExport(export.data, export.suggestedFilename)
    }

    suspend fun downloadEncryptedBackup(passphrase: String, elevation: String? = null): File {
        val export = ExportService(api).downloadEncryptedBackup(passphrase, elevation)
        return persistExport(export.data, export.suggestedFilename)
    }

    internal suspend fun persistExport(data: ByteArray, filename: String): File = withContext(Dispatchers.IO) {
        directory.mkdirs()
        // Whole or not at all: a file cut off by a full disk must not be shared as a backup.
        val partial = File(directory, "$filename.part")
        try {
            partial.writeBytes(data)
            File(directory, filename).also { check(partial.renameTo(it)) }
        } finally {
            partial.delete()
        }
    }

    companion object {
        /** `FileManager.default.temporaryDirectory`: the cache of the app, in a folder of its own, because only this folder is ever handed out. */
        val defaultDirectory: File
            get() = File(System.getProperty("java.io.tmpdir") ?: ".", "exports")

        internal fun dayStamp(): String = HLClock.now().atZone(ZoneOffset.UTC).toLocalDate().toString()

        /** The full and the encrypted backup. iOS sweeps the reports and the lists and leaves these two to the system; they hold everything, so here they go as well. */
        private val backupPrefixes = listOf("healthlog-export-", "healthlog-backup-")

        /** The originals of the vault that were shared, under their own names, so in a folder of their own. */
        const val documentsFolder = "documents"

        /** What was exported a day ago or earlier goes when the app comes back to the front. */
        fun sweepOldFiles(directory: File = defaultDirectory, now: Instant = HLClock.now()) {
            DoctorReportTmpSweeper.sweep(directory, now)
            val cutoff = now.addingTimeInterval(-DoctorReportTmpSweeper.defaultTTL)
            for (file in directory.listFiles().orEmpty()) {
                val written = file.lastModified()
                if (backupPrefixes.any { file.name.startsWith(it) } && written > 0 && Instant.ofEpochMilli(written) < cutoff) file.delete()
            }
            for (file in File(directory, documentsFolder).listFiles().orEmpty()) if (Instant.ofEpochMilli(file.lastModified()) < cutoff) file.delete()
        }

        /** The system clears the cache when it wants to. A sign-out does not wait for it. */
        fun removeFiles(directory: File = defaultDirectory) {
            directory.deleteRecursively()
        }
    }
}

/** From `AppContainer+ExportStore.swift`. */
fun AppContainer.makeExportStore(): ExportStore = ExportStore(api)

/** From `AppContainer+ExportStore.swift`. */
fun AppContainer.makeImportStore(): ImportStore = ImportStore(dev.healthlog.android.services.ImportService(api))

// inlined: persist, ExportPersistenceWriter, handler, write, live: `persistExport`
// omitted: FHIRAssembly, FHIRAssemblyOutcome, assembled, empty, unavailable, assembleFHIR, json, source, fetchLabsBlock, fetchIllnessBlock, fetchImagingBlock, hasSavedReportSelection, writeData, persistFHIR, fhirStamp, downloadHealthRecordPackage: the report for a doctor, with the sharing package
// omitted: ImportPhase, idle, uploading, polling, done, failed, importPhase, resetImport, cancelImport, startAppleHealthImport, applyPollSnapshot, settings_applehealth_import_error_generic, settings_applehealth_import_error_timeout: the archive of Apple Health, with the page of the health data
// inlined: ExportPersistence: `persistExport`
// omitted: writeFHIR: the report for a doctor, with the sharing package
// omitted: makeReportPracticeNameStore, makeReportSelectionStore, makeUnifiedSharingStore: the same
