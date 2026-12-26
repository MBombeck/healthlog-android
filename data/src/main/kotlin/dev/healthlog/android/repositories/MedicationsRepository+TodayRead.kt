package dev.healthlog.android.repositories

import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.services.APIClient
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.services.executeSharingAuthMe
import dev.healthlog.android.util.HTTPURLResponse
import dev.healthlog.android.widgetshared.MedicationIntakeRecordedPush
import java.time.Instant
import kotlinx.coroutines.withContext

sealed interface ConditionalAnswer<out Value> {
    data class Fresh<out Value>(val value: Value, val response: HTTPURLResponse) : ConditionalAnswer<Value>

    /** `304`: what the caller holds still counts. */
    data class NotModified(val response: HTTPURLResponse) : ConditionalAnswer<Nothing>
}

/** A client that can hand on a `304` instead of throwing. */
interface APIConditionalReading {
    suspend fun <T : Any> conditionalRead(request: APIRequest<T>): ConditionalAnswer<T>
}

/** `APIClient.conditionalRead`: a `304` is an answer and no failure. */
internal suspend fun <T : Any> APIClient.readConditionally(request: APIRequest<T>): ConditionalAnswer<T> = withContext(isolation) {
    diagnosing(request) {
        val (data, response) = executeSharingAuthMe(request)
        if (response.statusCode == 304) {
            ConditionalAnswer.NotModified(response)
        } else {
            val value = recordingFailure(request.method, request.path, response, data) {
                ensureSuccess(response, data)
                decodePayload(request, data, status = response.statusCode)
            }
            ConditionalAnswer.Fresh(value, response)
        }
    }
}

/** The last list of today, in memory only. */
data class TodayReadMemory(
    val etag: String? = null,
    val intakes: List<MedicationIntake>? = null,
    /** When the server read it, or last said that it still counts. */
    val asOf: Instant? = null,
)

internal val MedicationsRepository.Companion.todayAsOfHeader: String
    get() = "HealthLog-As-Of"

/** Asks "anything new?" when a list is at hand. */
internal suspend fun MedicationsRepository.readTodayIntakes(): List<MedicationIntake> = withContext(isolation) {
    val query = listOf("scope" to "today")
    val conditional = api as? APIConditionalReading
    if (conditional == null) {
        val rows = MedicationIntake.oncePerSlot(api.send(APIRequest.get<List<MedicationIntake>>("/api/medications/intake", query = query)))
        todayRead = TodayReadMemory()
        return@withContext rows
    }
    val held = todayRead
    val headers = if (held.etag != null && held.intakes != null) mapOf("If-None-Match" to held.etag) else emptyMap()
    val req = APIRequest<List<MedicationIntake>>(
        method = HTTPMethod.get, path = "/api/medications/intake", query = query, extraHeaders = headers,
    )
    when (val answer = conditional.conditionalRead(req)) {
        is ConditionalAnswer.Fresh -> {
            val etag = answer.response.value(forHTTPHeaderField = "ETag")
            val rows = MedicationIntake.oncePerSlot(answer.value)
            remember(TodayReadMemory(etag, rows, MedicationsRepository.asOf(answer.response)))
            rows
        }
        is ConditionalAnswer.NotModified -> {
            val rows = held.intakes
            if (rows == null) {
                // Nobody asked for a 304. Read again without the condition.
                todayRead = TodayReadMemory()
                MedicationIntake.oncePerSlot(api.send(APIRequest.get<List<MedicationIntake>>("/api/medications/intake", query = query)))
            } else {
                remember(TodayReadMemory(held.etag, rows, MedicationsRepository.asOf(answer.response) ?: held.asOf))
                rows
            }
        }
    }
}

/** Of two reads at once the one the server read later stays. */
private fun MedicationsRepository.remember(read: TodayReadMemory) {
    val current = todayRead.asOf
    if (current != null && read.asOf != null && read.asOf < current) return
    todayRead = read
}

/** When the server read exactly [matching]. Null for any other list. */
suspend fun MedicationsRepository.todayListAsOf(matching: List<MedicationIntake>): Instant? = withContext(isolation) {
    todayRead.asOf.takeIf { todayRead.intakes == matching }
}

/** The next account asks without a condition, its pages have shown nothing yet, and it never sees the order of the last one. */
suspend fun MedicationsRepository.forgetTodayRead() = withContext(isolation) {
    todayRead = TodayReadMemory()
    seenIntakes.clear()
    listLayoutHeld = null
    reminderThresholdsAskedAt = null
}

internal fun MedicationsRepository.Companion.asOf(of: HTTPURLResponse): Instant? =
    MedicationIntakeRecordedPush.date(of.value(forHTTPHeaderField = todayAsOfHeader))
