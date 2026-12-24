package dev.healthlog.android.stores

import dev.healthlog.android.models.ModuleAccessState
import dev.healthlog.android.models.ModuleKey

/** What stands in the place of an area that is off. */
sealed interface ModuleOptInPresentation {
    /** The person switched it off and can switch it on again. */
    data object OfferOptIn : ModuleOptInPresentation

    /** Somebody else did. The reason, and no switch that the server would refuse. */
    data class Explain(val reason: String) : ModuleOptInPresentation

    companion object {
        fun resolve(state: ModuleAccessState?): ModuleOptInPresentation {
            if (state == null || state.offersSwitch) return OfferOptIn
            return state.offReason?.let(::Explain) ?: OfferOptIn
        }
    }
}

fun ModuleGate.optInPresentation(key: ModuleKey): ModuleOptInPresentation = ModuleOptInPresentation.resolve(state = reconciledAccessState(key))
