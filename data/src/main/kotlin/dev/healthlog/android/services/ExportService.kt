package dev.healthlog.android.services

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HTTPURLResponse
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.percentDecode
import dev.healthlog.android.util.trimmingWhitespaces
import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ByteArraySerializer

/** Files the server writes of the record, as they come. */
class ExportService(private val api: APIClientProtocol) {
    enum class Domain(override val rawValue: String) : RawRepresentable {
        measurements("measurements"),
        mood("mood"),
        medications("medications"),
    }

    class CSVExport(val data: ByteArray, val suggestedFilename: String)

    suspend fun downloadCSV(domain: Domain, query: List<Pair<String, String>> = emptyList()): CSVExport {
        val (data, response) = api.download(
            APIRequest(ByteArraySerializer(), HTTPMethod.get, "/api/export/${domain.rawValue}", query = query, extraHeaders = mapOf("Accept" to "text/csv")),
        )
        // An error page of a proxy must not become a file of health data.
        if (response.value("Content-Type")?.contains("text/csv") != true) throw HLError.Server(response.statusCode, code = null, message = "Expected text/csv")
        return CSVExport(data, filename(from = response, domain = domain))
    }

    enum class BackupFormat(override val rawValue: String) : RawRepresentable {
        json("json"),
        csv("csv"),
        ;

        val acceptHeader: String
            get() = when (this) {
                json -> "application/json"
                csv -> "text/csv"
            }
    }

    class BackupExport(val data: ByteArray, val fileExtension: String)

    suspend fun downloadFullBackup(format: BackupFormat, elevation: String? = null): BackupExport {
        val req = APIRequest(
            ByteArraySerializer(), HTTPMethod.get, "/api/export", query = listOf("format" to format.rawValue, "type" to "all"),
            extraHeaders = mapOf("Accept" to format.acceptHeader),
        ).withStepUpElevation(elevation)
        return BackupExport(api.download(req).first, format.rawValue)
    }

    class EncryptedBackup(val data: ByteArray, val suggestedFilename: String)

    @Serializable
    private class PassphraseBody(val passphrase: String)

    suspend fun downloadEncryptedBackup(passphrase: String, elevation: String? = null): EncryptedBackup {
        val req = APIRequest(
            ByteArraySerializer(), HTTPMethod.post, "/api/export/encrypted", body = encodeJSON(PassphraseBody(passphrase)),
            extraHeaders = mapOf("Accept" to "application/octet-stream"),
        ).withStepUpElevation(elevation)
        val (data, response) = api.download(req)
        return EncryptedBackup(data, encryptedFilename(from = response))
    }

    companion object {
        private fun stamp(): String = LocalDate.ofInstant(HLClock.now(), java.time.ZoneOffset.UTC).toString()

        internal fun encryptedFilename(from: HTTPURLResponse): String = named(from) ?: "healthlog-backup-${stamp()}.hlx"

        internal fun filename(from: HTTPURLResponse, domain: Domain): String = named(from) ?: "healthlog-${domain.rawValue}-${stamp()}.csv"

        private fun named(response: HTTPURLResponse): String? = response.value("Content-Disposition")?.let(::parseContentDispositionFilename)

        /** `filename*=` with its own encoding wins over the plain `filename=`. A folder in the name is cut off: it becomes a file on this device. */
        internal fun parseContentDispositionFilename(header: String): String? {
            val parts = header.split(';').map { it.trimmingWhitespaces() }
            for (part in parts.filter { it.lowercase().startsWith("filename*=") }) {
                val encoded = part.drop("filename*=".length).substringAfter("''", missingDelimiterValue = "")
                if (encoded.isNotEmpty()) percentDecode(encoded).lastPathComponent()?.let { return it }
            }
            for (part in parts.filter { it.lowercase().startsWith("filename=") }) {
                part.drop("filename=".length).trim('"').lastPathComponent()?.let { return it }
            }
            return null
        }

        private fun String.lastPathComponent(): String? = substringAfterLast('/').substringAfterLast('\\').takeIf { it.isNotEmpty() && it != "." && it != ".." }
    }
}

// omitted: PackageExport, HealthRecordExportRequest, downloadHealthRecordPackage, packageFilename, /api/export/health-record: the package for a doctor, with the sharing package
