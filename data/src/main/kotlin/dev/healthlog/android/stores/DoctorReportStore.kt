package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.HealthRecordExportRequest
import dev.healthlog.android.models.ReportSelection
import dev.healthlog.android.services.DoctorReportService
import dev.healthlog.android.services.ReportFiles
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import java.io.File
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException

/** The report as a file to hand on. A new one takes the place of the last. */
class DoctorReportStore(private val service: DoctorReportService, private val directory: File = ReportFiles.directory) : LogoutClearable {
    var pdfURL: File? by mutableStateOf(null)
        private set
    var isWorking by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set

    /** The error as it came, for what is no [HLError]: a choice the server does not know has a way out of its own. */
    var failure: Exception? by mutableStateOf(null)
        private set

    /** The same file, so the next one or the sign-out can take it away. */
    private var previousURL: File? = null

    /**
     * An empty [selection] is a report without health data. [practiceName] is
     * null when the field was left empty. [range] is a fixed window and takes
     * the place of [days]. [encounterID] is the visit whose open questions are printed.
     */
    suspend fun generate(
        days: Int,
        locale: String,
        selection: ReportSelection,
        practiceName: String? = null,
        range: HealthRecordExportRequest.Range? = null,
        encounterID: String? = null,
    ) {
        isWorking = true
        error = null
        failure = null
        try {
            val data = service.downloadPDF(days, locale, selection, practiceName = practiceName, range = range, encounterID = encounterID)
            previousURL?.delete()
            val url = persist(data)
            previousURL = url
            pdfURL = url
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failed: Exception) {
            error = failed.asHLError()
            failure = failed
        } finally {
            isWorking = false
        }
    }

    override fun clearOnLogout() {
        previousURL?.delete()
        pdfURL = null
        previousURL = null
        isWorking = false
        error = null
        failure = null
    }

    private suspend fun persist(data: ByteArray): File {
        val day = HLClock.now().atZone(ZoneOffset.UTC).toLocalDate()
        return ReportFiles.write(data, filename = "healthlog-report-$day.pdf", directory = directory)
    }
}
