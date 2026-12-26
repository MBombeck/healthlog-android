package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.models.AIProvider
import dev.healthlog.android.models.AIProviderConfig
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.documents.DocumentAIConsentError
import dev.healthlog.android.models.documents.DocumentChatError
import dev.healthlog.android.models.documents.DocumentChatStreamToken
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.stores.StoreTest
import dev.healthlog.android.stores.resolveDocumentAIConsentScope
import dev.healthlog.android.thrownBy
import dev.healthlog.android.util.HTTPURLResponse
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.toList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Asking a model about a document sends only an id, but it lets the server hand
 * the original to somebody else. So the consent is held against the wire, not
 * against the page.
 */
class DocumentAIConsentLeaseTests : StoreTest() {
    private fun lease(owner: String = "user-A", bearer: String = "token-A") =
        DocumentAIConsentLease(ownerUserID = owner, bearerToken = bearer, scope = DocumentAIConsentLease.Scope.ServerManaged)

    private fun repository(provider: suspend () -> DocumentAIConsentLease?) =
        DocumentsRepository(world.api, externalAIConsent = DocumentAIConsentLeaseProvider(provider))

    private val indexed = Answer.data("""{"documentId":"d1","indexed":true,"tokenCount":0}""")
    private val chatLines = listOf(
        """data: {"type":"token","token":"ok"}""",
        """data: {"type":"done","conversationId":"c1","messageId":"m1"}""",
    )
    private val chat = Answer(200, chatLines.joinToString("") { "$it\n\n" }, headers = mapOf("Content-Type" to "text/event-stream"))

    @Test
    fun `the consent for the server and the one for a provider do not stand in for each other`() {
        fun scope(config: AIProviderConfig, managed: Boolean = false, provider: Boolean = false) =
            resolveDocumentAIConsentScope(config, hasServerManagedConsent = managed, hasConfiguredProviderConsent = provider)
        val managed = AIProviderConfig(aiAvailable = true, managedBy = "server")
        assertEquals(DocumentAIConsentLease.Scope.ServerManaged, scope(managed, managed = true))
        assertNull(scope(managed, provider = true))
        val unknown = AIProviderConfig(provider = "FUTURE_OAUTH", aiAvailable = true, managedBy = "user")
        assertEquals(DocumentAIConsentLease.Scope.ServerManaged, scope(unknown, managed = true))
        val own = AIProviderConfig(provider = "ANTHROPIC", hasAnthropicKey = true)
        assertEquals(DocumentAIConsentLease.Scope.ServerProvider(AIProvider.anthropic.rawValue), scope(own, provider = true))
        assertNull(scope(own, managed = true))
        for (nothing in listOf(own.copy(aiAvailable = false, managedBy = "user"), AIProviderConfig())) assertNull(scope(nothing, managed = true, provider = true))
    }

    @Test
    fun `without a consent nothing that reads a document reaches the wire`() = onMain {
        server.answer = { indexed }
        val repository = repository { null }
        val operations: List<suspend (DocumentsRepository) -> Unit> = listOf(
            { it.extract(id = "d1") },
            { it.suggest(id = "d1") },
            { it.summary(id = "d1") },
            { it.index(id = "d1") },
            { it.reindexAll() },
        )
        for ((index, operation) in operations.withIndex()) {
            assertEquals("$index", DocumentAIConsentError.ConsentRequired, thrownBy { operation(repository) })
        }
        assertEquals(DocumentChatError.ConsentRequired, thrownBy { repository.chatStream(id = "d1", message = "question").collect {} })
        assertEquals(emptyList<String>(), server.asked)
    }

    @Test
    fun `a conversation is never opened with the bearer of the next account`() = onMain {
        server.answer = { chat }
        world.keychain.setString("token-B", KeychainKey.authToken)
        var lookups = 0
        val repository = repository {
            lookups += 1
            if (lookups == 1) lease() else lease(owner = "user-B", bearer = "token-B")
        }
        assertEquals(DocumentChatError.ConsentRequired, thrownBy { repository.chatStream(id = "d1", message = "question").collect {} })
        assertEquals(emptyList<String>(), server.asked)
        assertEquals(2, lookups)
    }

    @Test
    fun `a conversation keeps the bearer it was agreed with`() = onMain {
        server.answer = { chat }
        world.keychain.setString("token-B", KeychainKey.authToken)
        val pieces = repository { lease() }.chatStream(id = "d1", message = "question").toList()
        assertEquals("Bearer token-A", server.requests.single().headers["Authorization"])
        assertEquals(listOf(DocumentChatStreamToken.Token("ok"), DocumentChatStreamToken.Done(conversationId = "c1", messageId = "m1")), pieces)
    }

    /** A connection the test feeds by hand. */
    private class ControlledChat : APIClientProtocol {
        val lines = Channel<String>(Channel.UNLIMITED)
        val opened = CompletableDeferred<Unit>()

        override suspend fun <T : Any> send(request: APIRequest<T>): T = error("unexpected")
        override suspend fun sendVoid(request: APIRequest<EmptyPayload>): Unit = error("unexpected")
        override suspend fun download(request: APIRequest<ByteArray>): Pair<ByteArray, HTTPURLResponse> = error("unexpected")
        override suspend fun streamLines(request: APIRequest<ByteArray>): Flow<String> = lines.consumeAsFlow().also { opened.complete(Unit) }
    }

    @Test
    fun `a consent taken back before the first piece shows nothing and ends the connection`() = onMain {
        var current: DocumentAIConsentLease? = lease()
        val api = ControlledChat()
        val repository = DocumentsRepository(api, externalAIConsent = DocumentAIConsentLeaseProvider { current })
        val pieces = mutableListOf<DocumentChatStreamToken>()
        val reading = async { thrownBy { repository.chatStream(id = "d1", message = "question").collect { pieces += it } } }
        api.opened.await()
        current = null
        chatLines.forEach { api.lines.trySend(it) }
        assertEquals(DocumentChatError.ConsentRequired, reading.await())
        assertEquals(emptyList<DocumentChatStreamToken>(), pieces)
        assertTrue("nobody listens any more", api.lines.trySend("").isClosed)
    }

    /** Holds the second question, the one right before the wire. */
    private class Suspended(var lease: DocumentAIConsentLease?) {
        val validating = CompletableDeferred<Unit>()
        val goesOn = CompletableDeferred<Unit>()
        private var lookups = 0

        suspend fun current(): DocumentAIConsentLease? {
            lookups += 1
            if (lookups == 2) {
                validating.complete(Unit)
                goesOn.await()
            }
            return lease
        }
    }

    @Test
    fun `a consent taken back or an account changed right before the wire stops the request`() = onMain {
        server.answer = { indexed }
        for (next in listOf(null, lease(owner = "user-B", bearer = "token-B"))) {
            val state = Suspended(lease())
            val asking = async { thrownBy { repository(state::current).index(id = "d1") } }
            state.validating.await()
            state.lease = next
            state.goesOn.complete(Unit)
            assertEquals("$next", DocumentAIConsentError.ConsentRequired, asking.await())
        }
        assertEquals(emptyList<String>(), server.asked)
    }

    @Test
    fun `an answer that comes after the consent was taken back is thrown away`() = onMain {
        val current = AtomicReference<DocumentAIConsentLease?>(lease())
        server.answer = {
            current.set(null)
            indexed
        }
        assertEquals(DocumentAIConsentError.ConsentRequired, thrownBy { repository { current.get() }.index(id = "d1") })
        assertEquals(1, server.asked.size)
    }

    @Test
    fun `a consent that holds permits one request with its own bearer`() = onMain {
        server.answer = { indexed }
        assertTrue(repository { lease() }.index(id = "d1").indexed)
        assertEquals("Bearer token-A", server.requests.single().headers["Authorization"])
    }
}

// Left out: exactServerScopeIsRequired tests resolveDocumentAIConsentScope, which comes with the settings of AI.
