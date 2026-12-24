package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.MoodTagCatalog
import dev.healthlog.android.models.MoodTagCategoryDTO
import dev.healthlog.android.models.MoodTagDTO
import dev.healthlog.android.repositories.MoodTagCatalogRepository
import dev.healthlog.android.repositories.MoodTagLayoutDTO
import dev.healthlog.android.util.HLError
import java.util.Collections
import kotlin.coroutines.cancellation.CancellationException

/** The groups and the tags with their order. After every change the server is asked how it is now. */
class MoodTagManagementStore(private val repo: MoodTagCatalogRepository) : LogoutClearable {
    var catalog: MoodTagCatalog by mutableStateOf(MoodTagCatalog(emptyList()))
        private set
    var layout: MoodTagLayoutDTO by mutableStateOf(MoodTagLayoutDTO(emptyList(), emptyMap()))
        private set
    var didLoad by mutableStateOf(false)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var loadError: HLError? by mutableStateOf(null)
        private set
    var mutationError: HLError? by mutableStateOf(null)
        private set
    var isMutating by mutableStateOf(false)
        private set

    suspend fun load() {
        isLoading = true
        try {
            val nextCatalog = repo.managementCatalog()
            val nextLayout = repo.layout()
            catalog = nextCatalog
            layout = nextLayout
            loadError = null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            loadError = error.asHLError()
        } finally {
            isLoading = false
            didLoad = true
        }
    }

    /** In the order of the page; the server has sorted them. */
    val groups: List<MoodTagCategoryDTO>
        get() = catalog.categories
    val customTags: List<MoodTagDTO>
        get() = catalog.categories.flatMap { it.tags }.filter { it.custom && !it.archived }
    val archivedCustomTags: List<MoodTagDTO>
        get() = catalog.categories.flatMap { it.tags }.filter { it.custom && it.archived }

    /** Which tag stands where, without the archived ones: they have no place. */
    val visiblePlacements: Map<String, List<String>>
        get() = catalog.categories.associate { category -> category.key to category.tags.filter { !it.archived }.map { it.key } }

    suspend fun createCustom(label: String, icon: String?, categoryKey: String?): Boolean = mutate { repo.createCustom(label, icon, categoryKey) }

    suspend fun updateCustom(key: String, label: String?, icon: String?, categoryKey: String?): Boolean =
        mutate { repo.updateCustom(key, label, icon, isActive = null, categoryKey = categoryKey) }

    suspend fun setCustomActive(key: String, isActive: Boolean): Boolean = mutate { repo.updateCustom(key, label = null, icon = null, isActive = isActive) }

    suspend fun deleteCustom(key: String, purge: Boolean): Boolean = mutate { repo.deleteCustom(key, purge) }

    suspend fun setCatalogueHidden(key: String, hidden: Boolean): Boolean = mutate { repo.setCatalogueHidden(key, hidden) }

    suspend fun createGroup(label: String, icon: String?): Boolean = mutate { repo.createGroup(label, icon) }

    suspend fun updateGroup(key: String, label: String?, icon: String?): Boolean = mutate { repo.updateGroup(key, label, icon, isActive = null) }

    suspend fun deleteGroup(key: String, purge: Boolean = false): Boolean = mutate { repo.deleteGroup(key, purge) }

    suspend fun moveGroup(key: String, by: Int): Boolean {
        val order = catalog.categories.map { it.key }.toMutableList()
        if (!order.move(key, by)) return false
        return mutate { repo.updateGroupOrder(order) }
    }

    suspend fun moveTagWithinGroup(key: String, groupKey: String, by: Int): Boolean {
        val group = catalog.categories.firstOrNull { it.key == groupKey } ?: return false
        val keys = group.tags.filter { !it.archived }.map { it.key }.toMutableList()
        if (!keys.move(key, by)) return false
        val placements = visiblePlacements + (groupKey to keys)
        return mutate { repo.updatePlacements(placements) }
    }

    /** A tag of one's own belongs to its group on the server, so that changes first and the order after it. */
    suspend fun moveTag(key: String, to: String): Boolean {
        val tag = catalog.categories.firstNotNullOfOrNull { category -> category.tags.firstOrNull { it.key == key } } ?: return false
        val without = visiblePlacements.mapValues { (_, keys) -> keys.filter { it != key } }
        val target = without[to] ?: return false
        val placements = without + (to to target + key)
        return mutate {
            if (tag.custom) repo.updateCustom(key, label = null, icon = null, isActive = null, categoryKey = to)
            repo.updatePlacements(placements)
        }
    }

    fun clearMutationError() {
        mutationError = null
    }

    override fun clearOnLogout() {
        catalog = MoodTagCatalog(emptyList())
        layout = MoodTagLayoutDTO(emptyList(), emptyMap())
        didLoad = false
        isLoading = false
        loadError = null
        mutationError = null
        isMutating = false
    }

    /** Swaps with the neighbour. False at the edge. */
    private fun MutableList<String>.move(key: String, by: Int): Boolean {
        val index = indexOf(key)
        val destination = index + by
        if (index < 0 || destination !in indices) return false
        Collections.swap(this, index, destination)
        return true
    }

    /** Reads everything again afterwards, also when the write failed: then the page shows what is true. */
    private suspend fun mutate(work: suspend () -> Unit): Boolean {
        isMutating = true
        mutationError = null
        try {
            val writeError = try {
                work()
                null
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                error.asHLError()
            }
            load()
            mutationError = writeError ?: loadError
            return mutationError == null
        } finally {
            isMutating = false
        }
    }
}
