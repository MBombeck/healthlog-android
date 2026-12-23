package dev.healthlog.android.stores

/** Where a sign-in leads. */
enum class PostAuthenticationRoute {
    authenticatedShell,

    /** Something is really missing. A step the person declined is not. */
    setup,

    /** Nobody knows. Ask again and never guess. */
    retryCompletionLookup,
}

/** Whether this device went through its own part of the setup. */
enum class DeviceLocalSetupState {
    complete,
    outstanding,

    /** Never read as [outstanding]. */
    unknown,
}

enum class PostAuthenticationSetupScope { none, deviceLocalOnly, full }

/** Everything the decision needs, with the account it is about. */
data class PostAuthenticationRouteInput(
    val owner: Owner,
    /** Makes no difference, and says so. */
    val method: Method,
    val server: ServerCompletion,
    val cache: CachedCompletion,
    /** The one reason to send somebody back who was done. */
    val missingRequiredDatum: Boolean = false,
    /** Never a reason: declining is a decision. */
    val optionalPermissionDenied: Boolean = false,
) {
    enum class Method { password, passkey, oidc, webHandoff }

    enum class ServerCompletion {
        completed,
        incomplete,

        /** An older server does not say. */
        endpointAbsent,
        unavailable,
    }

    sealed interface CachedCompletion {
        data object Absent : CachedCompletion
        data class SameAccount(val completed: Boolean) : CachedCompletion

        /** Counts for nothing. */
        data class OtherAccount(val completed: Boolean) : CachedCompletion
    }

    data class Owner(val id: String, val generation: Long)
}

object PostAuthenticationRouteResolver {
    fun resolve(input: PostAuthenticationRouteInput): PostAuthenticationRoute =
        resolve(input.server, input.cache, input.missingRequiredDatum)

    fun resolve(
        server: PostAuthenticationRouteInput.ServerCompletion,
        cache: PostAuthenticationRouteInput.CachedCompletion,
        missingRequiredDatum: Boolean = false,
    ): PostAuthenticationRoute {
        val route = completionRoute(server, cache)
        return if (route == PostAuthenticationRoute.authenticatedShell && missingRequiredDatum) PostAuthenticationRoute.setup else route
    }

    /** The account may be done while this device is new. */
    fun setupScope(accountSetupComplete: Boolean, deviceLocalSetup: DeviceLocalSetupState): PostAuthenticationSetupScope = when {
        !accountSetupComplete -> PostAuthenticationSetupScope.full
        deviceLocalSetup == DeviceLocalSetupState.outstanding -> PostAuthenticationSetupScope.deviceLocalOnly
        else -> PostAuthenticationSetupScope.none
    }

    private fun completionRoute(
        server: PostAuthenticationRouteInput.ServerCompletion,
        cache: PostAuthenticationRouteInput.CachedCompletion,
    ): PostAuthenticationRoute {
        val sameAccount = (cache as? PostAuthenticationRouteInput.CachedCompletion.SameAccount)?.completed
        val fromCache = if (sameAccount == true) PostAuthenticationRoute.authenticatedShell else PostAuthenticationRoute.setup
        return when (server) {
            PostAuthenticationRouteInput.ServerCompletion.completed -> PostAuthenticationRoute.authenticatedShell
            PostAuthenticationRouteInput.ServerCompletion.incomplete -> PostAuthenticationRoute.setup
            PostAuthenticationRouteInput.ServerCompletion.endpointAbsent -> fromCache
            PostAuthenticationRouteInput.ServerCompletion.unavailable ->
                if (sameAccount == null) PostAuthenticationRoute.retryCompletionLookup else fromCache
        }
    }
}
