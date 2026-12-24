package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.EcgDetailDTO
import dev.healthlog.android.models.EcgListDTO
import dev.healthlog.android.models.EcgRecordingDTO
import dev.healthlog.android.repositories.EcgRepository
import kotlinx.coroutines.CancellationException

/** The recordings of the heart. Their page is only there when there is one. */
class EcgStore(private val repo: EcgRepository) : LogoutClearable {
    var list: EcgListDTO? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var hasSettledOnce by mutableStateOf(false)
        private set
    var loadFailed by mutableStateOf(false)
        private set

    val hasRecordings: Boolean
        get() = list?.hasRecordings ?: false

    val recordings: List<EcgRecordingDTO>
        get() = list?.recordings.orEmpty()

    val latest: EcgRecordingDTO?
        get() = list?.latest

    suspend fun load(force: Boolean = false) {
        if (!hasSettledOnce || force) refresh()
    }

    /** Only an answer settles it. After a failure the next look asks again, and what was there stays. */
    suspend fun refresh() {
        isLoading = true
        try {
            list = repo.fetchList()
            loadFailed = false
            hasSettledOnce = true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            loadFailed = true
        } finally {
            isLoading = false
        }
    }

    override fun clearOnLogout() {
        list = null
        isLoading = false
        hasSettledOnce = false
        loadFailed = false
    }

    suspend fun detail(id: String): EcgDetailDTO? = repo.fetchDetail(id)
}
