package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.WireDate
import kotlinx.serialization.Serializable

/** How reliable a channel is right now, from `GET /api/notifications/status`. */
@Serializable
data class NotificationChannelStatus(
    val id: String,
    val type: String,
    val label: String,
    val enabled: Boolean,
    val state: ChannelState,
    val disabledReason: String? = null,
    val consecutiveFailures: Int,
    val lastSuccessAt: WireDate? = null,
    val lastFailureAt: WireDate? = null,
    val lastFailureReason: String? = null,
    val nextRetryAt: WireDate? = null,
) {
    @Serializable(with = ChannelState.Serializer::class)
    enum class ChannelState(override val rawValue: String) : RawRepresentable {
        active("active"),
        autoDisabled("auto_disabled"),
        manuallyDisabled("manually_disabled"),
        sendingPaused("sending_paused"),

        /** One this app does not know. The row then goes by [NotificationChannelStatus.enabled]. */
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<ChannelState>(ChannelState.entries, unknownFallback = unknown)
    }
}

@Serializable
data class NotificationStatusPayload(val channels: List<NotificationChannelStatus>)

// omitted: unknownFallback, wireVocabulary: arguments of the tolerant serializer
