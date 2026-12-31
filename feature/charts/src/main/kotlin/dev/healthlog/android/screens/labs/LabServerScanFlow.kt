package dev.healthlog.android.screens.labs

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.labs.LabsOCRCapability
import dev.healthlog.android.models.labs.LabsOCRCommitRequest
import dev.healthlog.android.models.labs.LabsOCRExtractResult
import dev.healthlog.android.models.labs.LabsOCRFailure
import dev.healthlog.android.repositories.LabsOCRRepository
import dev.healthlog.android.stores.LabScanStore
import dev.healthlog.android.util.FileTooLarge
import dev.healthlog.android.util.Task
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.toByteString

/** A page of a report as it goes out. */
class LabScanPage(val jpeg: ByteString, val width: Int, val height: Int)

/** Has the server read a report: what it can do, the read that runs, and what a failed one says. */
class LabServerScanFlow(private val repository: LabsOCRRepository) {
    /** Null until the server answered, and when it could not. */
    var capability: LabsOCRCapability? by mutableStateOf(null)
        private set
    var hasAsked by mutableStateOf(false)
        private set
    var isReading by mutableStateOf(false)
        private set
    private var task: Job? = null

    suspend fun loadCapability() {
        if (capability == null) capability = repository.capability()
        hasAsked = true
    }

    /** A server that only takes text needs a phone that recognises it. */
    val serverCanRead: Boolean get() = capability?.let { it.offersServerRead && it.mode == LabsOCRCapability.Mode.vision } == true
    val acceptsPDF: Boolean get() = serverCanRead && capability?.pdfSupported == true

    /** Stopped before anything was sent. */
    class LocalStop : Exception()

    /** Several pages go as one PDF, so they cost one read. A server that takes none reads them one by one. */
    fun read(into: LabScanStore, pages: suspend () -> List<LabScanPage>) = start(into) {
        val images = pages()
        val first = images.firstOrNull() ?: throw LocalStop()
        val pdf = if (images.size > 1 && acceptsPDF) LabScanPDF.of(images).takeIf { it.size <= LabsOCRRepository.maxUploadBytes } else null
        when {
            images.size == 1 -> repository.extract(LabsOCRRepository.Upload.Jpeg(first.jpeg))
            pdf != null -> repository.extract(LabsOCRRepository.Upload.Pdf(pdf))
            else -> readOneByOne(images) { repository.extract(LabsOCRRepository.Upload.Jpeg(it.jpeg)) }
        }
    }

    fun readPDF(into: LabScanStore, load: suspend (limit: Long) -> ByteString?) = start(into) {
        val pdf = try {
            load(LabsOCRRepository.maxUploadBytes.toLong())
        } catch (_: FileTooLarge) {
            throw LabsOCRRepository.tooLarge()
        }
        repository.extract(LabsOCRRepository.Upload.Pdf(pdf ?: throw LocalStop()))
    }

    fun cancel(scan: LabScanStore) {
        stop()
        scan.retake()
    }

    fun stop() {
        task?.cancel()
        task = null
        isReading = false
    }

    private fun start(scan: LabScanStore, work: suspend () -> LabsOCRExtractResult) {
        task?.cancel()
        scan.beginServerRead()
        isReading = true
        task = Task {
            try {
                scan.ingest(work())
            } catch (cancellation: CancellationException) {
                // Cancelled by the person: back at the choice, nothing to say.
                throw cancellation
            } catch (error: Exception) {
                scan.report(failure(`for` = error))
            }
            isReading = false
        }
    }

    companion object {
        fun failure(`for`: Exception): LabScanStore.Failure =
            if (`for` is LocalStop) LabScanStore.Failure.Load else LabScanStore.Failure.Server(LabsOCRFailure.of(`for`))

        /** These hold for every further page too. */
        private val stopsAll = setOf(
            LabsOCRFailure.budgetExceeded, LabsOCRFailure.rateLimited, LabsOCRFailure.consentRequired, LabsOCRFailure.unavailable, LabsOCRFailure.offline,
            LabsOCRFailure.backgroundEnded,
        )

        /** A page that fails is named and does not cost the others. Without a single row the first failure is what is said. */
        suspend fun <Page> readOneByOne(pages: List<Page>, read: suspend (Page) -> LabsOCRExtractResult): LabsOCRExtractResult {
            val parts = mutableListOf<Pair<Int, LabsOCRExtractResult>>()
            val unread = mutableListOf<Int>()
            var firstError: Exception? = null
            for ((offset, page) in pages.withIndex()) {
                val number = offset + 1
                try {
                    parts += number to read(page)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    firstError = firstError ?: error
                    unread += number
                    if (LabsOCRFailure.of(error) in stopsAll) {
                        unread += number + 1..pages.size
                        break
                    }
                }
            }
            if (firstError != null && parts.all { it.second.rows.isEmpty() }) throw firstError
            return merge(parts, unread)
        }

        fun merge(parts: List<Pair<Int, LabsOCRExtractResult>>, unread: List<Int>): LabsOCRExtractResult {
            val all = parts.flatMap { it.second.rows }
            val rows = all.take(LabsOCRCommitRequest.maxRows)
            val found = all.size + parts.sumOf { (_, result) -> result.rowsCapped?.let { it.found - it.kept } ?: 0 }
            return LabsOCRExtractResult(
                reportDate = parts.firstNotNullOfOrNull { it.second.reportDate },
                rows = rows,
                truncatedPages = parts.filter { it.second.truncatedPages != null }.map { it.first }.ifEmpty { null },
                unreadPages = (unread + parts.filter { it.second.unreadPages.isNotEmpty() }.map { it.first }).distinct().sorted(),
                stoppedBy = parts.firstNotNullOfOrNull { it.second.stoppedBy },
                rowsCapped = if (found > rows.size) LabsOCRExtractResult.RowsCapped(kept = rows.size, found = found) else null,
            )
        }

        // MARK: - Encoding

        /** Sharp enough for the small print of a report, and no more than a phone holds in memory. */
        private const val longestEdge = 4_096

        /** Reads a picture with its orientation. Null when it is none. */
        suspend fun page(resolver: ContentResolver, uri: Uri): LabScanPage? = withContext(Dispatchers.IO) {
            try {
                val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val edge = maxOf(info.size.width, info.size.height)
                    if (edge > longestEdge) decoder.setTargetSize(info.size.width * longestEdge / edge, info.size.height * longestEdge / edge)
                }
                jpeg(bitmap)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                null
            }
        }

        /** Smaller step by step, until the server takes it. */
        internal fun jpeg(bitmap: Bitmap): LabScanPage? {
            var current = bitmap
            repeat(5) {
                val bytes = ByteArrayOutputStream().also { current.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
                if (bytes.size <= LabsOCRRepository.maxUploadBytes) return LabScanPage(bytes.toByteString(), current.width, current.height)
                current = Bitmap.createScaledBitmap(current, maxOf(1, current.width * 7 / 10), maxOf(1, current.height * 7 / 10), true)
            }
            return null
        }
    }
}

/** Puts pictures into a PDF as they are, one to a page. The writer of Android would unpack them and make the file many times as large. */
object LabScanPDF {
    fun of(pages: List<LabScanPage>): ByteString {
        val out = Buffer()
        val offsets = mutableListOf<Long>()
        fun write(number: Int, body: Buffer.() -> Unit) {
            offsets += out.size
            out.writeUtf8("$number 0 obj\n").apply(body).writeUtf8("\nendobj\n")
        }
        out.writeUtf8("%PDF-1.4\n")
        write(1) { writeUtf8("<< /Type /Catalog /Pages 2 0 R >>") }
        // Three objects a page: the page, its picture, and what puts the one on the other.
        write(2) { writeUtf8("<< /Type /Pages /Count ${pages.size} /Kids [${pages.indices.joinToString(" ") { "${3 + it * 3} 0 R" }}] >>") }
        pages.forEachIndexed { index, page ->
            val number = 3 + index * 3
            write(number) {
                writeUtf8("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${page.width} ${page.height}] /Contents ${number + 2} 0 R /Resources << /XObject << /Im0 ${number + 1} 0 R >> >> >>")
            }
            write(number + 1) {
                writeUtf8("<< /Type /XObject /Subtype /Image /Width ${page.width} /Height ${page.height} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode ")
                writeUtf8("/Length ${page.jpeg.size} >>\nstream\n").write(page.jpeg).writeUtf8("\nendstream")
            }
            val draw = "q ${page.width} 0 0 ${page.height} 0 0 cm /Im0 Do Q"
            write(number + 2) { writeUtf8("<< /Length ${draw.length} >>\nstream\n$draw\nendstream") }
        }
        val table = out.size
        out.writeUtf8("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        for (offset in offsets) out.writeUtf8("${offset.toString().padStart(10, '0')} 00000 n \n")
        return out.writeUtf8("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$table\n%%EOF\n").readByteString()
    }
}

// inlined: pdf: LabScanPDF
// omitted: isChosen, sendsTextOnly, sentLines, noText, recognisedLines, useFixture: the choice between the phone and the server; here only the server reads
