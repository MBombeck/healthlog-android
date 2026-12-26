package dev.healthlog.android.models.documents

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The review of what was read from a document. `POST .../confirm` is the only
// way a value read off a document reaches Labs, the conditions or the
// medications; `PATCH .../facts/{factId}` corrects a value first and clears its
// `needsReview`.

/** One decision of the person about one fact. A fact without one stays open; the server is never told to discard what was only left open. */
@Serializable
data class DocumentFactDecision(
    val factId: String,
    val action: Action,
    /** The marker the person chose, where it is not the one the server found. */
    val biomarkerId: String? = null,
    /** False keeps the printed name from becoming another spelling of the chosen marker. The server remembers it otherwise. */
    val rememberAlias: Boolean? = null,
) {
    @Serializable
    enum class Action {
        @SerialName("approve")
        approve,

        @SerialName("reject")
        reject,
    }
}

@Serializable
data class DocumentFactConfirmRequest(val decisions: List<DocumentFactDecision>)

/** What became of each decision. A fact in none of the lists had been decided before (an answer that got lost, another device). */
@Serializable
data class DocumentFactConfirmResult(
    val approved: List<Approved> = emptyList(),
    val rejected: List<String> = emptyList(),
    val needsReview: List<String> = emptyList(),
    val failed: List<Failed> = emptyList(),
) {
    /** [recordType] is `labResult`, `illnessEpisode` or `medication`, as it came. */
    @Serializable
    data class Approved(val factId: String, val recordType: String)

    @Serializable
    data class Failed(val factId: String, val reason: String)

    /** The facts the answer says something about. */
    val answeredIDs: Set<String>
        get() = (approved.map { it.factId } + rejected + needsReview + failed.map { it.factId }).toSet()
}
