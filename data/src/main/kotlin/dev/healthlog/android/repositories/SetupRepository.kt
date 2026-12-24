package dev.healthlog.android.repositories

import dev.healthlog.android.models.AuthMeSetupLedger
import dev.healthlog.android.models.SetupAnswer
import dev.healthlog.android.models.SetupLedger
import dev.healthlog.android.models.SetupLedgerEnvelope
import dev.healthlog.android.models.SetupPatchRequest
import dev.healthlog.android.models.SetupState
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.fetchServerVersion
import dev.healthlog.android.util.tryOrNull

/** The calls behind the resolved setup state (server 1.50.0). */
interface SetupTransport {
    /** `GET /api/setup`. */
    suspend fun state(): SetupState

    /** `PATCH /api/setup`: hides or shows the card, answers the state. */
    suspend fun setCardDismissed(dismissed: Boolean): SetupState

    /** `onboarding` of `GET /api/auth/me`. Null when the server sends none. */
    suspend fun ledger(): SetupLedger?

    /** `PATCH /api/onboarding/answers`: the ledger after the write. */
    suspend fun answer(answer: SetupAnswer): SetupLedger

    /** `features` of `GET /api/version`. Null when there was no answer. */
    suspend fun serverFeatures(): List<String>?
}

class SetupRepository(private val api: APIClientProtocol) : SetupTransport {
    override suspend fun state(): SetupState = api.send(APIRequest.get(path))

    // One attempt: the person sees the refusal and can tap again.
    override suspend fun setCardDismissed(dismissed: Boolean): SetupState =
        api.send(APIRequest.patch<SetupState, SetupPatchRequest>(path, SetupPatchRequest(cardDismissed = dismissed), maxRetries = 0))

    override suspend fun ledger(): SetupLedger? = api.send(APIRequest.get<AuthMeSetupLedger>("/api/auth/me")).onboarding

    override suspend fun answer(answer: SetupAnswer): SetupLedger =
        api.send(APIRequest.patch<SetupLedgerEnvelope, SetupAnswer>(answersPath, answer)).onboarding

    override suspend fun serverFeatures(): List<String>? = tryOrNull { api.fetchServerVersion() }?.features

    companion object {
        const val path = "/api/setup"
        const val answersPath = "/api/onboarding/answers"
    }
}
