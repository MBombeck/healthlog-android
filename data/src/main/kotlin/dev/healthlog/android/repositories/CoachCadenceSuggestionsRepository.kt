package dev.healthlog.android.repositories

import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.EmptyResponse
import dev.healthlog.android.util.RawRepresentable
import kotlinx.serialization.Serializable

/** The answer to a proposal of the coach to measure something regularly. Only the id and the answer go out. */
class CoachCadenceSuggestionsRepository(private val api: APIClientProtocol) {
    enum class Action(override val rawValue: String) : RawRepresentable { accept("accept"), dismiss("dismiss"), stop("stop") }

    suspend fun act(cadenceId: String, action: Action) {
        val body = ActionBody(cadenceId = cadenceId, action = action.rawValue)
        api.send(APIRequest.post<EmptyResponse, ActionBody>("/api/coach/reminder-suggestions", body = body))
    }

    @Serializable
    data class ActionBody(val cadenceId: String, val action: String)
}

// omitted: ActionAck: nobody reads the answer, `EmptyResponse` takes any
