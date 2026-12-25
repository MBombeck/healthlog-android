package dev.healthlog.android.models

import kotlinx.serialization.Serializable

/** `GET /api/settings/email`. [smtpConfigured] is what the operator set up, never the account. */
@Serializable
data class EmailChannelConfig(val enabled: Boolean = false, val recipient: String = "", val smtpConfigured: Boolean = false)

@Serializable
data class EmailChannelSaveBody(val recipient: String, val enabled: Boolean)
