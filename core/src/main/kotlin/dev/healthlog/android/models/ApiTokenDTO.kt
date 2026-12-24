package dev.healthlog.android.models

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.splitOmittingEmpty
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

/** One token that reaches the account from outside. The secret itself is never in a list. */
@Serializable(with = ApiTokenDTO.Serializer::class)
data class ApiTokenDTO(
    val id: String,
    val name: String = "",
    val permissions: List<String> = emptyList(),
    val lastUsedAt: Instant? = null,
    val expiresAt: Instant? = null,
    val createdAt: Instant? = null,
    val revoked: Boolean = false,
) {
    fun isExpired(now: Instant = HLClock.now()): Boolean = expiresAt != null && expiresAt <= now
    fun isLive(now: Instant = HLClock.now()): Boolean = !revoked && !isExpired(now)

    val displayName: String
        get() = name.trimmingWhitespacesAndNewlines().ifEmpty { localized("Unnamed token") }
    val grantsWrite: Boolean
        get() = "health:write" in permissions

    internal object Serializer : HandWrittenCodable<ApiTokenDTO>("ApiTokenDTO") {
        override fun init(c: KeyedDecodingContainer) = ApiTokenDTO(
            id = c.decode<String>("id"),
            name = tryOrNull { c.decode<String>("name") }.orEmpty(),
            permissions = tryOrNull { c.decode<List<String>>("permissions") }.orEmpty(),
            lastUsedAt = tryOrNull { c.decodeDate("lastUsedAt") },
            expiresAt = tryOrNull { c.decodeDate("expiresAt") },
            createdAt = tryOrNull { c.decodeDate("createdAt") },
            revoked = tryOrNull { c.decode<Boolean>("revoked") } ?: false,
        )
    }
}

enum class McpTokenScope(override val rawValue: String) : RawRepresentable {
    read("read"),
    readWrite("read_write"),
    ;

    val id: String
        get() = rawValue
    val expectedPermissions: List<String>
        get() = when (this) {
            read -> listOf("health:read")
            readWrite -> listOf("health:read", "health:write")
        }
}

@Serializable
data class McpTokenMintBody(val name: String, val scope: String) {
    constructor(name: String, scope: McpTokenScope) : this(name, scope.rawValue)
}

/** The only answer that carries the secret. It is shown once. */
@Serializable(with = ApiTokenMintResponse.Serializer::class)
data class ApiTokenMintResponse(val token: String, val name: String = "", val expiresAt: Instant? = null) {
    override fun toString() = "ApiTokenMintResponse(name=$name)"

    internal object Serializer : HandWrittenCodable<ApiTokenMintResponse>("ApiTokenMintResponse") {
        override fun init(c: KeyedDecodingContainer) = ApiTokenMintResponse(
            c.decode<String>("token"), tryOrNull { c.decode<String>("name") }.orEmpty(), tryOrNull { c.decodeDate("expiresAt") },
        )
    }
}

/** An assistant that signed in at the server by itself. */
@Serializable(with = McpConnectionDTO.Serializer::class)
data class McpConnectionDTO(
    val id: String,
    val clientName: String = "",
    val scope: String = "",
    val createdAt: Instant? = null,
    val lastUsedAt: Instant? = null,
) {
    val displayName: String
        get() = clientName.trimmingWhitespacesAndNewlines().ifEmpty { localized("Unknown assistant") }
    val scopeTokens: List<String>
        get() = scope.splitOmittingEmpty(' ')
    val grantsWrite: Boolean
        get() = "health:write" in scopeTokens

    internal object Serializer : HandWrittenCodable<McpConnectionDTO>("McpConnectionDTO") {
        override fun init(c: KeyedDecodingContainer) = McpConnectionDTO(
            id = c.decode<String>("id"),
            clientName = tryOrNull { c.decode<String>("clientName") }.orEmpty(),
            scope = tryOrNull { c.decode<String>("scope") }.orEmpty(),
            createdAt = tryOrNull { c.decodeDate("createdAt") },
            lastUsedAt = tryOrNull { c.decodeDate("lastUsedAt") },
        )
    }
}
