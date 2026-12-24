package dev.healthlog.android.repositories

import dev.healthlog.android.models.AuthMeDismissedHints
import dev.healthlog.android.models.DismissedHintsAnswer
import dev.healthlog.android.models.DismissedHintsPatch
import dev.healthlog.android.models.of
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

/** The two calls behind the hints an account has closed. */
interface DismissedHintsTransport {
    /** Null on a server that keeps none. */
    suspend fun list(): List<String>?

    /** The list as it is stored after the change. */
    suspend fun change(dismiss: List<String>, restore: List<String>): List<String>
}

class DismissedHintsRepository(private val api: APIClientProtocol) : DismissedHintsTransport {
    override suspend fun list(): List<String>? = api.send(APIRequest.get<AuthMeDismissedHints>("/api/auth/me")).dismissedHints

    /** Once: the store sends it again itself with its next read. */
    override suspend fun change(dismiss: List<String>, restore: List<String>): List<String> = api.send(
        APIRequest.patch<DismissedHintsAnswer, DismissedHintsPatch>(patchPath, body = DismissedHintsPatch.of(dismiss, restore), maxRetries = 0),
    ).dismissedHints

    companion object {
        const val patchPath = "/api/auth/me/dismissed-hints"
    }
}
