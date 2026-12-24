package dev.healthlog.android.models.imaging

import dev.healthlog.android.models.AccountAccessEntry
import dev.healthlog.android.models.AccountAccessLevel
import dev.healthlog.android.models.AccountAccessSection
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.UnknownServerEnumLog
import dev.healthlog.android.models.documents.allowsGuardian
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.models.records.encode
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.DateOnlyInput
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.util.Locale
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable

/**
 * The kind of an exam. A word this app does not know is kept as it came: the
 * row reads "Other imaging", and a change of something else never sends it
 * back as something it was not.
 */
sealed interface ImagingModality {
    data object Mri : ImagingModality
    data object Ct : ImagingModality
    data object XRay : ImagingModality
    data object Ultrasound : ImagingModality
    data object Mammography : ImagingModality
    data object Other : ImagingModality
    data class Unrecognized(val raw: String) : ImagingModality

    val wire: String
        get() = when (this) {
            is Mri -> "MRI"
            is Ct -> "CT"
            is XRay -> "X_RAY"
            is Ultrasound -> "ULTRASOUND"
            is Mammography -> "MAMMOGRAPHY"
            is Other -> "OTHER"
            is Unrecognized -> raw
        }

    val id: String
        get() = wire

    val label: String
        get() = when (this) {
            is Mri -> localized("imaging.modality.MRI")
            is Ct -> localized("imaging.modality.CT")
            is XRay -> localized("imaging.modality.X_RAY")
            is Ultrasound -> localized("imaging.modality.ULTRASOUND")
            is Mammography -> localized("imaging.modality.MAMMOGRAPHY")
            is Other, is Unrecognized -> localized("imaging.modality.OTHER")
        }

    companion object {
        /** What a new exam can be, in the order of the server. */
        val known: List<ImagingModality>
            get() = listOf(Mri, Ct, XRay, Ultrasound, Mammography, Other)

        fun of(wire: String): ImagingModality = known.firstOrNull { it.wire == wire } ?: Unrecognized(wire).also {
            UnknownServerEnumLog.noteFirstSighting(
                of = wire, vocabulary = "ImagingModality", consequence = "shown as other imaging, kept on edit",
            )
        }
    }
}

enum class ImagingSide(override val rawValue: String) : RawRepresentable {
    left("LEFT"),
    right("RIGHT"),
    both("BOTH"),
    ;

    val id: String
        get() = rawValue

    /** In lower case, it follows the part of the body. */
    val label: String
        get() = when (this) {
            left -> localized("imaging.side.LEFT")
            right -> localized("imaging.side.RIGHT")
            both -> localized("imaging.side.BOTH")
        }
}

/** A document filed with an exam. Without the right to see documents only its id comes. */
@Serializable(with = ImagingExamDocument.Serializer::class)
data class ImagingExamDocument(
    val id: String,
    val label: String? = null,
    val date: String? = null,
    val mimeType: String? = null,
    val redacted: Boolean = false,
) {
    val isVisible: Boolean
        get() = !redacted && label != null

    internal object Serializer : HandWrittenCodable<ImagingExamDocument>("ImagingExamDocument") {
        override fun init(c: KeyedDecodingContainer): ImagingExamDocument {
            val label = tryOrNull { c.decodeIfPresent<String>("label") }
            return ImagingExamDocument(
                id = c.decode<String>("id"),
                label = label,
                date = tryOrNull { c.decodeIfPresent<String>("date") },
                mimeType = tryOrNull { c.decodeIfPresent<String>("mimeType") },
                redacted = tryOrNull { c.decodeIfPresent<Boolean>("redacted") } ?: (label == null),
            )
        }
    }
}

/** One exam. [performedAt] is its day at midnight UTC and is read as a day, never in a zone. */
@Serializable(with = ImagingExam.Serializer::class)
data class ImagingExam(
    val id: String,
    val modality: ImagingModality,
    val performedAt: String,
    val side: ImagingSide? = null,
    val bodyPart: String? = null,
    val facility: String? = null,
    val requestingDoctor: String? = null,
    val conclusion: String? = null,
    val documents: List<ImagingExamDocument> = emptyList(),
    val createdAt: String? = null,
    val updatedAt: String? = null,
) {
    /** `YYYY-MM-DD`, null when it cannot be read. */
    val dayKey: String?
        get() = CalendarDate.components(performedAt)
            ?.let { String.format(Locale.ROOT, "%04d-%02d-%02d", it.year, it.monthValue, it.dayOfMonth) }

    /** Noon of that day, for a picker. */
    fun localDay(calendar: Calendar = Calendar.current): Instant? = CalendarDate.localDay(performedAt, calendar)

    /** "MRI, knee left" */
    val title: String
        get() = title(modality = modality, bodyPart = bodyPart, side = side)

    internal object Serializer : HandWrittenCodable<ImagingExam>("ImagingExam") {
        override fun init(c: KeyedDecodingContainer) = ImagingExam(
            id = c.decode<String>("id"),
            modality = ImagingModality.of(wire = c.decode<String>("modality")),
            performedAt = c.decode<String>("performedAt"),
            side = tryOrNull { c.decodeIfPresent<String>("side") }?.let { ImagingSide.entries.fromRawValue(it) },
            bodyPart = text(c, "bodyPart"),
            facility = text(c, "facility"),
            requestingDoctor = text(c, "requestingDoctor"),
            conclusion = text(c, "conclusion"),
            documents = tryOrNull { c.decodeLossyArray<ImagingExamDocument>("documents") }.orEmpty(),
            createdAt = tryOrNull { c.decodeIfPresent<String>("createdAt") },
            updatedAt = tryOrNull { c.decodeIfPresent<String>("updatedAt") },
        )

        private fun text(c: KeyedDecodingContainer, key: String): String? = ImagingExamWire.cleaned(tryOrNull { c.decodeIfPresent<String>(key) })
    }

    companion object {
        fun title(modality: ImagingModality, bodyPart: String?, side: ImagingSide?): String {
            val place = listOfNotNull(bodyPart, side?.label).joinToString(" ")
            return if (place.isEmpty()) modality.label else "${modality.label}, $place"
        }
    }
}

/** `GET /api/imaging`. A broken row costs that row. */
@Serializable(with = ImagingExamList.Serializer::class)
data class ImagingExamList(val exams: List<ImagingExam>) {
    internal object Serializer : HandWrittenCodable<ImagingExamList>("ImagingExamList") {
        override fun init(c: KeyedDecodingContainer) = ImagingExamList(exams = tryOrNull { c.decodeLossyArray<ImagingExam>("exams") }.orEmpty())
    }
}

/** What the server takes. The form refuses more. */
object ImagingTextLimit {
    const val bodyPart = 80
    const val facility = 120
    const val requestingDoctor = 120
    const val conclusion = 2000
    const val documents = 100
}

/** `POST /api/imaging`. Empty texts are left out. */
@Serializable
data class ImagingExamCreate(
    val modality: String,
    val performedAt: String,
    val side: String?,
    val bodyPart: String?,
    val facility: String?,
    val requestingDoctor: String?,
    val conclusion: String?,
    val documentIds: List<String>,
) {
    constructor(
        modality: ImagingModality,
        day: String,
        side: ImagingSide?,
        bodyPart: String?,
        facility: String?,
        requestingDoctor: String?,
        conclusion: String?,
        documentIds: List<String>,
        dateOnly: Boolean = DateOnlyInput.isOpen(),
    ) : this(
        modality = modality.wire,
        performedAt = ImagingExamWire.performedAt(forDay = day, dateOnly = dateOnly),
        side = side?.rawValue,
        bodyPart = ImagingExamWire.cleaned(bodyPart),
        facility = ImagingExamWire.cleaned(facility),
        requestingDoctor = ImagingExamWire.cleaned(requestingDoctor),
        conclusion = ImagingExamWire.cleaned(conclusion),
        documentIds = documentIds,
    )
}

/** `PATCH /api/imaging/{id}`: only what changed. An emptied text is cleared; [documentIds] is the whole list. */
@Serializable(with = ImagingExamPatch.Serializer::class)
data class ImagingExamPatch(
    val modality: RecordPatchField<String> = RecordPatchField.Unchanged,
    val performedAt: RecordPatchField<String> = RecordPatchField.Unchanged,
    val side: RecordPatchField<String> = RecordPatchField.Unchanged,
    val bodyPart: RecordPatchField<String> = RecordPatchField.Unchanged,
    val facility: RecordPatchField<String> = RecordPatchField.Unchanged,
    val requestingDoctor: RecordPatchField<String> = RecordPatchField.Unchanged,
    val conclusion: RecordPatchField<String> = RecordPatchField.Unchanged,
    val documentIds: List<String>? = null,
) {
    /** From [from] to what the form holds. */
    constructor(
        from: ImagingExam,
        modality: ImagingModality,
        day: String,
        side: ImagingSide?,
        bodyPart: String?,
        facility: String?,
        requestingDoctor: String?,
        conclusion: String?,
        documentIds: List<String>,
        dateOnly: Boolean = DateOnlyInput.isOpen(),
    ) : this(
        modality = if (modality != from.modality) RecordPatchField.Set(modality.wire) else RecordPatchField.Unchanged,
        performedAt = if (day != from.dayKey) {
            RecordPatchField.Set(ImagingExamWire.performedAt(forDay = day, dateOnly = dateOnly))
        } else {
            RecordPatchField.Unchanged
        },
        side = field(new = side?.rawValue, old = from.side?.rawValue),
        bodyPart = field(new = ImagingExamWire.cleaned(bodyPart), old = from.bodyPart),
        facility = field(new = ImagingExamWire.cleaned(facility), old = from.facility),
        requestingDoctor = field(new = ImagingExamWire.cleaned(requestingDoctor), old = from.requestingDoctor),
        conclusion = field(new = ImagingExamWire.cleaned(conclusion), old = from.conclusion),
        documentIds = documentIds.takeIf { ids -> ids != from.documents.map { it.id } },
    )

    val isEmpty: Boolean
        get() = this == ImagingExamPatch()

    internal object Serializer : HandWrittenCodable<ImagingExamPatch>("ImagingExamPatch") {
        override fun init(c: KeyedDecodingContainer): ImagingExamPatch = throw SerializationException("ImagingExamPatch is only written")

        override fun encode(value: ImagingExamPatch, c: KeyedEncodingContainer) {
            value.modality.encode(into = c, forKey = "modality")
            value.performedAt.encode(into = c, forKey = "performedAt")
            value.side.encode(into = c, forKey = "side")
            value.bodyPart.encode(into = c, forKey = "bodyPart")
            value.facility.encode(into = c, forKey = "facility")
            value.requestingDoctor.encode(into = c, forKey = "requestingDoctor")
            value.conclusion.encode(into = c, forKey = "conclusion")
            c.encodeIfPresent(value.documentIds, "documentIds")
        }
    }

    companion object {
        private fun field(new: String?, old: String?): RecordPatchField<String> = when (new) {
            old -> RecordPatchField.Unchanged
            null -> RecordPatchField.Clear
            else -> RecordPatchField.Set(new)
        }
    }
}

object ImagingExamWire {
    fun instant(forDay: String): String = "${forDay}T00:00:00.000Z"

    /** A server that takes plain days reads it in the zone of the owner. An older one gets midnight UTC. */
    fun performedAt(forDay: String, dateOnly: Boolean): String = if (dateOnly) forDay else instant(forDay)

    /** Trimmed, and null when nothing is left. */
    fun cleaned(text: String?): String? = text?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }
}

/** On unless it was switched off, and only where the server has it. Switched off, the page goes and the data stays. */
object ImagingModule {
    val wireKey: String
        get() = ModuleKey.imaging.wireKey

    /** The exams among the parts of a doctor report. */
    const val reportLeaf = "IMAGING_EXAMS"

    fun isAvailable(modules: Map<String, Boolean>?, featureKeys: String?): Boolean =
        ServerFeatureKeys.isOpen(ServerFeatureKey.recordsImaging, stored = featureKeys) && modules?.get(wireKey) != false
}

/** In the record of someone else: a new exam with the right to write, a change or a deletion with the right to manage. */
data class ImagingPermissions(
    val canAdd: Boolean,
    val canManage: Boolean,
    /** The vault can be listed. */
    val canPickDocuments: Boolean = true,
    val canUploadDocuments: Boolean = true,
) {
    companion object {
        val owner = ImagingPermissions(canAdd = true, canManage = true)

        /** [active] is null in one's own record. */
        fun of(active: AccountAccessEntry?): ImagingPermissions {
            if (active == null) return owner
            val writes = active.allows(section = AccountAccessSection.labs, write = true)
            return ImagingPermissions(
                canAdd = writes,
                canManage = active.level == AccountAccessLevel.manage && writes,
                canPickDocuments = active.allows(section = AccountAccessSection.documents, write = false),
                canUploadDocuments = active.allowsGuardian(section = AccountAccessSection.documents),
            )
        }
    }
}

object ImagingRoutePaths {
    const val collection = "/api/imaging"

    fun isImaging(path: String): Boolean = path == collection || path.startsWith("$collection/")

    /** Reached with the right to the section alone. Everything else takes the right to manage. */
    fun isSectionLevel(path: String, method: HTTPMethod): Boolean =
        method == HTTPMethod.get || (method == HTTPMethod.post && path == collection)
}

/** Parts of a doctor report that belong to an area. With the area off they are not offered. */
object ReportLeafModule {
    fun isShown(leaf: String, modules: Map<String, Boolean>?): Boolean =
        leaf != ImagingModule.reportLeaf || modules?.get(ImagingModule.wireKey) != false
}

// omitted: ImagingLossy: `decodeLossyArray` skips what it cannot read
