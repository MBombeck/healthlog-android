package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.localized

/** What the card of today can hold, in the order and the words of the server. */
enum class HeroItemKind(override val rawValue: String) : RawRepresentable {
    coachCheckin("coach_checkin"),
    doseWindow("dose_window"),
    preventiveCare("preventive_care"),
    syncIssue("sync_issue"),
    milestone("milestone"),
    ecgNewRecording("ecg_new_recording"),
    tensionWindow("tension_window"),
    sameTimeBaseline("same_time_baseline"),

    /** An appointment today or tomorrow. */
    upcomingVisit("upcoming_visit"),

    /** Offers something the person has not used yet. Only the card with questions knows it. */
    featureOffer("feature_offer"),

    /** Asks how last night was. Only the card with questions knows it. */
    sleepRating("sleep_rating"),
    ;

    val label: String
        get() = when (this) {
            coachCheckin -> localized("Coach check-ins")
            doseWindow -> localized("Medication doses")
            preventiveCare -> localized("Preventive care")
            syncIssue -> localized("Sync issues")
            milestone -> localized("Milestones")
            ecgNewRecording -> localized("New ECG recordings")
            tensionWindow -> localized("Tension windows")
            sameTimeBaseline -> localized("Same-time activity")
            upcomingVisit -> localized("settings.dashboard.asks.kind.visits")
            featureOffer -> localized("settings.dashboard.asks.kind.featureOffer")
            sleepRating -> localized("settings.dashboard.asks.kind.sleepRating")
        }

    companion object {
        val askOnlyKinds: List<HeroItemKind> = listOf(featureOffer, sleepRating)

        /** The kinds the picker of "Worth a look" shows. */
        val railKinds: List<HeroItemKind> = entries.filter { it != upcomingVisit && it !in askOnlyKinds }

        /** All of them is the longest list the server takes. */
        val maxSelected = entries.size

        /** Names the kinds this app knows, so the server keeps its hands off the others. */
        const val declaredHeader = "X-HealthLog-Hero-Item-Kinds"

        /** The rating of the night is named only where the server has it. */
        fun declaredHeaderValue(featureKeys: String?): String {
            val rates = ServerFeatureKeys.isOpen(ServerFeatureKey.sleepNightRating, stored = featureKeys)
            return entries.filter { it != sleepRating || rates }.joinToString(",") { it.rawValue }
        }
    }
}
