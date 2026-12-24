package dev.healthlog.android.services.ai

import java.util.UUID

/** Which answer on the page is which message of the server, so what stands behind an answer can be fetched later. */
class CoachMessageIndex {
    private val messageIDsByEntity = mutableMapOf<UUID, String>()

    fun register(messageID: String, forEntity: UUID) {
        messageIDsByEntity[forEntity] = messageID
    }

    fun messageID(forEntity: UUID): String? = messageIDsByEntity[forEntity]

    fun clear() = messageIDsByEntity.clear()
}
