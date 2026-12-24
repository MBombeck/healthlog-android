package dev.healthlog.android.repositories

import dev.healthlog.android.models.CorrelationPattern
import dev.healthlog.android.models.CorrelationPatternDismissal
import dev.healthlog.android.models.CorrelationPatternsResponse
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HLError
import kotlinx.serialization.Serializable

/** Which pairs the person marked as not relevant. The mark says nothing about whether a pair is true. */
class PatternsRepository(private val api: APIClientProtocol) {
    @Serializable
    private data class DismissedBody(val dismissed: Boolean)

    /** Also the marked ones. Null where Insights is off. */
    suspend fun fetch(): List<CorrelationPattern>? = try {
        api.send(APIRequest.get<CorrelationPatternsResponse>("/api/insights/patterns")).patterns
    } catch (_: HLError.ModuleDisabled) {
        null
    } catch (error: HLError.Server) {
        if (error.status == 404 || (error.status == 403 && error.code == "module.disabled")) null else throw error
    }

    suspend fun setDismissed(dismissed: Boolean, patternId: String): CorrelationPatternDismissal =
        api.send(APIRequest.patch<CorrelationPatternDismissal, DismissedBody>("/api/insights/patterns/$patternId", body = DismissedBody(dismissed)))
}
