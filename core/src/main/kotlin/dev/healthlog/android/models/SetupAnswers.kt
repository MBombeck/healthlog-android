package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/**
 * The answers of the person setup, as `GET /api/auth/me` publishes them under
 * `onboarding` and as `PATCH /api/onboarding/answers` answers them. Read only for
 * the answers a later screen builds on; where the flow stands is `GET /api/setup`.
 */
@Serializable(with = SetupLedger.Serializer::class)
data class SetupLedger(val needs: Needs = Needs()) {
    @Serializable(with = Needs.Serializer::class)
    data class Needs(val recordTarget: String? = null, val areas: List<String> = emptyList(), val units: Units = Units()) {
        internal object Serializer : HandWrittenCodable<Needs>("SetupLedger.Needs") {
            override fun init(c: KeyedDecodingContainer) = Needs(
                recordTarget = tryOrNull { c.decodeIfPresent<String>("recordTarget") },
                areas = tryOrNull { c.decodeLossyArray<String>("areas") } ?: emptyList(),
                units = tryOrNull { c.decodeIfPresent<Units>("units") } ?: Units(),
            )
        }
    }

    @Serializable
    data class Units(val glucoseUnit: String? = null, val unitPreference: String? = null)

    internal object Serializer : HandWrittenCodable<SetupLedger>("SetupLedger") {
        override fun init(c: KeyedDecodingContainer) = SetupLedger(needs = tryOrNull { c.decodeIfPresent<Needs>("needs") } ?: Needs())
    }
}

/** `onboarding` of `GET /api/auth/me`. Absent on a server before 1.39. */
@Serializable(with = AuthMeSetupLedger.Serializer::class)
data class AuthMeSetupLedger(val onboarding: SetupLedger?) {
    internal object Serializer : HandWrittenCodable<AuthMeSetupLedger>("AuthMeSetupLedger") {
        override fun init(c: KeyedDecodingContainer) = AuthMeSetupLedger(onboarding = tryOrNull { c.decodeIfPresent<SetupLedger>("onboarding") })
    }
}

/** The answer of `PATCH /api/onboarding/answers`. */
@Serializable
data class SetupLedgerEnvelope(val onboarding: SetupLedger)

/**
 * One body of `PATCH /api/onboarding/answers`: a step with its answer, or a step
 * passed on purpose. The server's schema is strict, so each case writes exactly
 * the fields its step takes. The server confirms the flow itself once the last
 * owed step is answered, and a repeated `sources` adds to the stored list.
 */
@Serializable(with = SetupAnswer.Serializer::class)
sealed interface SetupAnswer {
    data class Who(val recordTarget: String) : SetupAnswer
    data class Areas(val areas: List<String>) : SetupAnswer
    data class Units(val unitPreference: String, val glucoseUnit: String?, val timezone: String?) : SetupAnswer
    data class Sources(val sources: List<String>) : SetupAnswer
    data object Reminders : SetupAnswer
    data object Ai : SetupAnswer

    /** The `profile` screen: confirms the flow. The managed profile is created later; [managedRecordId] names one that already exists. */
    data class Confirm(val managedRecordId: String?) : SetupAnswer
    data class Skipped(override val step: String) : SetupAnswer

    /** The ledger step this body writes. */
    val step: String
        get() = when (this) {
            is Who -> "who"
            is Areas -> "areas"
            is Units -> "units"
            is Sources -> "sources"
            Reminders -> "reminders"
            Ai -> "ai"
            is Confirm -> "confirm"
            is Skipped -> step
        }

    object Serializer : HandWrittenCodable<SetupAnswer>("SetupAnswer") {
        override fun init(c: KeyedDecodingContainer): SetupAnswer = throw SerializationException("SetupAnswer is only written")

        override fun encode(value: SetupAnswer, c: KeyedEncodingContainer) {
            c.encode(value.step, "step")
            when (value) {
                is Who -> c.encode(value.recordTarget, "recordTarget")
                is Areas -> c.encode(value.areas, "areas")
                is Units -> c.encode(UnitsBody(value.unitPreference, value.glucoseUnit, value.timezone), "units")
                is Sources -> c.encode(value.sources, "sources")
                is Confirm -> c.encodeIfPresent(value.managedRecordId, "managedRecordId")
                Reminders, Ai -> Unit
                is Skipped -> c.encode("skipped", "status")
            }
        }
    }
}

@Serializable
private data class UnitsBody(val unitPreference: String, val glucoseUnit: String?, val timezone: String?)
