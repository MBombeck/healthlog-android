package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.EmailChannelConfig
import dev.healthlog.android.models.NotificationChannelTestFailure
import dev.healthlog.android.repositories.EmailChannelRepository
import dev.healthlog.android.util.HLError
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The channel "E-mail". Its card is tested in :feature:settings. */
class EmailChannelTests : StoreTest() {
    private val saved = """{"enabled":true,"recipient":"person@example.org","smtpConfigured":true}"""
    private val fresh = """{"enabled":false,"recipient":"","smtpConfigured":true}"""
    private val noMail = """{"enabled":false,"recipient":"","smtpConfigured":false}"""
    private val notConfigured = Answer(400, """{"data":null,"error":"Email is not configured on this instance"}""")

    private fun store(answer: (RecordedRequest) -> Answer): EmailChannelStore {
        server.answer = answer
        return EmailChannelStore(EmailChannelRepository(world.api))
    }

    private val status: (EmailChannelStore) -> Int? = { (it.error as? HLError.Server)?.status }

    @Test
    fun `the card comes with a server that can send mail`() = onMain {
        val store = store { Answer.data(saved) }
        assertFalse("nothing before the answer", store.showsCard)
        store.load()
        assertEquals(EmailChannelConfig(enabled = true, recipient = "person@example.org", smtpConfigured = true), store.config)
        assertTrue(store.showsCard)
        assertEquals(listOf("GET /api/settings/email"), server.asked)
    }

    @Test
    fun `a logout takes the address along`() = onMain {
        val store = store { Answer.data(saved) }.also { it.load() }
        store.clearOnLogout()
        assertEquals(null, store.config)
        assertFalse(store.showsCard)
    }

    @Test
    fun `without mail, without the field and without an answer there is no card`() = onMain {
        for (answer in listOf(Answer.data(noMail), Answer.data("""{"enabled":true,"recipient":"a@b.example"}"""), Answer.refusal(403, "forbidden"))) {
            val store = store { answer }
            store.load()
            assertFalse("${answer.body}", store.showsCard)
        }
    }

    @Test
    fun `a save sends the address and the switch and reads again`() = onMain {
        val store = store { if (it.method == "PUT") Answer.data("""{"saved":true}""") else Answer.data(saved) }
        store.save("person@example.org", enabled = true)
        assertEquals("""{"recipient":"person@example.org","enabled":true}""", server.requests.first().body?.utf8())
        assertEquals(listOf("PUT /api/settings/email", "GET /api/settings/email"), server.asked)
        assertNull(store.error)
    }

    @Test
    fun `a refused address keeps the card`() = onMain {
        val store = store { if (it.method == "PUT") Answer(422, """{"data":null,"error":"Invalid data"}""") else Answer.data(fresh) }
        store.load()
        store.save("not-an-address", enabled = true)
        assertEquals(422, status(store))
        assertTrue(store.showsCard)
    }

    @Test
    fun `the operator took the sending away, so the card goes`() = onMain {
        var mail = true
        val store = store {
            if (it.method == "GET") Answer.data(if (mail) fresh else noMail) else notConfigured.also { mail = false }
        }
        store.load()
        assertTrue(store.showsCard)
        store.sendTest()
        assertEquals(400, status(store))
        assertFalse(store.showsCard || store.testSucceeded)
    }

    @Test
    fun `a test goes out once and says how it went`() = onMain {
        val store = store { Answer.data("""{"sent":true}""") }
        store.sendTest()
        assertEquals(listOf("POST /api/settings/email/test"), server.asked)
        assertTrue(store.testSucceeded && store.error == null)
        server.requests.clear()
        val refused = store { Answer(502, """{"data":null,"error":"Rejected.","meta":{"errorCode":"upstream_rejected","smtpCode":550}}""") }
        refused.sendTest()
        assertEquals(1, server.requests.size)
        assertEquals(NotificationChannelTestFailure(NotificationChannelTestFailure.Reason.upstreamRejected, smtpCode = 550), refused.testFailure)
        assertTrue(!refused.testSucceeded && refused.error == null)
    }
}
