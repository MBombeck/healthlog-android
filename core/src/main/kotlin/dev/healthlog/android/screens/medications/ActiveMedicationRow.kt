package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationRecurrenceEngine
import dev.healthlog.android.models.MedicationWindowStatus
import dev.healthlog.android.models.allowsManualDoseLogging
import dev.healthlog.android.models.countsAsActive
import dev.healthlog.android.models.courseHasEnded
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId

/** The rules of a medication card. What it draws stands in the feature module, under the same name. */
object MedicationCard {
    /**
     * The pill only where it tells something: a category such as "Vitamin" or
     * one of the person's own. No category and "Other" say nothing.
     */
    fun categoryPillLabel(category: String?, label: String?): String? {
        val raw = category?.trim()
        if (raw.isNullOrEmpty() || raw == "OTHER") return null
        return localizedCategory(raw, label)
    }

    /** In the zone the line of the next dose is in, so the two never contradict each other on a journey. */
    fun resolveWindowStatus(medication: Medication, timeZone: ZoneId, now: Instant): MedicationWindowStatus? =
        MedicationWindowStatus.reduce(medication, now = now, timeZone = timeZone)
            ?: MedicationWindowStatus.serverOverdueFallback(medication, now)

    /**
     * The next dose after [now] over every row of the plan. Null as needed and
     * after the end; the card then shows the times of the plan.
     */
    fun computeNextDose(medication: Medication, timeZone: ZoneId, now: Instant): Instant? {
        // The server calls a dose open past its time: that one, not the next.
        val due = medication.nextDueAt
        if (medication.hasOpenOverdueDose && due != null && due <= now) return due
        val context = MedicationRecurrenceEngine.Context(medication, timeZone, now)
        val soonest = medication.schedule.entries
            .mapNotNull { MedicationRecurrenceEngine.nextOccurrence(after = now, entry = it, context = context)?.at }
            .minOrNull()
        // Nothing projected: the server's own instant, if it lies ahead.
        return soonest ?: due?.takeIf { it > now }
    }

    /** Only a dose with a time can be skipped. */
    fun offersSkip(medication: Medication): Boolean = !medication.asNeeded

    private val categoryStringKeys = mapOf(
        "BLOOD_PRESSURE" to "medications.categoryBloodPressure",
        "VITAMIN" to "medications.categoryVitamin",
        "SUPPLEMENT" to "medications.categorySupplement",
        "PAIN_RELIEF" to "medications.categoryPainRelief",
        "ALLERGY" to "medications.categoryAllergy",
        "DIGESTIVE" to "medications.categoryDigestive",
        "THYROID" to "medications.categoryThyroid",
        "HORMONE" to "medications.categoryHormone",
        "SKIN" to "medications.categorySkin",
        "SLEEP_AID" to "medications.categorySleepAid",
        "DIABETES" to "medications.categoryDiabetes",
        "ANTIBIOTIC" to "medications.categoryAntibiotic",
        "MENTAL_HEALTH" to "medications.categoryMentalHealth",
        "OTHER" to "medications.categoryOther",
    )

    /** A category of the person's own ("custom:…") reads as the label the server sends, never as its key. */
    fun localizedCategory(raw: String, label: String?): String {
        val own = label?.trim()
        if (!own.isNullOrEmpty()) return own
        if (raw.startsWith("custom:")) return localized("medications.categoryCustom")
        return localizedCategory(raw)
    }

    fun localizedCategory(raw: String): String {
        val key = categoryStringKeys[raw]
        if (key != null) return localized(key)
        // A category of a newer server: its token, readable.
        return raw.replace('_', ' ').split(' ').joinToString(" ") { word -> word.lowercase().replaceFirstChar { it.titlecase() } }
    }
}

/** The state of a medication as a badge. */
enum class ActiveMedicationDisplayState {
    aktiv,
    pausiert,
    beendet,
    ;

    /** An active one needs no badge. */
    val badgeTitle: String?
        get() = when (this) {
            aktiv -> null
            pausiert -> localized("medications.row.state.paused")
            beendet -> localized("medications.row.state.ended")
        }

    companion object {
        /** An ended course reads "Ended" whatever the switch says; only one that has not ended can be paused. */
        fun from(medication: Medication): ActiveMedicationDisplayState = when {
            medication.courseHasEnded -> beendet
            medication.active -> aktiv
            else -> pausiert
        }
    }
}

/**
 * What a card offers beside its two buttons. The deviating dose does not join
 * the menu: it belongs on the long press of the button.
 */
data class MedicationCardActions(
    /** Null where a dose is not entered by hand. */
    val deviatingDose: DeviatingDose?,
    val contextMenu: List<ContextMenuItem>,
) {
    enum class ContextMenuItem { history, edit, hide, archive }

    /** Opens the intake form on this medication. */
    data class DeviatingDose(val medicationID: String, val takenAt: Instant)

    companion object {
        fun resolve(medication: Medication, now: Instant): MedicationCardActions {
            // An archived one has no button to press, and the doses of a mirrored one come from the health store alone.
            val canLogByHand = medication.countsAsActive && medication.allowsManualDoseLogging
            return MedicationCardActions(
                deviatingDose = if (canLogByHand) DeviatingDose(medication.id, now) else null,
                contextMenu = ContextMenuItem.entries,
            )
        }
    }
}
