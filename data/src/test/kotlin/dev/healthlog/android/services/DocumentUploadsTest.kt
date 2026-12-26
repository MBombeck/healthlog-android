package dev.healthlog.android.services

import dev.healthlog.android.Answer
import dev.healthlog.android.models.AccountAccessEntry
import dev.healthlog.android.models.AccountAccessLevel
import dev.healthlog.android.models.AccountAccessSections
import dev.healthlog.android.models.AccountRecordKind
import dev.healthlog.android.models.documents.DocumentUploadDraft
import dev.healthlog.android.models.documents.DocumentUploadError
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.repositories.OutboxPayloadCiphering
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.stores.StoreTest
import dev.healthlog.android.util.HLClock
import java.io.File
import java.time.Duration
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A file on its way into the vault, when the person leaves, the app ends or the server says no. */
class DocumentUploadsTest : StoreTest() {
    @get:Rule
    val folder = TemporaryFolder()

    private val stored = """{"data":{"id":"doc-1","kind":"OTHER","mimeType":"application/pdf","byteSize":3,"status":"STORED"},"error":null}"""
    private val draft = DocumentUploadDraft("PDF".encodeUtf8(), filename = "scan.pdf", mimeType = "application/pdf", title = "Letter")
    private val kept get() = File(folder.root, "uploads")

    private fun uploads(cipher: OutboxPayloadCiphering = PlainOutboxPayloads(), owner: () -> String? = { "hermetic-user" }) =
        DocumentUploads(
            DocumentsRepository(world.api), directory = kept, cipher = cipher, currentOwner = owner,
            selectedRecord = { world.api.selectedAccountID() },
        )

    /** The process ends while a file is on its way: nobody cleans up. */
    private suspend fun leaveBehind() {
        val survivors = File(folder.root, "survivors")
        uploads().keeping(draft) { kept.copyRecursively(survivors) }
        survivors.copyRecursively(kept, overwrite = true)
        survivors.deleteRecursively()
        assertEquals(1, kept.list().orEmpty().size)
    }

    @Test
    fun `an upload that broke off with the app is sent again under its own key`() = onMain {
        server.answer = { Answer(201, stored) }
        var key: String? = null
        var scheduled = 0
        val first = uploads().apply { schedule = { scheduled += 1 } }
        val under = CompletableDeferred<Unit>()
        // The process ends while the request is out: nobody cleans up.
        val upload = launch(start = CoroutineStart.UNDISPATCHED) {
            first.keeping(draft) {
                key = it.raw
                under.complete(Unit)
                kept.copyRecursively(File(folder.root, "survivors"))
                CompletableDeferred<Unit>().await()
            }
        }
        under.await()
        upload.cancelAndJoin()
        assertEquals(1, scheduled)
        File(folder.root, "survivors").copyRecursively(kept, overwrite = true)

        assertTrue("another account leaves it alone, and nothing is left to do for this one", uploads { "someone-else" }.resume())
        assertEquals(emptyList<String>(), server.asked)
        world.keychain.setString("hermetic-user", KeychainKey.userID)
        assertTrue(uploads().resume())
        val sent = server.requests.single()
        assertEquals(key, sent.headers["Idempotency-Key"])
        assertTrue(sent.body?.utf8().orEmpty().contains("filename=\"scan.pdf\""))
        assertEquals(0, kept.list().orEmpty().size)
        assertTrue(uploads().resume())
        assertEquals(1, server.requests.size)
    }

    @Test
    fun `the job of the system lasts until an upload has ended`() = onMain {
        val uploads = uploads()
        val under = CompletableDeferred<Unit>()
        val answered = CompletableDeferred<Unit>()
        val upload = launch {
            uploads.keeping(draft) {
                under.complete(Unit)
                answered.await()
            }
        }
        under.await()
        assertFalse("somebody who only looks does not wait", uploads.resume())
        val job = async(start = CoroutineStart.UNDISPATCHED) { uploads.finish() }
        assertTrue(job.isActive)
        answered.complete(Unit)
        assertTrue(job.await())
        upload.join()
        assertEquals("what is under way is not sent twice", emptyList<String>(), server.asked)
    }

    // MARK: - Leaving while the file is being sealed

    private class Slow : OutboxPayloadCiphering {
        val began = CompletableDeferred<Unit>()
        val goesOn = CountDownLatch(1)

        override fun encrypt(plaintext: ByteString): ByteString {
            began.complete(Unit)
            goesOn.await()
            return plaintext
        }

        override fun decrypt(ciphertext: ByteString): ByteString = ciphertext
    }

    @Test
    fun `an upload that is taken back while its file is being sealed is over`() = onMain {
        val cipher = Slow()
        val uploads = uploads(cipher)
        var sent = false
        val upload = launch { uploads.keeping(draft) { sent = true } }
        cipher.began.await()
        upload.cancel()
        cipher.goesOn.countDown()
        upload.join()
        assertFalse(sent)
        assertEquals(emptyList<String>(), kept.list().orEmpty().toList())
        assertTrue("nothing is under way, the job of the system ends", uploads.finish())
        assertEquals(emptyList<String>(), server.asked)
    }

    // MARK: - A refusal, for now or for good

    @Test
    fun `what the server refuses for good is not sent again, and the person hears of it`() = onMain {
        for (answer in listOf(Answer.refusal(422, "documents.inbound.invalid"), Answer.refusal(400, "http.invalid"), Answer.refusal(404, "http.not_found"), Answer.refusal(415, "http.unsupported"), Answer.refusal(403, "module.disabled"))) {
            leaveBehind()
            server.answer = { answer }
            server.requests.clear()
            val uploads = uploads()
            var told = 0
            uploads.onGivenUp = { told += 1 }
            assertTrue("$answer", uploads.resume())
            assertEquals("$answer", 1, server.requests.size)
            assertEquals("$answer", 1, told)
            // The process ends before anybody looked. The next one still knows.
            assertTrue(uploads().resume())
            assertEquals("$answer", 1, server.requests.size)
            assertEquals(emptyList<String>(), uploads { "someone-else" }.takeGivenUp(isInFront = true))
            val next = uploads()
            assertEquals(listOf("scan.pdf"), next.takeGivenUp(isInFront = false))
            assertEquals("once", emptyList<String>(), next.takeGivenUp(isInFront = true))
            assertEquals("seen", emptyList<String>(), uploads().takeGivenUp(isInFront = true))
            assertEquals(emptyList<String>(), kept.list().orEmpty().toList())
        }
    }

    @Test
    fun `what passes is tried again`() = onMain {
        leaveBehind()
        // A 404 or 422 without the form of the server is a page of a proxy.
        for (status in listOf(503, 429, 408, 500, 404, 422)) {
            server.answer = { Answer(status) }
            assertFalse("$status", uploads().resume())
            assertEquals("$status", 1, kept.list().orEmpty().size)
        }
        server.answer = { Answer(201, "stored, but not as this app knows it") }
        server.requests.clear()
        assertTrue("it is there, only the answer is not to be read", uploads().resume())
        assertEquals(1, server.requests.size)
        assertEquals(emptyList<String>(), kept.list().orEmpty().toList())
    }

    @Test
    fun `after a week it is given up without a request`() = onMain {
        leaveBehind()
        HLClock.hold(HLClock.now() + Duration.ofDays(8), HLClock.zone())
        try {
            assertTrue(uploads().resume())
        } finally {
            HLClock.release()
        }
        assertEquals(emptyList<String>(), server.asked)
        assertEquals(listOf("scan.pdf"), uploads().takeGivenUp(isInFront = true))
    }

    // MARK: - Whose record

    private val child = AccountAccessEntry(
        accountId = "child-1", username = "child", displayName = null, fullName = null, level = AccountAccessLevel.manage,
        recordKind = AccountRecordKind.managed, sections = AccountAccessSections.All, canWrite = true,
    )

    @Test
    fun `a file for another record never lands in one's own`() = onMain {
        server.answer = { Answer(201, stored) }
        world.api.selectAccount(child)
        leaveBehind()
        world.api.selectAccount(null)
        assertTrue("nothing to do as long as another record is on the screen", uploads().resume())
        assertEquals(emptyList<String>(), server.asked)
        assertEquals("it is not thrown away either", 1, kept.list().orEmpty().size)

        world.api.selectAccount(child)
        assertTrue(uploads().resume())
        assertEquals("child-1", server.requests.single().headers["X-HealthLog-Account"])
        assertEquals(emptyList<String>(), kept.list().orEmpty().toList())
    }

    @Test
    fun `a record that changes between the pick and the request stops the request`() = onMain {
        server.answer = { Answer(201, stored) }
        val refused = runCatching {
            uploads().keeping(draft) { key ->
                world.api.selectAccount(child)
                DocumentsRepository(world.api).upload(draft, usage = null, idempotencyKey = key)
            }
        }
        assertTrue("$refused", refused.exceptionOrNull() is DocumentUploadError.Generic)
        assertEquals(emptyList<String>(), server.asked)
    }
}
