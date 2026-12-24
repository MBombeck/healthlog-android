package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

/** How a connected service is doing, as the server judges it. */
@Serializable(with = ConnectionHealth.Serializer::class)
data class ConnectionHealth(
    val state: State,
    val reason: Reason,
    val since: Instant? = null,
    val action: Action? = null,
    val unavailable: List<Unavailable> = emptyList(),
    val lastSuccessAt: Instant? = null,
    val lastDataAt: Instant? = null,
) {
    enum class State(val wireValue: String) {
        ok("ok"),
        limited("limited"),
        degraded("degraded"),
        actionRequired("action_required"),
        unknown(""),
        ;

        companion object {
            fun of(wire: String?): State = entries.firstOrNull { it != unknown && it.wireValue == wire } ?: unknown
        }
    }

    enum class Reason(val wireValue: String) {
        dataArriving("data_arriving"),
        firstSyncPending("first_sync_pending"),
        planLimited("plan_limited"),
        permissionLimited("permission_limited"),
        providerErrors("provider_errors"),
        syncStalled("sync_stalled"),
        noNewData("no_new_data"),
        unexpectedSilence("unexpected_silence"),
        reauthRequired("reauth_required"),
        pausedAfterErrors("paused_after_errors"),
        unknown(""),
        ;

        companion object {
            fun of(wire: String?): Reason = entries.firstOrNull { it != unknown && it.wireValue == wire } ?: unknown
        }
    }

    enum class Action(override val rawValue: String) : RawRepresentable {
        reconnect("reconnect"),
        resume("resume"),
    }

    /** What the service does not hand out, and why. */
    @Serializable(with = UnavailableSerializer::class)
    data class Unavailable(val item: String, val cause: String)

    val needsReconnect: Boolean
        get() = state == State.actionRequired && action == Action.reconnect
    val canResume: Boolean
        get() = action == Action.resume

    internal object UnavailableSerializer : HandWrittenCodable<Unavailable>("ConnectionHealth.Unavailable") {
        override fun init(c: KeyedDecodingContainer) = Unavailable(
            tryOrNull { c.decodeIfPresent<String>("item") }.orEmpty(), tryOrNull { c.decodeIfPresent<String>("cause") }.orEmpty(),
        )
    }

    internal object Serializer : HandWrittenCodable<ConnectionHealth>("ConnectionHealth") {
        override fun init(c: KeyedDecodingContainer) = ConnectionHealth(
            state = State.of(tryOrNull { c.decodeIfPresent<String>("state") }),
            reason = Reason.of(tryOrNull { c.decodeIfPresent<String>("reason") }),
            since = tryOrNull { c.decodeDateIfPresent("since") },
            action = Action.entries.fromRawValue(tryOrNull { c.decodeIfPresent<String>("action") }),
            unavailable = tryOrNull { c.decodeIfPresent<List<Unavailable>>("unavailable") }.orEmpty(),
            lastSuccessAt = tryOrNull { c.decodeDateIfPresent("lastSuccessAt") },
            lastDataAt = tryOrNull { c.decodeDateIfPresent("lastDataAt") },
        )
    }

    companion object {
        /** A judgement nobody can read is none; the rest of the answer counts. */
        fun tolerant(from: KeyedDecodingContainer, forKey: String): ConnectionHealth? = tryOrNull { from.decodeIfPresent<ConnectionHealth>(forKey) }
    }
}
