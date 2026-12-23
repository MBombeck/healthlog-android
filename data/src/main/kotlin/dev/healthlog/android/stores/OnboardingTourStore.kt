package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.repositories.AuthMeOnboarding
import dev.healthlog.android.repositories.OnboardingTourRepository
import dev.healthlog.android.repositories.TourUpdateBody
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.stores.PostAuthenticationRouteInput.CachedCompletion
import dev.healthlog.android.stores.PostAuthenticationRouteInput.Owner
import dev.healthlog.android.stores.PostAuthenticationRouteInput.ServerCompletion
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.sha256Hex
import dev.healthlog.android.util.tryOrNull

/**
 * Whether the setup of the account is done. The server says so; what is kept
 * here only stands in when it does not answer, and only for the account it
 * was kept for.
 */
class OnboardingTourStore(
    private val repo: OnboardingTourRepository,
    private val defaults: UserDefaults = UserDefaults.standard,
) : LogoutClearable {
    /** True only with evidence. Follows from [resolution] and [evidence], so it cannot contradict the route. */
    var isCompleted by mutableStateOf(false)
        private set

    /** Null until a question was settled. `unavailable` is settled: asked, and nobody answered. */
    var resolution: ServerCompletion? by mutableStateOf(null)
        private set

    /** What was kept here, and whose it is. */
    var evidence: CachedCompletion by mutableStateOf(CachedCompletion.Absent)
        private set

    val hasLoaded: Boolean
        get() = resolution != null

    private var activeOwner: Owner? = null

    /** A missing answer writes nothing and answers nothing; the caller decides with the resolver. */
    suspend fun refresh(owner: Owner? = null) {
        activeOwner = owner
        val answer = resolveCompletion()
        // The account changed meanwhile: this answer is nobody's.
        if (owner != activeOwner) return
        settle(answer, owner = owner)
    }

    /** The setup was walked to its end. Counts at once; a server that is away is told on the next occasion. */
    suspend fun markCompleted(owner: Owner? = null, outcome: TourUpdateBody.Outcome = TourUpdateBody.Outcome.completed) {
        if (isCompleted) return
        activeOwner = owner
        settle(ServerCompletion.completed, owner = owner)
        val response = tryOrNull { repo.markCompleted(outcome) }
        if (response == null) {
            HLLog.ui.debug("Onboarding tour completion deferred")
            return
        }
        if (owner != activeOwner) return
        settle(if (response.onboardingTourCompleted) ServerCompletion.completed else ServerCompletion.incomplete, owner = owner)
    }

    /** Clears what was kept for every account, also for one this version never saw. */
    override fun clearOnLogout() {
        isCompleted = false
        resolution = null
        evidence = CachedCompletion.Absent
        activeOwner = null
        completionKeys().forEach { defaults.removeObject(forKey = it) }
    }

    // MARK: - Settling

    private suspend fun resolveCompletion(): ServerCompletion =
        tryOrNull { classifySetupCompletion(repo.fetchSetupState()) } ?: ServerCompletion.unavailable

    private fun settle(answer: ServerCompletion, owner: Owner?) {
        when (answer) {
            ServerCompletion.completed -> persist(true, owner = owner)
            ServerCompletion.incomplete -> persist(false, owner = owner)
            ServerCompletion.endpointAbsent, ServerCompletion.unavailable -> Unit
        }
        resolution = answer
        evidence = admissibleEvidence(cachedEvidence(owner), under = answer)
        isCompleted = PostAuthenticationRouteResolver.resolve(server = answer, cache = evidence) == PostAuthenticationRoute.authenticatedShell
    }

    // MARK: - The cache, and whose it is

    private sealed interface LocalEvidence {
        data object None : LocalEvidence
        data class Owned(val completed: Boolean) : LocalEvidence
        data class Foreign(val completed: Boolean) : LocalEvidence

        /** Kept without an account. */
        data class Unattributed(val completed: Boolean) : LocalEvidence
    }

    private fun cachedEvidence(owner: Owner?): LocalEvidence {
        if (owner != null) storedFlag(cacheKey(owner))?.let { return LocalEvidence.Owned(it) }
        foreignFlag(excluding = owner)?.let { return LocalEvidence.Foreign(it) }
        storedFlag(cacheKey)?.let { return LocalEvidence.Unattributed(it) }
        return LocalEvidence.None
    }

    private fun persist(completed: Boolean, owner: Owner?) {
        defaults.set(completed, forKey = cacheKey(owner))
        if (owner == null) return
        defaults.removeObject(forKey = cacheKey)
    }

    private fun storedFlag(key: String): Boolean? = if (defaults.contains(key)) defaults.bool(forKey = key) else null

    private fun foreignFlag(excluding: Owner?): Boolean? {
        val mine = excluding?.let(::cacheKey)
        return completionKeys().sorted().filter { it != cacheKey && it != mine }.firstNotNullOfOrNull(::storedFlag)
    }

    private fun completionKeys(): List<String> = defaults.keys.filter { it == cacheKey || it.startsWith("$cacheKey.") }

    companion object {
        /** The start of the key of every account. Alone it is the value without one. */
        const val cacheKey = "hl.onboarding.tourCompleted"

        /**
         * The marker completes, and so does what is on the account: the setup
         * in the browser does not write the marker. "Not done" needs the
         * server to say so and the account to be empty.
         */
        internal fun classifySetupCompletion(row: AuthMeOnboarding): ServerCompletion = when {
            row.onboardingTourCompleted == true -> ServerCompletion.completed
            row.hasSetupCompletionRecord || row.hasProfileSubstance -> ServerCompletion.completed
            row.onboardingTourCompleted == false -> ServerCompletion.incomplete
            else -> ServerCompletion.endpointAbsent
        }

        /** A value without an account counts only when the server answered this session and merely has no such field. */
        private fun admissibleEvidence(evidence: LocalEvidence, under: ServerCompletion): CachedCompletion = when (evidence) {
            is LocalEvidence.None -> CachedCompletion.Absent
            is LocalEvidence.Owned -> CachedCompletion.SameAccount(evidence.completed)
            is LocalEvidence.Foreign -> CachedCompletion.OtherAccount(evidence.completed)
            is LocalEvidence.Unattributed ->
                if (under == ServerCompletion.endpointAbsent) CachedCompletion.SameAccount(evidence.completed) else CachedCompletion.Absent
        }

        /** By a digest of the id, not the id. The generation is left out: the value outlives a sign-in. */
        internal fun cacheKey(owner: Owner?): String = if (owner == null) cacheKey else "$cacheKey.${sha256Hex(owner.id).take(16)}"
    }
}

// omitted: seedForTesting: tests go through the server
