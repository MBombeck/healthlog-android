package dev.healthlog.android.repositories

import dev.healthlog.android.TestServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import mockwebserver3.RecordedRequest
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A repository of the health record against a server on this machine. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
abstract class RecordRepositoryTest {
    @get:Rule
    val server = TestServer()

    protected fun body(request: RecordedRequest = server.requests.last()): JsonObject = Json.parseToJsonElement(request.body?.utf8().orEmpty()).jsonObject

    protected fun query(name: String, request: RecordedRequest = server.requests.last()): String? = request.url.queryParameter(name)

    protected fun JsonObject.text(name: String): String? = (get(name) as? JsonPrimitive)?.contentOrNull

    protected suspend fun failure(work: suspend () -> Unit): Throwable? = runCatching { work() }.exceptionOrNull()
}
