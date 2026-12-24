package dev.healthlog.android.models.cycle

/** Whether the cycle is offered at all, where the server does not say so itself. */
object CycleGateResolver {
    /** The sex in the health data of the phone. */
    enum class BiologicalSexSignal { unknown, notSet, female, male, other }

    data class Input(
        val profileGender: String?,
        /** Always [BiologicalSexSignal.unknown] here: Health Connect keeps no such thing. */
        val biologicalSex: BiologicalSexSignal = BiologicalSexSignal.unknown,
        /** Switched on in the settings. Wins over everything. */
        val explicitOptIn: Boolean = false,
    )

    fun genderEnablesCycle(profileGender: String?): Boolean = profileGender?.lowercase() == "female"

    fun isAvailable(input: Input): Boolean =
        input.explicitOptIn || genderEnablesCycle(input.profileGender) || input.biologicalSex == BiologicalSexSignal.female
}
