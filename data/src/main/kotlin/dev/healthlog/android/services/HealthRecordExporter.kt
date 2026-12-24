package dev.healthlog.android.services

import dev.healthlog.android.fhir.ServerFHIREverythingService
import dev.healthlog.android.models.HealthRecordExportError
import dev.healthlog.android.models.HealthRecordExportRequest
import dev.healthlog.android.repositories.ReportSelectionRepository
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HTTPURLResponse
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.percentDecode
import dev.healthlog.android.util.trimmingWhitespaces
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlinx.coroutines.CancellationException

/**
 * The two files for a doctor beside the PDF: the package and the FHIR bundle.
 * On iOS they stand in `ExportStore.swift` and `ExportService.swift`, whose
 * backups belong to the settings.
 */
class HealthRecordExporter(private val api: APIClientProtocol, private val directory: File = ReportFiles.directory) {
    /** A ZIP with the PDF, the FHIR bundle and a text about them. */
    suspend fun downloadHealthRecordPackage(request: HealthRecordExportRequest): File {
        val message = APIRequest<ByteArray>(
            method = HTTPMethod.post,
            path = "/api/export/health-record",
            body = encodeJSON(request),
            extraHeaders = mapOf("Accept" to "application/zip"),
        )
        val (data, response) = try {
            api.download(message)
        } catch (error: HLError) {
            throw HealthRecordExportError.mapped(error)
        }
        // An error page of a proxy must not become a file of health data.
        if (response.value(forHTTPHeaderField = "Content-Type")?.contains("application/zip") != true) {
            throw HLError.Server(response.statusCode, code = null, message = "Expected application/zip")
        }
        return ReportFiles.write(data, filename = packageFilename(from = response), directory = directory)
    }

    /** "No file" has two very different reasons, and the page has a way out for one of them. */
    sealed interface FHIRAssemblyOutcome {
        class Assembled(val json: ByteArray) : FHIRAssemblyOutcome

        /** The choice of the account admits nothing, or it never made one. */
        data class Empty(val hasSavedSelection: Boolean) : FHIRAssemblyOutcome
        data object Unavailable : FHIRAssemblyOutcome
    }

    /** An empty bundle is no export: the file would look like one and carry nothing. */
    suspend fun assembleFHIR(isBackendReachable: Boolean): FHIRAssemblyOutcome {
        if (!isBackendReachable) return FHIRAssemblyOutcome.Unavailable
        val bundle = try {
            ServerFHIREverythingService(api).fetchEverything()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            HLLog.api.info("FHIR \$everything fetch failed")
            return FHIRAssemblyOutcome.Unavailable
        }
        if (bundle.isEmpty) return FHIRAssemblyOutcome.Empty(hasSavedSelection = hasSavedReportSelection())
        return FHIRAssemblyOutcome.Assembled(bundle.json)
    }

    /** When nobody knows, the page does not send a person to save what may be saved already. */
    private suspend fun hasSavedReportSelection(): Boolean = try {
        ReportSelectionRepository(api).fetch() != null
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        true
    }

    suspend fun persistFHIR(json: ByteArray, generatedAt: Instant): File =
        ReportFiles.write(json, filename = "healthlog-fhir-${fhirStamp(generatedAt)}.fhir.json", directory = directory)

    companion object {
        internal fun packageFilename(from: HTTPURLResponse): String =
            from.value(forHTTPHeaderField = "Content-Disposition")?.let(::parseContentDispositionFilename)
                ?: "healthlog-health-record-${HLClock.now().atZone(ZoneOffset.UTC).toLocalDate()}.zip"

        internal fun fhirStamp(date: Instant): String = date.atZone(HLClock.zone()).run {
            String.format(Locale.ROOT, "%04d%02d%02d-%02d%02d%02d", year, monthValue, dayOfMonth, hour, minute, second)
        }

        /** `filename*=` with its own encoding wins over the plain one. A folder in the name is cut off: it becomes a file on this phone. */
        internal fun parseContentDispositionFilename(header: String): String? {
            val parts = header.split(';').map { it.trimmingWhitespaces() }
            fun values(prefix: String) = parts.filter { it.lowercase().startsWith(prefix) }.map { it.drop(prefix.length) }
            val names = values("filename*=").map { percentDecode(it.substringAfter("''", missingDelimiterValue = "")) } +
                values("filename=").map { it.trim('"') }
            return names.map { it.substringAfterLast('/').substringAfterLast('\\') }.firstOrNull { it !in setOf("", ".", "..") }
        }
    }
}
