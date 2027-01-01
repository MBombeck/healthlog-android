package dev.healthlog.android.repositories

import dev.healthlog.android.util.tryOrNull
import java.util.Locale
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8

// A record made without a connection stands in the app under an id only this
// phone knows (`optimistic-…`) until its creation lands. Everything written on
// it meanwhile names that id: a change, a deletion, a value of a metric, a lab
// reading of a marker made offline. No route of the server knows it.
//
// One rule for all of them:
//
// - such a write waits behind the creation and is never sent with the id
//   ([isAboutUnsentRecord]);
// - the replay holds it while the creation waits (`runPass`);
// - once the creation has landed, every waiting row that names the id is
//   rewritten to the one of the server, wherever in the payload it stands
//   (`OutboxStore.applyEntityRemap`), so a restart in between changes nothing;
// - a creation that was set aside takes what names it along, and brings it back
//   when the person sends it again (`OutboxReplayService+SetAside.kt`).

/** The id of a record the server has not seen yet. The page shows it, and the creation carries it as `clientEntityId`. */
fun OutboxQueue.Companion.makeProvisionalEntityID(): String = ProvisionalReference.prefix + UUID.randomUUID().toString().uppercase(Locale.ROOT)

internal object ProvisionalReference {
    const val prefix = "optimistic-"
    private val anyID = Regex("\"((?:optimistic|local)-[^\"\\\\]+)\"")

    /** Their payload carries the id as the record's own, and it must stay: another body under the same key would be a second record. */
    private val ownsPayloadID = setOf(OutboxKind.createMeasurement, OutboxKind.logMood)

    fun ownID(payload: ByteString, kind: OutboxKind): String? {
        val field = when (kind) {
            in ownsPayloadID -> "id"
            // The column of a new value names its metric.
            OutboxKind.createCustomMetricEntry -> "entryID"
            else -> return null
        }
        return tryOrNull { Json.parseToJsonElement(payload.utf8()).jsonObject[field]?.jsonPrimitive?.contentOrNull }
    }

    /** Every id of this phone the payload names. */
    fun all(payload: ByteString, kind: OutboxKind): Set<String> =
        // A batch of health data never names one, and is long.
        if (kind in ownsPayloadID || kind in OutboxReplayService.externalIdDedupedKinds) emptySet() else anyID.findAll(payload.utf8()).map { it.groupValues[1] }.toSet()

    fun names(id: String, payload: ByteString, kind: OutboxKind): Boolean = kind !in ownsPayloadID && payload.indexOf("\"$id\"".encodeUtf8()) >= 0

    /** [payload] with every mention of [from] replaced, or null when it has none. */
    fun retargeted(payload: ByteString, kind: OutboxKind, from: String, to: String): ByteString? =
        if (names(from, payload, kind)) payload.utf8().replace("\"$from\"", "\"$to\"").encodeUtf8() else null
}

/** This row with every id that has landed replaced, in the column as in the payload: what `applyEntityRemap` stores. */
internal fun OutboxQueue.Operation.retargeted(landed: Map<String, String>): OutboxQueue.Operation =
    landed.entries.fold(this) { row, (id, serverID) ->
        row.copy(
            clientEntityId = if (row.clientEntityId == id) serverID else row.clientEntityId,
            payload = ProvisionalReference.retargeted(row.payload, kind, from = id, to = serverID) ?: row.payload,
        )
    }

/** The ids of records of this phone this row is about, its own not among them. */
internal val OutboxQueue.Operation.foreignProvisionalIDs: Set<String>
    get() = ProvisionalReference.all(payload, kind) - setOfNotNull(ownProvisionalID)

/** Whether this row can only be sent after one of [creates] has landed. */
internal fun OutboxQueue.Operation.waitsBehind(creates: Set<String>): Boolean = creates.isNotEmpty() && foreignProvisionalIDs.any { it in creates }

/** The id of this phone a creation gives up for the one of the server. Never one its payload names as another record's. */
internal val OutboxQueue.Operation.ownProvisionalID: String?
    get() {
        if (kind !in creatingKinds) return null
        if (kind == OutboxKind.createCustomMetricEntry) return ProvisionalReference.ownID(payload, kind)?.takeIf { OutboxQueue.isProvisionalEntityID(it) }
        val id = clientEntityId ?: ProvisionalReference.ownID(payload, kind) ?: return null
        return id.takeIf { OutboxQueue.isProvisionalEntityID(it) && !ProvisionalReference.names(it, payload, kind) }
    }

/** Whether this row changes or belongs to the record [id] stands for. */
internal fun OutboxQueue.Operation.depends(on: String): Boolean =
    ownProvisionalID != on && (clientEntityId == on || ProvisionalReference.names(on, payload, kind))

internal val creatingKinds = setOf(
    OutboxKind.createMeasurement, OutboxKind.logMood, OutboxKind.createLab, OutboxKind.createBiomarker, OutboxKind.createCustomMetric,
    OutboxKind.createCustomMetricEntry, OutboxKind.createAllergy, OutboxKind.createFamilyHistory, OutboxKind.createIllnessEpisode,
)

// inlined: first: foreignProvisionalIDs, a row can name more than one
