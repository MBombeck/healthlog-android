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

    /**
     * The text of the person's language, and the English original beside it. True when there is one to show. Both are
     * shown at once: the page that waits is satisfied by the first, and stops the read of the second with its wait.
     */
    suspend fun load(language: AppLanguage): Boolean {
        if (!isOffered) return false
        val missing = listOf(language, AppLanguage.en).distinct().filterNot(QuestionnaireWordingCatalog::has)
        val read = missing.mapNotNull { wanted -> tryOrNull { fetch(wanted) }?.let { wanted to it } }
        for ((wanted, file) in read) QuestionnaireWordingCatalog.adopt(file, wanted)
        return QuestionnaireWordingCatalog.has(language) || QuestionnaireWordingCatalog.has(AppLanguage.en)
    }

    private suspend fun fetch(language: AppLanguage): QuestionnaireWordingFile {
        suspend fun networkFetch() = api.send(APIRequest.get<QuestionnaireWordingFile>("/api/mental-health/wording", query = listOf("locale" to language.serverCode)))
        return swr?.fetchCachingFirst(CacheKey.QuestionnaireWording(language.rawValue)) { networkFetch() } ?: networkFetch()
    }

    companion object {
        /** In the `features` of `GET /api/version`, from server 1.51.0 on. */
        const val capability = "mental-health.wording"
    }
}
