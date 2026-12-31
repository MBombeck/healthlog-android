package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.CSVImportResult
import dev.healthlog.android.services.ImportService
import dev.healthlog.android.util.FileTooLarge
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.readWithin
import java.io.InputStream
import java.nio.charset.CharacterCodingException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads a CSV file, lets the server say what it would do, and sends it for good after a yes. */
class ImportStore(private val service: ImportService) : LogoutClearable {
    sealed interface Phase {
        data object Idle : Phase
        data object Previewing : Phase
        data class Previewed(val result: CSVImportResult) : Phase
        data object Importing : Phase
        data class Done(val result: CSVImportResult) : Phase
        data class Failed(val message: String) : Phase
    }

    var phase: Phase by mutableStateOf(Phase.Idle)
        private set
    private var pendingCSV: String? = null

    /** [open] hands out the picked file; null when it is gone. */
    suspend fun preview(open: () -> InputStream?) {
        phase = Phase.Previewing
        val csv = try {
            withContext(Dispatchers.IO) {
                val data = (open() ?: throw java.io.IOException("no stream")).readWithin(maxBytes)
                Charsets.UTF_8.newDecoder().decode(data.asByteBuffer()).toString()
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: CharacterCodingException) {
            phase = Phase.Failed(localized("import.error.not_utf8"))
            return
        } catch (_: FileTooLarge) {
            phase = Phase.Failed(localized("documents.error.fileTooLarge", "16 MB"))
            return
        } catch (_: Exception) {
            phase = Phase.Failed(localized("import.error.read_failed"))
            return
        }
        preview(csv)
    }

    suspend fun preview(csv: String) {
        phase = Phase.Previewing
        phase = answered {
            val result = service.importCSV(csv, dryRun = true)
            pendingCSV = csv
            Phase.Previewed(result)
        }
    }

    suspend fun commit() {
        val csv = pendingCSV ?: return
        phase = Phase.Importing
        phase = answered {
            val result = service.importCSV(csv, dryRun = false)
            pendingCSV = null
            Phase.Done(result)
        }
    }

    private suspend fun answered(body: suspend () -> Phase): Phase = try {
        body()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: HLError) {
        Phase.Failed(error.userFacingDescription)
    } catch (_: Exception) {
        Phase.Failed(localized("import.error.generic"))
    }

    fun reset() {
        pendingCSV = null
        phase = Phase.Idle
    }

    override fun clearOnLogout() = reset()

    private companion object {
        /** The server takes no more (`MAX_CSV_BYTES`). */
        const val maxBytes = 16L * 1024 * 1024
    }
}
