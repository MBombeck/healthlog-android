package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.documents.DocumentChatMessageRole
import dev.healthlog.android.repositories.DocumentAIConsentLease
import dev.healthlog.android.repositories.DocumentAIConsentLeaseProvider
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.stores.DocumentChatStore.ErrorState
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The conversation about a document, piece by piece as it comes from the server. */
class DocumentChatStoreTests : StoreTest() {
    private fun store(): DocumentChatStore {
        val lease = DocumentAIConsentLease(ownerUserID = "hermetic-user", bearerToken = "bearer-1", scope = DocumentAIConsentLease.Scope.ServerManaged)
        return DocumentChatStore(DocumentsRepository(world.api, externalAIConsent = DocumentAIConsentLeaseProvider { lease }), documentId = "d1")
    }

    private fun stream(vararg frames: String) = Answer(200, frames.joinToString("") { "data: $it\n\n" }, headers = mapOf("Content-Type" to "text/event-stream"))

    @Test
    fun `the pieces become one answer, and the conversation is kept`() = onMain {
        server.answer = {
            stream(
                """{"type":"token","token":"Your "}""", """{"type":"token","token":"CRP is 5.4."}""",
                """{"type":"done","conversationId":"c-1","messageId":"m-1"}""",
            )
        }
        val store = store()
        store.send("What is my CRP?")
        assertNull(store.errorState)
        assertFalse(store.isResponding)
        assertEquals("", store.streamingText)
        assertEquals(listOf(DocumentChatMessageRole.user, DocumentChatMessageRole.assistant), store.messages.map { it.role })
        assertEquals("Your CRP is 5.4.", store.messages.last().text)
        assertEquals("m-1", store.messages.last().id)
        assertEquals("c-1", store.conversationId)
    }

    @Test
    fun `a limit is said calmly, and the question stays`() = onMain {
        server.answer = { stream("""{"type":"error","code":"documents.chat.budgetExceeded","message":"budget"}""") }
        val store = store()
        store.send("Hello")
        assertEquals(ErrorState.limitReached, store.errorState)
        assertFalse(store.isResponding)
        assertEquals(listOf(DocumentChatMessageRole.user), store.messages.map { it.role })
        assertEquals("", store.streamingText)
    }

    @Test
    fun `why there is no conversation at all`() = onMain {
        val reasons = mapOf(
            Answer.refusal(422, "documents.inbound.notIndexed") to ErrorState.notIndexed,
            Answer.refusal(403, "consent.ai.required") to ErrorState.consentRequired,
        )
        for ((answer, reason) in reasons) {
            server.answer = { answer }
            val store = store()
            store.send("Hello")
            assertEquals(reason, store.errorState)
            assertFalse(store.isResponding)
        }
    }

    @Test
    fun `the newest conversation is taken up again`() = onMain {
        val head = """"id":"c-1","title":"Question","createdAt":"z","updatedAt":"z","messageCount":2"""
        server.answer = { request ->
            if (request.url.queryParameter("conversationId") == null) {
                Answer.data("""{"conversations":[{$head}],"nextCursor":null}""")
            } else {
                Answer.data(
                    """
                    {$head,"summary":null,"messages":[
                      {"id":"m1","role":"user","content":"What is my CRP?","createdAt":"z"},
                      {"id":"m2","role":"assistant","content":"5.4 mg/l.","createdAt":"z"}]}
                    """,
                )
            }
        }
        val store = store()
        store.loadHistory()
        assertEquals("c-1", store.conversationId)
        assertEquals(listOf("What is my CRP?", "5.4 mg/l."), store.messages.map { it.text })
        assertTrue(store.didLoadHistory)
    }

    /** The server stores no answer to a crisis, so a history that comes late does not have it. */
    @Test
    fun `a history that comes late leaves the shown answer alone`() = onMain {
        val comes = CountDownLatch(1)
        server.answer = { request ->
            when {
                request.method == "POST" -> stream("""{"type":"token","token":"Please talk to someone. 112"}""", """{"type":"done"}""")
                request.url.queryParameter("conversationId") == null -> {
                    comes.await(20, TimeUnit.SECONDS)
                    Answer.data("""{"conversations":[{"id":"c-1","title":"t","createdAt":"z","updatedAt":"z"}],"nextCursor":null}""")
                }
                else -> Answer.data("""{"id":"c-1","title":"t","createdAt":"z","updatedAt":"z","summary":null,"messages":[{"id":"m1","role":"user","content":"Earlier","createdAt":"z"}]}""")
            }
        }
        val store = store()
        val reading = launch(start = CoroutineStart.UNDISPATCHED) { store.loadHistory() }
        store.send("Help")
        comes.countDown()
        withTimeout(10.seconds) { reading.join() }
        assertEquals(listOf("Help", "Please talk to someone. 112"), store.messages.map { it.text })
        assertNull("the next question does not go to the thread nobody saw", store.conversationId)
    }

    @Test
    fun `who leaves during an answer can still end it, and until then there is no second one`() = onMain {
        val goesOn = CountDownLatch(1)
        server.answer = {
            goesOn.await(20, TimeUnit.SECONDS)
            stream("""{"type":"token","token":"Late"}""", """{"type":"done","conversationId":"c-1","messageId":"m-1"}""")
        }
        val store = store()
        val page = launch(start = CoroutineStart.UNDISPATCHED) { store.send("Hello") }
        withTimeout(10.seconds) { while (server.asked.isEmpty()) delay(5) }
        page.cancel()
        delay(50)
        assertTrue(store.isResponding)
        store.send("And another thing")
        assertEquals(1, server.asked.size)

        store.cancel()
        withTimeout(10.seconds) { page.join() }
        goesOn.countDown()
        assertFalse(store.isResponding)
        assertNull(store.errorState)
        assertEquals("", store.streamingText)
        assertEquals(listOf("Hello"), store.messages.map { it.text })
    }

    @Test
    fun `nothing typed, nothing asked`() = onMain {
        val store = store()
        store.send("   ")
        assertTrue(store.messages.isEmpty())
        assertTrue(server.asked.isEmpty())
        assertFalse(store.isResponding)
    }
}
