package dev.healthlog.android.models

import dev.healthlog.android.models.documents.allowsGuardian
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.models.records.encode
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.isAtLeast
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

/** `GET /api/vaccinations`. A dose that cannot be read drops alone. */
@Serializable(with = VaccinationList.Serializer::class)
data class VaccinationList(
    val vaccinations: List<Vaccination> = emptyList(),
    /**
     * The boosters already planned. Null when the server sent null: the grant
     * does not reach the reminders. A server without the key reads as none planned.
     */
    val renewals: List<VaccinationRenewal>? = emptyList(),
) {
    internal object Serializer : HandWrittenCodable<VaccinationList>("VaccinationList") {
        override fun init(c: KeyedDecodingContainer) = VaccinationList(
            vaccinations = tryOrNull { c.decodeLossyArray<Vaccination>("vaccinations") } ?: emptyList(),
            renewals = when {
                !c.contains("renewals") -> emptyList()
                c.decodeNil("renewals") -> null
                else -> tryOrNull { c.decodeLossyArray<VaccinationRenewal>("renewals") }
            },
        )

        override fun encode(value: VaccinationList, c: KeyedEncodingContainer) {
            c.encode(value.vaccinations, "vaccinations")
            // Null stays apart from "none planned" in the cache.
            if (value.renewals == null) c.encodeNil("renewals") else c.encode(value.renewals, "renewals")
        }
    }
}

/** Where a dose was given. The wire carries it as text, and a word this app does not know is no site. */
enum class VaccinationSite(override val rawValue: String) : RawRepresentable {
    leftArm("LEFT_ARM"),
    rightArm("RIGHT_ARM"),
    leftThigh("LEFT_THIGH"),
    rightThigh("RIGHT_THIGH"),
    oral("ORAL"),
    nasal("NASAL"),
    other("OTHER"),
    ;

    val id: String
        get() = rawValue

    val label: String
        get() = localized(
            when (this) {
                leftArm -> "vaccinations.site.LEFT_ARM"
                rightArm -> "vaccinations.site.RIGHT_ARM"
                leftThigh -> "vaccinations.site.LEFT_THIGH"
                rightThigh -> "vaccinations.site.RIGHT_THIGH"
                oral -> "vaccinations.site.ORAL"
                nasal -> "vaccinations.site.NASAL"
                other -> "vaccinations.site.OTHER"
            },
        )
}

/** One dose. [occurredAt] names a day, never a time. */
@Serializable(with = Vaccination.Serializer::class)
data class Vaccination(
    val id: String,
    val occurredAt: String,
    /** A name of the catalogue, perhaps one this app does not know. */
    val antigenSlug: String? = null,
    /** In the words of the record, as they are. */
    val vaccineName: String? = null,
    val doseNumber: Int? = null,
    val seriesDoses: Int? = null,
    val lotNumber: String? = null,
    val site: VaccinationSite? = null,
    val catalogSlug: String? = null,
    val customVaccine: CustomVaccineRef? = null,
    val customVaccineId: String? = customVaccine?.id,
    val series: List<SeriesPosition> = emptyList(),
    val practitioner: Practitioner? = null,
    val note: String? = null,
    val lotExpiry: String? = null,
    /** The name the server gave the expiry. Null when its answer had none, so it does not know the field. */
    val lotExpiryKey: String? = if (lotExpiry == null) null else VaccinationLotExpiry.defaultKey,
) {
    /** Where the dose stands in the series of one antigen, as the server worked it out. */
    @Serializable(with = SeriesPositionSerializer::class)
    data class SeriesPosition(val antigen: String? = null, val position: Int, val total: Int? = null, val booster: Boolean = false)

    /** Who gave it, from the address book. */
    @Serializable(with = PractitionerSerializer::class)
    data class Practitioner(val id: String, val name: String?, val specialty: String? = null, val practice: String? = null) {
        val displayName: String?
            get() = listOfNotNull(name, practice).map { it.trimmingWhitespacesAndNewlines() }.firstOrNull { it.isNotEmpty() }
    }

    /** A vaccine the person named themselves. */
    @Serializable(with = CustomVaccineRefSerializer::class)
    data class CustomVaccineRef(
        val id: String,
        val name: String,
        /** The antigens it protects against, in the order of the catalogue. */
        val components: List<String> = emptyList(),
        val typicalSeriesDoses: Int? = null,
        val boosterIntervalMonths: Int? = null,
    )

    /** `YYYY-MM-DD`, null when the server sent something unreadable. */
    val dayKey: String?
        get() = CalendarDate.components(occurredAt)?.toString()

    /** Noon of the day in the zone of [calendar], for the picker. */
    fun localDay(calendar: Calendar = Calendar.current): Instant? = CalendarDate.localDay(occurredAt, calendar = calendar)

    internal object CustomVaccineRefSerializer : HandWrittenCodable<CustomVaccineRef>("Vaccination.CustomVaccineRef") {
        override fun init(c: KeyedDecodingContainer) = CustomVaccineRef(
            id = c.decode<String>("id"),
            name = c.decode<String>("name"),
            components = tryOrNull { c.decodeIfPresent<List<String>>("components") } ?: emptyList(),
            typicalSeriesDoses = tryOrNull { c.decodeIfPresent<Int>("typicalSeriesDoses") },
            boosterIntervalMonths = tryOrNull { c.decodeIfPresent<Int>("boosterIntervalMonths") },
        )

        override fun encode(value: CustomVaccineRef, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encode(value.name, "name")
            c.encode(value.components, "components")
            c.encodeIfPresent(value.typicalSeriesDoses, "typicalSeriesDoses")
            c.encodeIfPresent(value.boosterIntervalMonths, "boosterIntervalMonths")
        }
    }

    internal object SeriesPositionSerializer : HandWrittenCodable<SeriesPosition>("Vaccination.SeriesPosition") {
        override fun init(c: KeyedDecodingContainer) = SeriesPosition(
            antigen = tryOrNull { c.decodeIfPresent<String>("antigen") },
            position = c.decode<Int>("position"),
            total = tryOrNull { c.decodeIfPresent<Int>("total") },
            booster = tryOrNull { c.decodeIfPresent<Boolean>("booster") } ?: false,
        )

        override fun encode(value: SeriesPosition, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.antigen, "antigen")
            c.encode(value.position, "position")
            c.encodeIfPresent(value.total, "total")
            c.encode(value.booster, "booster")
        }
    }

    internal object PractitionerSerializer : HandWrittenCodable<Practitioner>("Vaccination.Practitioner") {
        override fun init(c: KeyedDecodingContainer) = Practitioner(
            id = c.decode<String>("id"),
            name = tryOrNull { c.decodeIfPresent<String>("name") },
            specialty = tryOrNull { c.decodeIfPresent<String>("specialty") },
            practice = tryOrNull { c.decodeIfPresent<String>("practice") },
        )

        override fun encode(value: Practitioner, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encodeIfPresent(value.name, "name")
            c.encodeIfPresent(value.specialty, "specialty")
            c.encodeIfPresent(value.practice, "practice")
        }
    }

    internal object Serializer : HandWrittenCodable<Vaccination>("Vaccination") {
        /** An empty text is none. */
        private fun KeyedDecodingContainer.text(name: String): String? =
            tryOrNull { decodeIfPresent<String>(name) }?.takeIf { it.trimmingWhitespacesAndNewlines().isNotEmpty() }

        private fun KeyedDecodingContainer.int(name: String): Int? = tryOrNull { decodeIfPresent<Int>(name) }

        override fun init(c: KeyedDecodingContainer): Vaccination {
            val customVaccine = tryOrNull { c.decodeIfPresent<CustomVaccineRef>("customVaccine") }
            // That the key is there, even as null, says that the server knows the field.
            val expiryKey = VaccinationLotExpiry.candidateKeys.firstOrNull { c.contains(it) }
            return Vaccination(
                id = c.decode<String>("id"),
                occurredAt = c.decode<String>("occurredAt"),
                antigenSlug = c.text("antigenSlug"),
                vaccineName = c.text("vaccineName"),
                doseNumber = c.int("doseNumber"),
                seriesDoses = c.int("seriesDoses"),
                lotNumber = c.text("lotNumber"),
                site = VaccinationSite.entries.fromRawValue(c.text("site")),
                catalogSlug = tryOrNull { c.nestedContainer("catalogEntry").decode<String>("slug") },
                customVaccine = customVaccine,
                customVaccineId = c.text("customVaccineId") ?: customVaccine?.id,
                series = tryOrNull { c.decodeLossyArray<SeriesPosition>("series") } ?: emptyList(),
                practitioner = tryOrNull { c.decodeIfPresent<Practitioner>("practitioner") },
                note = c.text("note"),
                lotExpiry = expiryKey?.let { c.text(it) },
                lotExpiryKey = expiryKey,
            )
        }

        override fun encode(value: Vaccination, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encode(value.occurredAt, "occurredAt")
            c.encodeIfPresent(value.antigenSlug, "antigenSlug")
            c.encodeIfPresent(value.vaccineName, "vaccineName")
            c.encodeIfPresent(value.doseNumber, "doseNumber")
            c.encodeIfPresent(value.seriesDoses, "seriesDoses")
            c.encodeIfPresent(value.lotNumber, "lotNumber")
            c.encodeIfPresent(value.site?.rawValue, "site")
            c.encodeIfPresent(value.catalogSlug?.let { mapOf("slug" to it) }, "catalogEntry")
            c.encodeIfPresent(value.customVaccine, "customVaccine")
            c.encodeIfPresent(value.customVaccineId, "customVaccineId")
            c.encode(value.series, "series")
            c.encodeIfPresent(value.practitioner, "practitioner")
            c.encodeIfPresent(value.note, "note")
            val key = value.lotExpiryKey ?: return
            if (value.lotExpiry == null) c.encodeNil(key) else c.encode(value.lotExpiry, key)
        }
    }
}

/** Until when the batch was good. A server from 1.51 on keeps it. */
object VaccinationLotExpiry {
    const val defaultKey = "lotExpiresOn"
    val candidateKeys: List<String> = listOf(defaultKey)
    const val minimumServerVersion = "1.51.0"

    /** The name to write it under, null while the server does not take it. */
    fun writeKey(observed: List<Vaccination>, serverVersion: String?): String? {
        observed.firstNotNullOfOrNull { it.lotExpiryKey }?.let { return it }
        // Doses without the key: this server has no such field.
        if (observed.isNotEmpty() || serverVersion == null) return null
        return defaultKey.takeIf { ServerVersionInfo(serverVersion).isAtLeast(minimumServerVersion) }
    }
}

/** `GET /api/vaccinations/custom` */
@Serializable(with = CustomVaccineList.Serializer::class)
data class CustomVaccineList(val vaccines: List<Vaccination.CustomVaccineRef>) {
    internal object Serializer : LenientListSerializer<Vaccination.CustomVaccineRef, CustomVaccineList>(
        "CustomVaccineList", Vaccination.CustomVaccineRef.serializer(), ::CustomVaccineList,
    )
}

/** What the server takes, so the form refuses what it would. */
object VaccinationLimit {
    const val vaccineName = 200
    const val lotNumber = 64
    const val note = 2000
    val doseNumber = 1..20
    val seriesDoses = 1..10
}

/** `POST /api/vaccinations`. */
@Serializable(with = VaccinationCreate.Serializer::class)
data class VaccinationCreate(
    val occurredAt: String,
    val antigenSlug: String? = null,
    val customVaccineId: String? = null,
    val vaccineName: String? = null,
    val doseNumber: Int? = null,
    val seriesDoses: Int? = null,
    val lotNumber: String? = null,
    val site: VaccinationSite? = null,
    val practitionerId: String? = null,
    val note: String? = null,
    /** Documents of the vault to file against the dose. */
    val documentIds: List<String>? = null,
    /** The name the server showed, and the day. */
    val lotExpiry: Pair<String, String>? = null,
) {
    internal object Serializer : HandWrittenCodable<VaccinationCreate>("VaccinationCreate") {
        override fun init(c: KeyedDecodingContainer): VaccinationCreate = error("only sent")

        override fun encode(value: VaccinationCreate, c: KeyedEncodingContainer) {
            c.encode(value.occurredAt, "occurredAt")
            c.encodeIfPresent(value.antigenSlug, "antigenSlug")
            c.encodeIfPresent(value.customVaccineId, "customVaccineId")
            c.encodeIfPresent(value.vaccineName, "vaccineName")
            c.encodeIfPresent(value.doseNumber, "doseNumber")
            c.encodeIfPresent(value.seriesDoses, "seriesDoses")
            c.encodeIfPresent(value.lotNumber, "lotNumber")
            c.encodeIfPresent(value.site?.rawValue, "site")
            c.encodeIfPresent(value.practitionerId, "practitionerId")
            c.encodeIfPresent(value.note, "note")
            c.encodeIfPresent(value.documentIds, "documentIds")
            value.lotExpiry?.let { (key, day) -> c.encode(day, key) }
        }
    }
}

/** `PATCH /api/vaccinations/{id}`: only what changed, null clears. */
@Serializable(with = VaccinationPatch.Serializer::class)
data class VaccinationPatch(
    val occurredAt: RecordPatchField<String> = RecordPatchField.Unchanged,
    val antigenSlug: RecordPatchField<String> = RecordPatchField.Unchanged,
    val customVaccineId: RecordPatchField<String> = RecordPatchField.Unchanged,
    val vaccineName: RecordPatchField<String> = RecordPatchField.Unchanged,
    val doseNumber: RecordPatchField<Int> = RecordPatchField.Unchanged,
    val seriesDoses: RecordPatchField<Int> = RecordPatchField.Unchanged,
    val lotNumber: RecordPatchField<String> = RecordPatchField.Unchanged,
    val site: RecordPatchField<String> = RecordPatchField.Unchanged,
    val practitionerId: RecordPatchField<String> = RecordPatchField.Unchanged,
    val note: RecordPatchField<String> = RecordPatchField.Unchanged,
    /** The whole new list of filed documents; null leaves the links alone. */
    val documentIds: List<String>? = null,
    val lotExpiryKey: String? = null,
    val lotExpiry: RecordPatchField<String> = RecordPatchField.Unchanged,
) {
    val isEmpty: Boolean
        get() = this == VaccinationPatch()

    companion object {
        fun <V : Any> field(new: V?, old: V?): RecordPatchField<V> = when {
            new == old -> RecordPatchField.Unchanged
            new == null -> RecordPatchField.Clear
            else -> RecordPatchField.Set(new)
        }
    }

    internal object Serializer : HandWrittenCodable<VaccinationPatch>("VaccinationPatch") {
        override fun init(c: KeyedDecodingContainer): VaccinationPatch = error("only sent")

        override fun encode(value: VaccinationPatch, c: KeyedEncodingContainer) {
            value.occurredAt.encode(into = c, forKey = "occurredAt")
            value.antigenSlug.encode(into = c, forKey = "antigenSlug")
            value.customVaccineId.encode(into = c, forKey = "customVaccineId")
            value.vaccineName.encode(into = c, forKey = "vaccineName")
            value.doseNumber.encode(into = c, forKey = "doseNumber")
            value.seriesDoses.encode(into = c, forKey = "seriesDoses")
            value.lotNumber.encode(into = c, forKey = "lotNumber")
            value.site.encode(into = c, forKey = "site")
            value.practitionerId.encode(into = c, forKey = "practitionerId")
            value.note.encode(into = c, forKey = "note")
            c.encodeIfPresent(value.documentIds, "documentIds")
            value.lotExpiryKey?.let { value.lotExpiry.encode(into = c, forKey = it) }
        }
    }
}

/** What someone may do in the record of another person. The doses go with the profile. */
data class VaccinationPermissions(
    val canAdd: Boolean,
    val canManage: Boolean,
    /** The vault can be listed to pick a file. */
    val canPickDocuments: Boolean = true,
    /** A file can be uploaded into the vault. */
    val canUploadDocuments: Boolean = true,
    /** A booster is a reminder of the measurements; the server refuses it for a grant that does not reach them. */
    val canPlanBooster: Boolean = true,
) {
    companion object {
        val owner = VaccinationPermissions(canAdd = true, canManage = true)

        fun of(active: AccountAccessEntry?): VaccinationPermissions {
            if (active == null) return owner
            val writes = active.allows(section = AccountAccessSection.profile, write = true)
            return VaccinationPermissions(
                canAdd = writes,
                canManage = writes && active.level == AccountAccessLevel.manage,
                canPickDocuments = active.allows(section = AccountAccessSection.documents, write = false),
                canUploadDocuments = active.allowsGuardian(section = AccountAccessSection.documents),
                canPlanBooster = writes && active.allows(section = AccountAccessSection.measurements, write = false),
            )
        }
    }
}
// omitted: intValue, stringValue: a key made at run time is a String here
