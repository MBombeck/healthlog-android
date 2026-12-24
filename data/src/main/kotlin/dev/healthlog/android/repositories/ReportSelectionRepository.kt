package dev.healthlog.android.repositories

import dev.healthlog.android.medicalsources.ids
import dev.healthlog.android.models.APIRefusalDetail
import dev.healthlog.android.models.SavedReportProfile
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/** What the account wants in its reports, `/api/auth/me/report-selection`. */
class ReportSelectionRepository(private val api: APIClientProtocol) {
    /** Null: never saved. */
    suspend fun fetch(): SavedReportProfile? = mapped { api.send(APIRequest.get<ReportSelectionEnvelope>(path)) }.profile

    /** The answer has the order of the server, not the one that was sent. */
    suspend fun replace(profile: SavedReportProfile): SavedReportProfile =
        mapped { api.send(APIRequest.put<ReportSelectionEnvelope, SavedReportProfile>(path, body = profile)) }.profile
            ?: throw HLError.Decoding("report-selection: PUT returned a null profile")

    private suspend fun <T> mapped(send: suspend () -> T): T = try {
        send()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        throw ReportSelectionError.mapped(error)
    }

    private companion object {
        const val path = "/api/auth/me/report-selection"
    }
}

@Serializable
data class ReportSelectionEnvelope(val profile: SavedReportProfile? = null)

/** Three refusals with three ways out. */
sealed class ReportSelectionError(val wireCode: String) : Exception() {
    data object InvalidJSON : ReportSelectionError("report-selection.body.invalid_json") { private fun readResolve(): Any = InvalidJSON }
    data object InvalidShape : ReportSelectionError("report-selection.body.invalid_shape") { private fun readResolve(): Any = InvalidShape }

    /** [ids] are the ones the server names. */
    data class UnknownLeaves(val ids: List<String>) : ReportSelectionError(unknownLeavesCode)

    companion object {
        private const val unknownLeavesCode = "report-selection.leaves.unknown"

        /** The first of them moved from 422 to 400. */
        val refusalStatuses: Set<Int> = setOf(400, 422)

        /** Any other error comes back as it is. */
        fun mapped(error: Throwable): Throwable {
            if (error is APIRefusalDetail && error.status in refusalStatuses && error.code == unknownLeavesCode) {
                return UnknownLeaves(ids = error.meta.unknownLeaves.orEmpty())
            }
            if (error !is HLError.Server || error.status !in refusalStatuses) return error
            val classes = listOf(InvalidJSON, InvalidShape, UnknownLeaves(ids = emptyList()))
            return classes.firstOrNull { it.wireCode == error.code } ?: classes.firstOrNull { it.wireCode == error.message } ?: error
        }
    }
}
