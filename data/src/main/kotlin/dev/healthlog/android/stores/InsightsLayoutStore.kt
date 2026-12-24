package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.InsightsLayout
import dev.healthlog.android.models.InsightsLayoutSection
import dev.healthlog.android.models.reorderingSections
import dev.healthlog.android.models.resolvedSections
import dev.healthlog.android.models.togglingSectionVisibility
import dev.healthlog.android.repositories.InsightsLayoutRepository
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.coroutines.CancellationException

/** The layout of Insights. The last one lies on the phone, so the strip stands before the first answer. A change shows at once and goes back when it is refused. */
class InsightsLayoutStore(
    private val repo: InsightsLayoutRepository,
    private val defaults: UserDefaults = UserDefaults.standard,
) : LogoutClearable {
    var layout: InsightsLayout by mutableStateOf(readCache(defaults) ?: InsightsLayout.default)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var lastUpdatedAt: Instant? by mutableStateOf(null)
        private set

    /** Which half of the mood stands on the left. Only this phone knows. */
    var moodHalfOrder: List<String> by mutableStateOf(defaults.stringArray(forKey = moodHalfOrderKey).orEmpty())
        private set

    val sections: List<InsightsLayoutSection>
        get() = layout.resolvedSections

    @JvmName("storeMoodHalfOrder")
    fun setMoodHalfOrder(order: List<String>) {
        moodHalfOrder = order.filter { it == "MOOD_SCORE" || it == "MOOD_STABILITY" }
        defaults.set(moodHalfOrder, forKey = moodHalfOrderKey)
    }

    suspend fun load() {
        isLoading = true
        error = null
        try {
            settle(repo.fetch())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
        } finally {
            isLoading = false
        }
    }

    suspend fun refresh() = load()

    suspend fun reorder(newOrderIds: List<String>) = change(layout.reordering(newOrderIds)) { repo.update(it) }

    suspend fun toggleVisible(forId: String) = change(layout.togglingVisibility(forId)) { repo.update(it) }

    suspend fun reorderSections(newOrderIds: List<String>) = change(layout.reorderingSections(newOrderIds)) { repo.update(it) }

    suspend fun toggleSectionVisible(forId: String) {
        val next = layout.togglingSectionVisibility(forId)
        if (next != layout) change(next) { repo.update(it) }
    }

    suspend fun resetToDefaults() = change(InsightsLayout.default) { repo.reset() }

    private suspend fun change(next: InsightsLayout, send: suspend (InsightsLayout) -> InsightsLayout) {
        val previous = layout
        layout = next
        writeCache(next)
        try {
            settle(send(next))
            error = null
        } catch (cancellation: CancellationException) {
            // Only its own change, or a sign-out would get the old layout back.
            if (layout == next) goBack(previous)
            throw cancellation
        } catch (failure: Exception) {
            goBack(previous)
            error = failure.asHLError()
        }
    }

    private fun goBack(to: InsightsLayout) {
        layout = to
        writeCache(to)
    }

    private fun settle(answer: InsightsLayout) {
        layout = answer
        lastUpdatedAt = HLClock.now()
        writeCache(answer)
    }

    override fun clearOnLogout() {
        layout = InsightsLayout.default
        isLoading = false
        error = null
        lastUpdatedAt = null
        moodHalfOrder = emptyList()
        defaults.removeObject(forKey = layoutCacheKey)
        defaults.removeObject(forKey = moodHalfOrderKey)
    }

    private fun writeCache(value: InsightsLayout) = defaults.set(encodeJSON(value).decodeToString(), forKey = layoutCacheKey)

    companion object {
        const val layoutCacheKey = "hl.insights.layoutCache.v1"
        const val moodHalfOrderKey = "hl.insights.moodHalfOrder.v1"

        private fun readCache(from: UserDefaults): InsightsLayout? = from.string(forKey = layoutCacheKey)
            ?.let { stored -> tryOrNull { decodeJSON<InsightsLayout>(stored.encodeToByteArray()) } }?.reconciled()
    }
}
