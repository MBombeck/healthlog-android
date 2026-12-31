package dev.healthlog.sync

import dev.healthlog.sync.api.ApiException
import dev.healthlog.sync.api.BatchRequest
import dev.healthlog.sync.api.BatchResponse
import dev.healthlog.sync.api.HealthLogApi
import dev.healthlog.sync.api.ItemResult
import dev.healthlog.sync.sync.SyncWorker
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A proxy or a login in front of the server answers too. Only HealthLog's own words end a pairing or drop an item. */
class ForeignAnswerTest {
    private val server = "https://health.example.org/".toHttpUrl()
    private val keys = mutableListOf<String?>()
    private var code = 200
    private var body = ""

    private val api = HealthLogApi(
        OkHttpClient.Builder().addInterceptor { chain ->
            keys += chain.request().header("Idempotency-Key")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("")
                .body(body.toResponseBody("text/html".toMediaType())).build()
        }.build(),
    )
    private val request = BatchRequest("incremental", emptyList(), emptyList(), listOf("a", "b"))

    private suspend fun stateFails() = runCatching { api.state(server, "t") }.exceptionOrNull()

    @Test
    fun `only HealthLog itself can turn the phone away`() = runTest {
        val foreign = listOf(
            "", "<html>Sign in</html>", """{"error":"unauthorized"}""", """{"status":"KO"}""", "null", "[]",
            """{"data":null}""", """{"data":null,"error":null}""", """{"data":null,"error":{"code":1}}""", """{"data":{},"error":"no"}""",
        )
        for (status in listOf(401, 403, 404, 410, 422)) {
            code = status
            for (page in foreign) {
                body = page
                val e = stateFails() as? ApiException.RetryLater
                assertEquals("$status $page", status to true, e?.code to e?.foreign)
                assertEquals(SyncError.SERVER_UNREACHABLE, SyncWorker.setback(e!!, online = true)?.error)
            }
            body = """{"data":null,"error":"No"}"""
            val e = stateFails()
            if (status == 401) assertTrue("$e", e is ApiException.Unauthorized) else assertEquals(status, (e as? ApiException.Failed)?.code)
        }
    }

    @Test
    fun `the same batch goes out again under the same key`() = runTest {
        for ((status, page) in listOf(401 to "<html></html>", 404 to "", 422 to "no", 502 to "")) {
            code = status
            body = page
            assertTrue(runCatching { api.batch(server, "t", request) }.exceptionOrNull() is ApiException.RetryLater)
        }
        assertEquals(4, keys.size)
        assertEquals("one key", 1, keys.toSet().size)
    }

    @Test
    fun `too large for a proxy still means a smaller batch`() = runTest {
        code = 413
        body = "<html>Request Entity Too Large</html>"
        assertEquals(413, (runCatching { api.batch(server, "t", request) }.exceptionOrNull() as? ApiException.Failed)?.code)
    }

    @Test
    fun `an answer without data is not a server that wants nothing`() = runTest {
        for (page in listOf("", """{"status":"ok"}""")) {
            body = page
            assertEquals(page, true, (stateFails() as? ApiException.RetryLater)?.foreign)
        }
    }

    @Test
    fun `an answer that leaves an item out has not taken the batch`() {
        fun answer(vararg at: Int) = BatchResponse(results = at.map { ItemResult(kind = "delete", index = it, status = "deleted") })
        assertFalse(BatchResponse().settled(request))
        assertFalse(answer(0).settled(request))
        assertTrue(answer(0, 1).settled(request))
        assertFalse(answer(0, 1).copy(results = answer(0).results + ItemResult("delete", 1, "write_later")).settled(request))
    }

    /** The token and the readings go to the address the person entered, and to no other. */
    @Test
    fun `a redirect is not followed`() = runTest {
        MockWebServer().use { elsewhere ->
            elsewhere.start()
            MockWebServer().use { entered ->
                entered.start()
                for (status in listOf(301, 302, 307, 308)) {
                    entered.enqueue(MockResponse.Builder().code(status).addHeader("Location", elsewhere.url("/api/sync/health-connect/state").toString()).build())
                    val api = HealthLogApi()
                    assertTrue("$status", runCatching { api.batch(entered.url("/"), "t", request) }.isFailure)
                }
                assertEquals(4, entered.requestCount)
            }
            assertEquals(0, elsewhere.requestCount)
        }
    }
}
