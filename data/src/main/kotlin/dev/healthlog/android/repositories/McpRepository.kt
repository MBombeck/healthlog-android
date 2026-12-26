package dev.healthlog.android.repositories

import dev.healthlog.android.models.ApiTokenDTO
import dev.healthlog.android.models.ApiTokenMintResponse
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.McpConnectionDTO
import dev.healthlog.android.models.McpTokenMintBody
import dev.healthlog.android.models.McpTokenScope
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.fetchServerVersion
import dev.healthlog.android.util.HLError

/** Which assistants reach the account, and the tokens made for them. */
class McpRepository(private val api: APIClientProtocol) {
    suspend fun listConnections(): List<McpConnectionDTO> = api.send(APIRequest.get<List<McpConnectionDTO>>("/api/mcp/connections"))

    suspend fun revokeConnection(id: String) = api.revoke("/api/mcp/connections/$id")

    suspend fun listTokens(): List<ApiTokenDTO> = api.send(APIRequest.get<List<ApiTokenDTO>>("/api/mcp/tokens"))

    /** After an unclear answer to [mintToken]. */
    suspend fun listTokensAtOnce(): List<ApiTokenDTO> =
        api.send(APIRequest<List<ApiTokenDTO>>(HTTPMethod.get, "/api/mcp/tokens", maxRetries = 0, failFast = true))

    /** Never sent twice: each time would make one more token. */
    suspend fun mintToken(name: String, scope: McpTokenScope, elevation: String? = null): ApiTokenMintResponse =
        api.send(APIRequest.post<ApiTokenMintResponse, _>("/api/mcp/tokens", McpTokenMintBody(name, scope)).sentOnce().withStepUpElevation(elevation))

    suspend fun revokeToken(id: String) = api.revoke("/api/mcp/tokens/$id")
}

/** Every token of the account. The server makes none for an app, so there is no way to add one here. */
class ApiTokenRepository(private val api: APIClientProtocol) {
    suspend fun serverVersion(): ServerVersionInfo = api.fetchServerVersion()

    suspend fun list(): List<ApiTokenDTO> = api.send(APIRequest.get<List<ApiTokenDTO>>("/api/tokens"))

    suspend fun revoke(id: String) = api.revoke("/api/tokens/$id")
}

/** Gone already is what was asked for. */
private suspend fun APIClientProtocol.revoke(path: String) {
    try {
        sendVoid(APIRequest.delete<EmptyPayload>(path))
    } catch (error: HLError.Server) {
        if (!error.refuses(404)) throw error
    }
}
