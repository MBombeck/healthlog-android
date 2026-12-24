package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.Achievement
import dev.healthlog.android.repositories.AchievementsRepository
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CancellationException

/** The badges. */
class AchievementsStore(private val repo: AchievementsRepository) : LogoutClearable {
    var achievements: List<Achievement> by mutableStateOf(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    private val revalidationGate = RevalidationGate(ttl = 60.0)

    val unlockedCount: Int
        get() = achievements.count { it.unlocked }

    val totalCount: Int
        get() = achievements.size

    val earnedPoints: Int
        get() = achievements.filter { it.unlocked }.sumOf { it.points ?: 0 }

    /** Without the ones that only say that they are there: nobody can reckon with those. */
    val totalPoints: Int
        get() = achievements.filterNot { it.isHiddenPlaceholder && !it.unlocked }.sumOf { it.points ?: 0 }

    suspend fun load() {
        isLoading = true
        error = null
        try {
            achievements = repo.list()
            revalidationGate.markLoaded()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
        } finally {
            isLoading = false
        }
    }

    suspend fun revalidateIfStale() {
        if (achievements.isEmpty() || revalidationGate.isStale()) load()
    }

    override fun clearOnLogout() {
        achievements = emptyList()
        isLoading = false
        error = null
        revalidationGate.forget()
    }
}
