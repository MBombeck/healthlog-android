package dev.healthlog.android.models

import dev.healthlog.android.util.WireDate
import kotlinx.serialization.Serializable

/** One passkey. Swift declares it in `PasskeyManagementScreen.swift`; the words of its row are there. */
@Serializable
data class PasskeyEntry(
    val id: String,
    val name: String? = null,
    val credentialDeviceType: String? = null,
    val credentialBackedUp: Boolean? = null,
    val createdAt: WireDate,
    val lastUsedAt: WireDate? = null,
)
