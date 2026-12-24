package dev.healthlog.android.repositories

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import dev.healthlog.android.models.MedicationIngredients
import dev.healthlog.android.models.NutrientServerCatalog
import dev.healthlog.android.models.SupplementLabelProposal
import dev.healthlog.android.models.documents.DocumentAIRunAccepted
import dev.healthlog.android.models.documents.DocumentAIRunStatus
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.math.max
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What a supplement holds: the codes the server takes, the lines of a
 * medication, and a picture of its label the server reads.
 */
class MedicationIngredientsRepository(private val api: APIClientProtocol, private val runs: AIRunsRepository = AIRunsRepository(api)) {
    @Serializable
    enum class Source(override val rawValue: String) : RawRepresentable {
        @SerialName("MANUAL")
        manual("MANUAL"),

        @SerialName("LABEL_AI")
        labelAI("LABEL_AI"),
    }

    @Serializable
    data class Line(val nutrient: String, val amount: Double, val unit: String)

    @Serializable
    data class PutBody(val ingredients: List<Line>, val source: Source)

    /** What is stored now, and whether the server works out the days behind it anew. */
    @Serializable(with = Stored.Serializer::class)
    data class Stored(val ingredients: MedicationIngredients, val recomputeQueued: Boolean) {
        @Serializable
        private data class Recompute(val queued: Boolean? = null)

        internal object Serializer : HandWrittenCodable<Stored>("MedicationIngredientsRepository.Stored") {
            override fun init(c: KeyedDecodingContainer) = Stored(
                ingredients = c.tryDecode<MedicationIngredients>("ingredients") ?: MedicationIngredients(emptyList()),
                recomputeQueued = c.tryDecode<Recompute>("recompute")?.queued ?: false,
            )
        }
    }

    // MARK: - Catalogue

    suspend fun catalog(): NutrientServerCatalog = api.send(APIRequest.get<NutrientServerCatalog>("/api/nutrients/catalog"))

    // MARK: - Save

    /** Replaces all lines. Sent once: the sheet keeps the key and tries again itself. */
    suspend fun save(medicationID: String, body: PutBody, idempotencyKey: IdempotencyKey): Stored =
        api.send(APIRequest<Stored>(method = HTTPMethod.put, path = path(medicationID), body = encodeJSON(body), idempotencyKey = idempotencyKey, maxRetries = 0))

    // MARK: - Label photo

    /** Straight away, or by way of a run on the server that [onStatus] hears of. */
    suspend fun readLabel(
        medicationID: String,
        jpeg: ByteArray,
        onStatus: suspend (DocumentAIRunStatus) -> Unit = {},
    ): SupplementLabelProposal {
        val (data, response) = api.download(extractRequest(medicationID = medicationID, jpeg = jpeg))
        if (response.statusCode != 202) return DocumentsRepository.decodeEnvelope(data, SupplementLabelProposal.serializer())
        val accepted = DocumentsRepository.decodeEnvelope(data, DocumentAIRunAccepted.serializer())
        return try {
            runs.wait(
                `for` = accepted.runId,
                firstDelay = (accepted.pollAfterMs ?: 1000).milliseconds,
                result = SupplementLabelProposal.serializer(),
                onStatus = onStatus,
            )
        } catch (_: HLError.RateLimited) {
            // A run keeps the code of the budget; any other 429 inside a run is a limit, never the budget.
            throw SupplementLabelReadFailure.rateLimited
        }
    }

    companion object {
        const val maxUploadBytes = 10 * 1024 * 1024

        /** The server takes no more for one medication. */
        const val maxLines = 40

        internal fun extractRequest(medicationID: String, jpeg: ByteArray): APIRequest<ByteArray> {
            if (!isJPEG(jpeg)) throw HLError.Server(status = 422, code = SupplementLabelReadFailure.fileTypeCode, message = "not a JPEG")
            if (jpeg.size > maxUploadBytes) {
                throw HLError.Server(status = 413, code = SupplementLabelReadFailure.fileTooLargeCode, message = "file too large")
            }
            val boundary = "HLSupplementLabel-${UUID.randomUUID().toString().uppercase()}"
            // One attempt: every reading of a label counts against an hourly limit.
            return APIRequest<ByteArray>(
                method = HTTPMethod.post,
                path = "${path(medicationID)}/extract",
                body = AvatarRepository.multipartBody(fieldName = "file", fileName = "label.jpg", mimeType = "image/jpeg", payload = jpeg, boundary = boundary),
                extraHeaders = mapOf("Content-Type" to "multipart/form-data; boundary=$boundary"),
                maxRetries = 0,
            )
        }

        internal fun path(medicationID: String): String = "/api/medications/${VisitsRepository.escaped(medicationID)}/ingredients"

        internal fun isJPEG(data: ByteArray): Boolean =
            data.size > 3 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte() && data[2] == 0xFF.toByte()

        /** A picture of any kind as a JPEG that fits: turned the right way up, and smaller step by step until it does. */
        fun labelJPEG(from: ByteArray, limit: Int = maxUploadBytes): ByteArray {
            var side = 0
            repeat(8) {
                val bitmap = tryOrNull {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(from))) { decoder, info, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        val longest = max(info.size.width, info.size.height)
                        if (side == 0) side = longest
                        if (side < longest) {
                            val scale = side.toDouble() / longest
                            decoder.setTargetSize(max(1, (info.size.width * scale).toInt()), max(1, (info.size.height * scale).toInt()))
                        }
                    }
                } ?: throw SupplementLabelReadFailure.unreadable
                val out = ByteArrayOutputStream()
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)) throw SupplementLabelReadFailure.unreadable
                if (out.size() <= limit) return out.toByteArray()
                side = max(1, (side * 0.7).toInt())
            }
            throw SupplementLabelReadFailure.fileTooLarge
        }
    }
}

/** Why a label could not be read, in the words of the sheet. */
class SupplementLabelReadFailure private constructor(val reason: Reason) : Exception() {
    enum class Reason { fileType, fileTooLarge, rateLimited, budgetExceeded, failed, unavailable, busy, offline, unreadable }

    override fun equals(other: Any?): Boolean = other is SupplementLabelReadFailure && other.reason == reason

    override fun hashCode(): Int = reason.hashCode()

    /** The sentence for the person. */
    val sentence: String
        get() = localized(
            when (reason) {
                Reason.fileType -> "medications.composition.label.error.fileType"
                Reason.fileTooLarge -> "medications.composition.label.error.fileTooLarge"
                Reason.rateLimited -> "medications.composition.label.error.rateLimited"
                Reason.budgetExceeded -> "medications.composition.label.error.budgetExceeded"
                Reason.failed -> "medications.composition.label.error.failed"
                Reason.unavailable -> "medications.composition.label.error.unavailable"
                Reason.busy -> "medications.composition.label.error.busy"
                Reason.offline -> "medications.composition.label.error.offline"
                Reason.unreadable -> "medications.composition.label.error.unreadable"
            },
        )

    companion object {
        const val fileTypeCode = "medications.ingredients.extract.fileType"
        const val fileTooLargeCode = "medications.ingredients.extract.fileTooLarge"
        const val rateLimitedCode = "medications.ingredients.extract.rateLimited"
        const val budgetExceededCode = "medications.ingredients.extract.budgetExceeded"
        const val failedCode = "medications.ingredients.extract.failed"

        val rateLimited: SupplementLabelReadFailure
            get() = SupplementLabelReadFailure(Reason.rateLimited)
        val unreadable: SupplementLabelReadFailure
            get() = SupplementLabelReadFailure(Reason.unreadable)
        val fileTooLarge: SupplementLabelReadFailure
            get() = SupplementLabelReadFailure(Reason.fileTooLarge)

        private val byCode: Map<String, Reason> = mapOf(
            fileTypeCode to Reason.fileType,
            fileTooLargeCode to Reason.fileTooLarge,
            rateLimitedCode to Reason.rateLimited,
            budgetExceededCode to Reason.budgetExceeded,
            failedCode to Reason.failed,
            "aiRuns.timedOut" to Reason.busy,
            "aiRuns.workerUnavailable" to Reason.busy,
            "aiRuns.readerBusy" to Reason.busy,
            "ai.provider.none" to Reason.unavailable,
        )
        private val byStatus: Map<Int, Reason> =
            mapOf(413 to Reason.fileTooLarge, 415 to Reason.fileType, 403 to Reason.unavailable, 503 to Reason.busy)

        /** Null for a reading somebody ended. */
        fun of(error: Throwable): SupplementLabelReadFailure? = when (error) {
            is CancellationException, is HLError.Canceled -> null
            is SupplementLabelReadFailure -> error
            // The code of a 429 does not get here. The hourly limit names a time, the budget of the day does not.
            is HLError.RateLimited -> SupplementLabelReadFailure(if (error.retryAfter == null) Reason.budgetExceeded else Reason.rateLimited)
            is HLError.Offline, is HLError.Network -> SupplementLabelReadFailure(Reason.offline)
            is HLError.ModuleDisabled, is HLError.AiUnavailable -> SupplementLabelReadFailure(Reason.unavailable)
            is HLError.Server -> SupplementLabelReadFailure(error.code?.let { byCode[it] } ?: byStatus[error.status] ?: Reason.failed)
            else -> SupplementLabelReadFailure(Reason.failed)
        }
    }
}

// inlined: message: `sentence`, every exception has a message of its own
