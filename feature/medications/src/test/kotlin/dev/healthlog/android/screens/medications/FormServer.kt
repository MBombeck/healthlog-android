package dev.healthlog.android.screens.medications

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HTTPURLResponse
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.hlJson
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** The server behind a form: it lists [medications], keeps what is created and says no with [refusal]. */
internal class FormServer(private val medications: String = "[]") : APIClientProtocol {
    /** The body of every `POST /api/medications` that was answered. */
    val created = CopyOnWriteArrayList<JsonObject>()

    @Volatile
    var refusal: HLError? = null

    override suspend fun <T : Any> send(request: APIRequest<T>): T {
        val answer = when {
            request.method == HTTPMethod.post && request.path == "/api/medications" -> {
                refusal?.let { throw it }
                created += Json.parseToJsonElement(checkNotNull(request.body).decodeToString()).jsonObject
                """{"id":"new-${created.size}","name":"New","dose":"1 mg","active":true,"schedules":[]}"""
            }
            request.path == "/api/medications" -> medications
            else -> "[]"
        }
        return hlJson.decodeFromString(request.response, answer)
    }

    override suspend fun sendVoid(request: APIRequest<EmptyPayload>) = Unit
    override suspend fun download(request: APIRequest<ByteArray>): Pair<ByteArray, HTTPURLResponse> = throw HLError.Offline

    fun store(): MedicationsStore {
        val defaults = InMemoryUserDefaults()
        val outbox = OutboxQueue(OutboxStore.makeInMemory(ApplicationProvider.getApplicationContext<Application>(), PlainOutboxPayloads()))
        return MedicationsStore(MedicationsRepository(this, outbox, capabilityDefaults = defaults), capabilityDefaults = defaults)
    }
}
