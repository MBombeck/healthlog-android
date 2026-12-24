package dev.healthlog.android.models.documents

import dev.healthlog.android.models.imaging.ImagingExam
import dev.healthlog.android.models.imaging.ImagingExamWire
import dev.healthlog.android.models.imaging.ImagingModality
import dev.healthlog.android.models.imaging.ImagingSide
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** An imaging exam the document is filed with. The exam writes the link; the document only names it. */
@Serializable(with = DocumentImagingLink.Serializer::class)
data class DocumentImagingLink(
    val examId: String,
    val modality: ImagingModality,
    val bodyPart: String? = null,
    val side: ImagingSide? = null,
    /** The day of the exam at midnight UTC. A day, not a moment. */
    val performedAt: String,
) {
    val id: String
        get() = examId

    val title: String
        get() = ImagingExam.title(modality = modality, bodyPart = bodyPart, side = side)

    internal object Serializer : HandWrittenCodable<DocumentImagingLink>("DocumentImagingLink") {
        override fun init(c: KeyedDecodingContainer) = DocumentImagingLink(
            examId = c.decode<String>("examId"),
            modality = tryOrNull { c.decodeIfPresent<String>("modality") }?.let { ImagingModality.of(wire = it) } ?: ImagingModality.Other,
            bodyPart = ImagingExamWire.cleaned(tryOrNull { c.decodeIfPresent<String>("bodyPart") }),
            side = tryOrNull { c.decodeIfPresent<String>("side") }?.let { ImagingSide.entries.fromRawValue(it) },
            performedAt = c.decode<String>("performedAt"),
        )
    }

    companion object {
        /** Missing and null are both null. A broken row costs that row. */
        fun decodeList(c: KeyedDecodingContainer, forKey: String): List<DocumentImagingLink>? {
            if (!c.contains(forKey) || c.decodeNil(forKey)) return null
            return tryOrNull { c.decodeLossyArray<DocumentImagingLink>(forKey) }
        }
    }
}
