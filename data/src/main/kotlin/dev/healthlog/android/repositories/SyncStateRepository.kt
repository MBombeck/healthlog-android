package dev.healthlog.android.repositories

import dev.healthlog.android.models.ServerSyncStateDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

/** `GET /api/sync/state`. Never cached: the server notes each call, and the answer tells what changed since the last. */
class SyncStateRepository(
    private val api: APIClientProtocol,
    /** Receipts of the push relay. Empty without one. */
    private val receiptQuery: () -> List<Pair<String, String>> = { emptyList() },
) {
    suspend fun handshake(): ServerSyncStateDTO = api.send(APIRequest.get<ServerSyncStateDTO>("/api/sync/state", query = receiptQuery()))
}
