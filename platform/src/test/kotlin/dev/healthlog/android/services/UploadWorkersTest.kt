package dev.healthlog.android.services

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker.Result
import androidx.work.NetworkType
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.documents.DocumentUploadDraft
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HTTPURLResponse
import java.io.File
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.ByteString.Companion.encodeUtf8
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The two jobs of the system that keep the app going while a file is sent. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 36])
class UploadWorkersTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val isInFront = LabUploadGraceWorker.isInFront

    @Before
    fun startWorkManager() = WorkManagerTestInitHelper.initializeTestWorkManager(context)

    @After
    fun restore() {
        LabUploadGraceWorker.isInFront = isInFront
        LabUploadGraceWorker.holds.clear()
    }

    /** A server nobody reaches. */
    private object NoServer : APIClientProtocol {
        override suspend fun <T : Any> send(request: APIRequest<T>): T = throw HLError.Offline
        override suspend fun sendVoid(request: APIRequest<EmptyPayload>): Unit = throw HLError.Offline
        override suspend fun download(request: APIRequest<ByteArray>): Pair<ByteArray, HTTPURLResponse> = throw HLError.Offline
    }

    private fun uploads() = DocumentUploads(
        DocumentsRepository(NoServer), directory = File(folder.root, "uploads"), cipher = PlainOutboxPayloads(),
        currentOwner = { "user-1" }, selectedRecord = { null },
    )

    private val draft = DocumentUploadDraft("PDF".encodeUtf8(), filename = "scan.pdf", mimeType = "application/pdf")

    private suspend fun conditions(name: String): List<NetworkType> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(name).first().map { it.constraints.requiredNetworkType }

    // MARK: - Documents

    @Test
    fun `an upload asks for a job, and a network without the internet is good enough for it`() = runBlocking {
        val uploads = uploads()
        DocumentUploadWorker.attach(uploads, context)
        uploads.keeping(draft) { }
        assertEquals(listOf(NetworkType.NOT_REQUIRED), conditions(DocumentUploadWorker.name))
        assertEquals("nothing is left for later", emptyList<NetworkType>(), conditions(DocumentUploadWorker.later))
    }

    @Test
    fun `what could not be sent is tried again with the next network`() = runBlocking {
        // An earlier process ended in the middle.
        uploads().keeping(draft) { File(folder.root, "uploads").copyRecursively(File(folder.root, "survivors")) }
        File(folder.root, "survivors").copyRecursively(File(folder.root, "uploads"), overwrite = true)
        DocumentUploadWorker.attach(uploads(), context)

        val job = TestListenableWorkerBuilder<DocumentUploadWorker>(context).build()
        assertEquals(Result.success(), job.doWork())
        assertEquals(listOf(NetworkType.CONNECTED), conditions(DocumentUploadWorker.later))
        val later = TestListenableWorkerBuilder<DocumentUploadWorker>(context).setTags(listOf(DocumentUploadWorker.later)).build()
        assertEquals("with a growing pause", Result.retry(), later.doWork())

        File(folder.root, "uploads").deleteRecursively()
        assertEquals(Result.success(), later.doWork())
    }

    // MARK: - Lab reports

    private fun worker(id: UUID) = TestListenableWorkerBuilder<LabUploadGraceWorker>(context).setId(id).build()

    @Test
    fun `the job lasts as long as the upload`() = runBlocking {
        val id = UUID.randomUUID()
        var expired = false
        val hold = LabUploadGraceWorker.Hold { expired = true }
        LabUploadGraceWorker.holds[id] = hold
        var result: Result? = null
        val job = launch(start = CoroutineStart.UNDISPATCHED) { result = worker(id).doWork() }
        assertTrue(job.isActive)
        hold.ended.complete(Unit)
        job.join()
        assertEquals(Result.success(), result)
        assertFalse(expired)
        assertEquals("a job of an earlier process has nothing to wait for", Result.success(), worker(UUID.randomUUID()).doWork())
    }

    @Test
    fun `a job the system ends takes the upload with it only when nobody looks`() = runBlocking {
        for (front in listOf(true, false)) {
            val id = UUID.randomUUID()
            var expired = false
            LabUploadGraceWorker.isInFront = { front }
            LabUploadGraceWorker.holds[id] = LabUploadGraceWorker.Hold { expired = true }
            launch(start = CoroutineStart.UNDISPATCHED) { worker(id).doWork() }.cancelAndJoin()
            assertEquals("in front: $front", !front, expired)
        }
    }

    @Test
    fun `an upload that is over lets go of its job`() = runBlocking {
        val end = WorkManagerLabUploadGrace(context).begin(name = "report") { }
        assertEquals(1, LabUploadGraceWorker.holds.size)
        end()
        assertEquals(0, LabUploadGraceWorker.holds.size)
        withTimeout(10.seconds) {
            WorkManager.getInstance(context).getWorkInfosByTagFlow("report").first { infos -> infos.isNotEmpty() && infos.all { it.state.isFinished } }
        }
        Unit
    }
}
