package dev.healthlog.android.repositories

import dev.healthlog.android.models.AccountRecordKind
import dev.healthlog.android.models.User
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.tryOrNull

/** Whether the account cares for a profile. A record shared by an adult does not count. Null without an answer. */
suspend fun APIClientProtocol.managesProfiles(): Boolean? =
    tryOrNull { send(APIRequest.get<User>("/api/auth/me")) }?.accountAccess?.accounts?.any { it.recordKind == AccountRecordKind.managed }
