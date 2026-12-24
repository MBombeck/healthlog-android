package dev.healthlog.android.fhir

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val route = "/api/fhir/Patient/\$everything"

/**
 * From `ServerFHIREverythingServiceTests.swift`. The choice between the server
 * and the phone is not here: this app has no FHIR of its own, so without the
 * server there is none, see `HealthRecordExporterTest`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ServerFHIREverythingServiceTests {
    @get:Rule
    val server = TestServer()

    private val service by lazy { ServerFHIREverythingService(World(server).api) }

    private fun page(ids: List<String>, next: String? = null): Answer {
        val entries = ids.joinToString(",") { """{"resource":{"resourceType":"Observation","id":"$it","value":1.10}}""" }
        val link = listOfNotNull("""{"relation":"self","url":"$route?_offset=9"}""", next?.let { """{"relation":"next","url":"$it"}""" }).joinToString(",")
        val entry = if (ids.isEmpty()) "" else ""","entry":[$entries]"""
        return Answer(
            200, """{"type":"searchset","resourceType":"Bundle","total":3,"link":[$link]$entry}""", mapOf("Content-Type" to "application/fhir+json"),
        )
    }

    private fun parsed(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun offsets(): List<String?> = server.requests.map { it.url.queryParameter("_offset") }

    @Test
    fun `the next page is read from its link, and there is none without one`() {
        val self = """{"relation":"self","url":"https://x$route?_count=200&_offset=0"}"""
        val next = """{"relation":"next","url":"https://x$route?_count=200&_offset=200"}"""
        assertEquals(listOf("_count" to "200", "_offset" to "200"), ServerFHIREverythingService.nextPageQuery(parsed("""{"link":[$self,$next]}""")))
        assertNull(ServerFHIREverythingService.nextPageQuery(parsed("""{"link":[$self]}""")))
        assertNull(ServerFHIREverythingService.nextPageQuery(parsed("{}")))
    }

    @Test
    fun `the pages become one bundle and stay as they came`() = runBlocking {
        server.answer = { request ->
            when (request.url.queryParameter("_offset")) {
                "0" -> page(listOf("a", "b"), next = "https://other.example$route?_count=200&_offset=200")
                "200" -> page(listOf("c"))
                else -> Answer(500)
            }
        }
        val fetched = service.fetchEverything()
        assertEquals(3, fetched.entryCount)
        assertFalse(fetched.isEmpty)
        val text = fetched.json.decodeToString()
        val bundle = parsed(text)
        assertEquals(listOf("entry", "resourceType", "total", "type"), bundle.keys.toList())
        assertEquals("3", bundle.getValue("total").jsonPrimitive.content)
        val ids = bundle.getValue("entry").jsonArray.map { it.jsonObject.getValue("resource").jsonObject.getValue("id").jsonPrimitive.content }
        assertEquals(listOf("a", "b", "c"), ids)
        assertTrue("a number is not written anew", text.contains("1.10"))
        // The link names another host. Only its query counts, the token stays with this server.
        assertEquals(listOf("0", "200"), offsets())
        assertEquals("application/fhir+json", server.requests.first().headers["Accept"])
    }

    @Test
    fun `every page is asked for under the patient`() = runBlocking {
        server.answer = { if (it.url.queryParameter("_offset") == "0") page(listOf("a"), next = "?_offset=1") else page(listOf("b")) }
        assertEquals(2, service.fetchEverything().entryCount)
        assertEquals(listOf("GET $route", "GET $route"), server.asked.map { it.replace("%24", "\$") })
    }

    @Test
    fun `a bundle without entries says that it is empty`() = runBlocking {
        server.answer = { page(emptyList()) }
        val fetched = service.fetchEverything()
        assertEquals(0, fetched.entryCount)
        assertTrue(fetched.isEmpty)
        assertEquals("Bundle", parsed(fetched.json.decodeToString()).getValue("resourceType").jsonPrimitive.content)
    }

    @Test
    fun `without a next link one page is all`() = runBlocking {
        server.answer = { page(listOf("a")) }
        assertEquals(1, service.fetchEverything().entryCount)
        assertEquals(listOf("0"), offsets())
    }

    @Test
    fun `a page that names itself as the next one ends the reading`() = runBlocking {
        server.answer = { page(listOf("a"), next = "?_count=200&_offset=200") }
        service.fetchEverything()
        assertEquals(listOf("0", "200", "200"), offsets())
    }

    @Test
    fun `a refusal is an error and is not repeated`() {
        for (answer in listOf(Answer(429, """{"resourceType":"OperationOutcome"}"""), Answer(200, """{"resourceType":"OperationOutcome"}"""))) {
            server.requests.clear()
            server.answer = { answer }
            assertThrows(Exception::class.java) { runBlocking { service.fetchEverything() } }
            assertEquals(1, server.requests.size)
        }
    }
}
