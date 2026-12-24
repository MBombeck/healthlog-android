package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.BetterDayFactor
import dev.healthlog.android.models.FactorMetricCrosstabRow
import dev.healthlog.android.models.MoodPattern
import dev.healthlog.android.models.MoodRelationsResponse
import dev.healthlog.android.models.MoodStability
import dev.healthlog.android.models.TagInfluenceRow
import dev.healthlog.android.repositories.MoodRelationsRepository
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.tryOrNull
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs

/** What goes along with a mood, as the server worked it out. */
class MoodRelationsStore(private val repo: MoodRelationsRepository) : LogoutClearable {
    var response: MoodRelationsResponse? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set

    /** Stays true after the first answer or failure. */
    var hasSettledOnce by mutableStateOf(false)
        private set

    /** The read failed and there is nothing to show. */
    var loadFailed by mutableStateOf(false)
        private set
    var stabilityByDays: Map<Int, MoodRelationsResponse> by mutableStateOf(emptyMap())
        private set

    /** The strongest first. */
    val structuredInfluence: List<TagInfluenceRow>
        get() = response?.tagInfluence?.structured.orEmpty().sortedByDescending { abs(it.delta) }
    val flatInfluence: List<TagInfluenceRow>
        get() = response?.tagInfluence?.flat.orEmpty().sortedByDescending { abs(it.delta) }

    /** In the order of the server. */
    val betterDays: List<BetterDayFactor>
        get() = response?.betterDays.orEmpty()

    /** Without the ones the person called not relevant, the surest first. */
    val factorCrosstab: List<FactorMetricCrosstabRow>
        get() = response?.factorCrosstab.orEmpty().filter { it.dismissed != true }.sortedBy { it.qValue }
    val hasFactorCrosstab: Boolean
        get() = factorCrosstab.isNotEmpty()
    val hasInfluence: Boolean
        get() = structuredInfluence.isNotEmpty() || flatInfluence.isNotEmpty()
    val hasBetterDays: Boolean
        get() = betterDays.isNotEmpty()

    /** Whether the region stands on the page at all. */
    val hasContent: Boolean
        get() = hasInfluence || hasBetterDays || hasFactorCrosstab

    suspend fun load() {
        isLoading = true
        try {
            response = repo.fetch()
            loadFailed = false
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            // The module is off: nothing to show, and nothing failed.
            loadFailed = error !is HLError.ModuleDisabled && response == null
        } finally {
            isLoading = false
            hasSettledOnce = true
        }
    }

    suspend fun refresh() = load()

    override fun clearOnLogout() {
        response = null
        isLoading = false
        loadFailed = false
        hasSettledOnce = false
        stabilityByDays = emptyMap()
    }

    // MARK: - Stability for the chosen period

    /** Once per period. A failure keeps what is there. */
    suspend fun loadStability(days: Int) {
        if (days !in stabilityWindows || days in stabilityByDays) return
        val answer = tryOrNull { repo.stability(days) } ?: return
        stabilityByDays = stabilityByDays + (days to answer)
    }

    /** Only a value that is about these days, unless the server is too old to say what it is about. */
    fun stability(forDays: Int): MoodStability? = answer(forDays)?.stability

    /** Null from a server without patterns, and while the ones of this period are on their way. */
    fun patterns(forDays: Int): List<MoodPattern>? = answer(forDays)?.patterns

    private fun answer(forDays: Int): MoodRelationsResponse? {
        stabilityByDays[forDays]?.takeIf { it.stabilityWindowDays == forDays }?.let { return it }
        return response?.takeIf { it.stabilityWindowDays == null || it.stabilityWindowDays == forDays }
    }

    companion object {
        /** The periods the server cuts to. */
        val stabilityWindows: Set<Int> = setOf(30, 90, 180, 365)
    }
}
