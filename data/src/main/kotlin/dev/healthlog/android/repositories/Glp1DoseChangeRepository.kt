package dev.healthlog.android.repositories

import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.Glp1DoseChangeDTO
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationMutationAck
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.WireDate
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/**
 * The steps of a GLP-1 dose on the server, and the site of a recorded one. A
 * new step has no row in the outbox: it is written on the phone first and waits
 * there without a mark until a create answers. Every load sends the unmarked
 * ones again under their own id, and the server answers a second time with what
 * it has. An actor in Swift, without state here.
 */
class Glp1DoseChangeRepository(
    private val api: APIClientProtocol,
    /** Null: no site can be written. */
    private val medications: MedicationsRepository? = null,
) {
    // MARK: - Titration steps

    /** A step the server has already is answered like a new one. One that was removed since is a 410, see [isGlp1DoseChangeDeleted]. */
    suspend fun create(medicationID: String, step: Glp1DoseChangeCreate): Glp1DoseChangeDTO =
        api.send(APIRequest.post<Glp1DoseChangeEnvelope, _>("/api/medications/$medicationID/glp1", Glp1DoseChangeCreateBody(step))).doseChange

    suspend fun update(medicationID: String, doseChangeID: String, patch: Glp1DoseChangePatch): Glp1DoseChangeDTO =
        api.send(APIRequest.patch<Glp1DoseChangeEnvelope, _>("/api/medications/$medicationID/glp1/dose-changes/$doseChangeID", patch)).doseChange

    /** One that is gone already counts as removed. */
    suspend fun delete(medicationID: String, doseChangeID: String) {
        try {
            api.send(APIRequest.delete<MedicationMutationAck>("/api/medications/$medicationID/glp1/dose-changes/$doseChangeID"))
        } catch (error: HLError.Server) {
            if (error.status != 404) throw error
        }
    }

    /** By the phone's own id. The server never takes that id again, whether it has the step or not, so it may be repeated. */
    suspend fun deleteByClientId(medicationID: String, clientId: String) = api.sendVoid(
        APIRequest<EmptyPayload>(
            method = HTTPMethod.delete, path = "/api/medications/$medicationID/glp1/dose-changes", query = listOf("clientId" to clientId),
        ),
    )

    // MARK: - Site of a recorded dose

    /**
     * Null takes it away. Waits in the outbox like every change of a dose, except for a site the medication does not allow.
     * [shown] is the dose as the page has it, see [SeenIntake]; iOS writes by the id alone.
     */
    suspend fun setInjectionSite(medicationID: String, intakeID: String, site: InjectionSite?, shown: SeenIntake): MedicationIntake {
        val medications = medications ?: throw HLError.ServerNotConfigured
        return medications.updateIntake(medicationId = medicationID, eventId = intakeID, patch = sitePatch(site), shown = shown)
    }

    companion object {
        /** A site this app cannot name is never written. */
        internal fun sitePatch(site: InjectionSite?): MedicationsRepository.IntakePatch {
            if (site == null) return MedicationsRepository.IntakePatch(injectionSite = MedicationsRepository.PatchField.Null)
            val raw = site.serverRawValue ?: throw HLError.Unknown("injection site without a server value")
            return MedicationsRepository.IntakePatch(injectionSite = MedicationsRepository.PatchField.Value(raw))
        }
    }
}

// MARK: - Wire shapes

object Glp1DoseChangeWire {
    const val deletedErrorCode = "glp1.doseChange.deleted"
    const val siteDisallowedErrorCode = "medications.intake.injection_site.disallowed"
}

@Serializable
data class Glp1DoseChangeCreate(
    val effectiveFrom: WireDate,
    val doseValue: Double,
    val doseUnit: String = "mg",
    val note: String? = null,
    /** The id of the step on the phone: 1 to 128 of `A-Z a-z 0-9 . _ : -`. */
    val clientId: String,
)

@Serializable
data class Glp1DoseChangeCreateBody(val doseChange: Glp1DoseChangeCreate)

/** Every field may be missing. Null clears the note. */
@Serializable(with = Glp1DoseChangePatch.Serializer::class)
data class Glp1DoseChangePatch(
    val effectiveFrom: Instant? = null,
    val doseValue: Double? = null,
    val doseUnit: String? = null,
    val note: MedicationsRepository.PatchField<String> = MedicationsRepository.PatchField.Absent,
) {
    internal object Serializer : HandWrittenCodable<Glp1DoseChangePatch>("Glp1DoseChangePatch") {
        override fun init(c: KeyedDecodingContainer): Glp1DoseChangePatch = throw SerializationException("Glp1DoseChangePatch is only written")

        override fun encode(value: Glp1DoseChangePatch, c: KeyedEncodingContainer) {
            value.effectiveFrom?.let { c.encodeDate(it, "effectiveFrom") }
            c.encodeIfPresent(value.doseValue, "doseValue")
            c.encodeIfPresent(value.doseUnit, "doseUnit")
            when (val note = value.note) {
                is MedicationsRepository.PatchField.Absent -> Unit
                is MedicationsRepository.PatchField.Null -> c.encodeNil("note")
                is MedicationsRepository.PatchField.Value -> c.encode(note.value, "note")
            }
        }
    }
}

@Serializable
data class Glp1DoseChangeEnvelope(val doseChange: Glp1DoseChangeDTO)

/** The step was removed on the server. The copy on the phone goes for good. */
val HLError.isGlp1DoseChangeDeleted: Boolean
    get() = this is HLError.Server && status == 410 && code == Glp1DoseChangeWire.deletedErrorCode

/** Final, and never tried again. */
val HLError.isInjectionSiteDisallowed: Boolean
    get() = this is HLError.Server && status == 422 && code == Glp1DoseChangeWire.siteDisallowedErrorCode

// omitted: encoder: hlJson writes every body
