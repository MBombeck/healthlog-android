package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.mentalhealth.QuestionnaireWordingCatalog
import dev.healthlog.android.models.mentalhealth.QuestionnaireWordingFile
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.tryOrNull

/**
 * The words of the questionnaires. iOS has them in its bundle; this app never
 * brings them along and reads them from the person's own server, where the
 * licence allows them.
 */
class QuestionnaireWordingRepository(
    private val api: APIClientProtocol,
    private val swr: SWRCoordinator? = null,
    private val serverDefaults: UserDefaults = UserDefaults.standard,
) {
    /** Whether the server hands them out. One that does not has the whole check-in in the browser. */
    val isOffered: Boolean
        get() = KnownServerVersion.hasCapability(capability, serverDefaults)

    /** The text of the person's language, and the English original beside it. True when both are there. */
    suspend fun load(language: AppLanguage): Boolean {
        if (!isOffered) return false
        for (wanted in listOf(language, AppLanguage.en).distinct()) {
            if (QuestionnaireWordingCatalog.has(wanted)) continue
            tryOrNull { fetch(wanted) }?.let { QuestionnaireWordingCatalog.adopt(it, wanted) }
        }
        return QuestionnaireWordingCatalog.has(language) || QuestionnaireWordingCatalog.has(AppLanguage.en)
    }

    private suspend fun fetch(language: AppLanguage): QuestionnaireWordingFile {
        suspend fun networkFetch() = api.send(APIRequest.get<QuestionnaireWordingFile>("/api/mental-health/wording", query = listOf("locale" to language.rawValue)))
        return swr?.fetchCachingFirst(CacheKey.QuestionnaireWording(language.rawValue)) { networkFetch() } ?: networkFetch()
    }

    companion object {
        /** In the `features` of `GET /api/version`. No server names it yet. */
        const val capability = "mentalHealth.wording"
    }
}
