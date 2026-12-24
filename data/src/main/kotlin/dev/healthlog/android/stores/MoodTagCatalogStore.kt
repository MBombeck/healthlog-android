package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.MoodTagCatalog
import dev.healthlog.android.repositories.MoodTagCatalogRepository

/** The tags of the picker. There are always some, also before the first answer. */
class MoodTagCatalogStore(private val repo: MoodTagCatalogRepository) : LogoutClearable {
    var catalog: MoodTagCatalog by mutableStateOf(MoodTagCatalogRepository.bundledFallback)
        private set
    var didLoad by mutableStateOf(false)
        private set

    /** Asks the server once a day, however often it is called. */
    suspend fun load() {
        catalog = repo.catalog()
        didLoad = true
    }

    fun label(forTagKey: String): String? = catalog.label(forTagKey = forTagKey)

    /** The catalogue holds what a person named themselves. */
    override fun clearOnLogout() {
        catalog = MoodTagCatalogRepository.bundledFallback
        didLoad = false
    }
}
