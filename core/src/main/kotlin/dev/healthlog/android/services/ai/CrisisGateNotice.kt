package dev.healthlog.android.services.ai

import dev.healthlog.android.models.mentalhealth.CrisisResource
import dev.healthlog.android.models.mentalhealth.CrisisResourceFallback
import dev.healthlog.android.util.localized
import java.util.Locale

/** What stands in place of an answer after [CrisisGate]. The numbers go by the region of the phone and not by its language. */
data class CrisisGateNotice(
    val kind: CrisisGate.Kind,
    val emergencyNumber: String,
    /** None for an emergency. */
    val crisisResources: List<CrisisResource>,
) {
    val title: String
        get() = when (kind) {
            CrisisGate.Kind.emergency -> localized("coach.crisis.emergency.title")
            CrisisGate.Kind.suicidality -> localized("coach.crisis.suicidality.title")
        }

    val body: String
        get() = when (kind) {
            CrisisGate.Kind.emergency -> localized("coach.crisis.emergency.body", emergencyNumber)
            CrisisGate.Kind.suicidality -> localized("coach.crisis.suicidality.body", emergencyNumber)
        }

    /** All of it as one text, for a place without the card. */
    val plainText: String
        get() = (listOf(title, body, localized("coach.crisis.call", emergencyNumber)) + crisisResources.map { it.contacts.joinToString(", ") })
            .joinToString("\n")

    companion object {
        /** Where it is not 112. */
        val emergencyNumbers: Map<String, String> = mapOf(
            "us" to "911", "ca" to "911", "mx" to "911", "pr" to "911",
            "gb" to "999",
            "au" to "000",
            "nz" to "111",
            "kr" to "119", "jp" to "119", "tw" to "119",
            "br" to "192",
            "cn" to "120",
            "hk" to "999", "mo" to "999",
        )

        fun make(kind: CrisisGate.Kind, region: String? = Locale.getDefault().country): CrisisGateNotice {
            val code = region.orEmpty().lowercase(Locale.ROOT)
            val resources = when (kind) {
                CrisisGate.Kind.emergency -> emptyList()
                CrisisGate.Kind.suicidality -> CrisisResourceFallback.byRegion[code]?.resources
                    ?: listOf(CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com")))
            }
            return CrisisGateNotice(kind = kind, emergencyNumber = emergencyNumber(forRegion = code), crisisResources = resources)
        }

        /** Beside an answer that [MDRSafetyFilter] held back: "call 911 and take two tablets" is refused as a whole, and the call must not get lost. Null when it named no emergency. */
        fun forWithheldAnswer(answer: String, region: String? = Locale.getDefault().country): CrisisGateNotice? {
            val kind = CrisisGate.evaluate(answer)?.kind ?: CrisisGate.Kind.emergency.takeIf { MDRSafetyFilter.namesEmergency(answer) }
            return kind?.let { make(it, region) }
        }

        fun emergencyNumber(forRegion: String): String = emergencyNumbers[forRegion] ?: "112"

        /** "0800 111 0 111" becomes `tel:08001110111`. */
        fun telURL(number: String): String? = number.filter { it.isDigit() }.ifEmpty { null }?.let { "tel:$it" }
    }
}
