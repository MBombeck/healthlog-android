package dev.healthlog.android.services

import dev.healthlog.android.models.CSVImportResult

class ImportService(private val api: APIClientProtocol) {
    /** With [dryRun] the server only says what it would do. */
    suspend fun importCSV(csv: String, dryRun: Boolean): CSVImportResult = api.send(
        APIRequest<CSVImportResult>(
            HTTPMethod.post, "/api/import/csv", query = if (dryRun) listOf("dryRun" to "1") else emptyList(), body = csv.encodeToByteArray(),
            extraHeaders = mapOf("Content-Type" to "text/csv"),
        ),
    )
}
