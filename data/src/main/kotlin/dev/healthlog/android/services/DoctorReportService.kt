package dev.healthlog.android.services

import dev.healthlog.android.models.HealthRecordExportError
import dev.healthlog.android.models.HealthRecordExportRequest
import dev.healthlog.android.models.ReportFormat
import dev.healthlog.android.models.ReportSelection
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.encodeJSON

/** The report as a PDF, made by the server. */
class DoctorReportService(private val api: APIClientProtocol) {
    suspend fun downloadPDF(
        days: Int,
        locale: String = "de",
        selection: ReportSelection,
        practiceName: String? = null,
        range: HealthRecordExportRequest.Range? = null,
        encounterID: String? = null,
    ): ByteArray {
        val body = HealthRecordExportRequest(
            format = ReportFormat.pdf,
            selection = selection,
            range = range ?: HealthRecordExportRequest.Range(days = days),
            locale = locale,
            practiceName = practiceName,
            encounterId = encounterID,
        )
        val request = APIRequest<ByteArray>(
            method = HTTPMethod.post,
            path = "/api/export/health-record",
            body = encodeJSON(body),
            extraHeaders = mapOf("Accept" to "application/pdf"),
        )
        try {
            val (data, response) = api.download(request)
            if (response.value(forHTTPHeaderField = "Content-Type")?.contains("application/pdf") != true) {
                throw HLError.Server(response.statusCode, code = null, message = "Erwartete application/pdf")
            }
            return data
        } catch (error: HLError) {
            throw HealthRecordExportError.mapped(error)
        }
    }
}
