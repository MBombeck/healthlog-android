package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.splitOmittingEmpty

/**
 * The capabilities `GET /api/version` lists, without those of the medication
 * contract. A server without the key behaves as before; the version number is
 * never asked.
 */
enum class ServerFeatureKey(override val rawValue: String) : RawRepresentable {
    dayDoseOffset("day.dose-offset"),
    relayOperatorDecision("push.relay-operator-decision"),
    deviceDiagnostics("push.device-diagnostics"),
    documentLabValues("documents.lab-values-extract"),

    /** Medication, illness and cycle marks on the metric charts. */
    chartContext("insights.chart-context"),
    dailyMorning("daily.morning"),

    /** Several series of one window in one request. */
    seriesKinds("measurements.series-kinds"),
    sideEffectHeadache("medication.side-effect-headache"),

    /** What can be logged as a side effect comes from the server, with its names. */
    sideEffectTaxonomy("medication.side-effect-taxonomy"),
    lowStockTrigger("medication.low-stock-trigger"),
    emergencyCardAppleWallet("profile.emergency-card-apple-wallet"),
    emergencyCardAppleWalletState("profile.emergency-card-apple-wallet-state"),
    emergencyCardWalletReadyPush("profile.emergency-card-wallet-ready-push"),
    scoreOrigin("insights.score-origin"),
    scoreDetailV2("insights.score-detail-v2"),
    efficacyResult("medication.efficacy-result"),
    integrationsOverview("integrations.overview"),
    accountDismissedHints("account.dismissed-hints"),
    dailyAsks("daily.asks"),
    dailyScoresShortLabels("daily.scores-short-labels"),
    insightsScoreShortLabels("insights.scores-short-labels"),
    dashboardTileComparisonBands("dashboard.tile-comparison-bands"),
    profileInsuranceNumberCountry("profile.insurance-number-country"),
    workoutsListVocabulary("workouts.list-vocabulary"),
    activityCalendarChange("activity.calendar-change"),
    workoutsSummaryLayout("settings.workouts-summary-layout"),
    recordsImaging("records.imaging"),
    dailyAskEmergencyWallet("daily.ask-emergency-wallet"),

    /** A plain day is taken wherever only the day counts. */
    recordsDateOnlyInput("records.date-only-input"),
    dashboardHeroItemKindsDeclared("dashboard.hero-item-kinds-declared"),

    /** One seizure by its id, also one older than the window of the diary. */
    seizuresEventRead("seizures.event-read"),

    /** The person's own rating of a night. Without the key the app shows and names none of it. */
    sleepNightRating("sleep.night-rating"),

    /** The scores of the start page as the person chose them, and as many. */
    dashboardHeroRings("dashboard.hero-rings"),

    /** A series of treatments may belong to several conditions. */
    treatmentSeriesConditions("care.treatment-series-conditions"),

    /** The day curve of oxygen and variability. */
    vitalIntraday("insights.vital-intraday"),

    /** The order of the tiles is the saved one alone: nothing is pinned and nothing moves up. */
    dashboardSavedTileOrder("dashboard.saved-tile-order"),

    /** The practices and specialties the address book already holds, offered while an entry is added. */
    practitionerSuggestions("practitioners.suggestions"),

    /** Questions on a visit, the routes for one of them and their part of the report. Without the key the card stays away, see [VisitQuestionsContract]. */
    encounterQuestions("encounters.questions"),

    /**
     * The guided week of blood pressure at home, its reminders and its part of
     * the report. Without the key the pages stay as they were and nothing is asked.
     */
    bloodPressureWeek("measurements.bp-home-week"),

    /** Four more parts of the readiness, and the effort of the load. Served only to a read that names the key, see [DeclaredNewNames]. */
    readinessNightParts("insights.readiness-night-parts"),

    /** The nutrients a meal brings, held back like [readinessNightParts]. */
    nutrientMealCodes("nutrients.meal-codes"),

    /** The nights of a sleep apnea device, held back like [readinessNightParts]. */
    sleepPapNights("sleep.pap-nights"),

    /** The screen time a phone sent, held back like [readinessNightParts]. */
    healthConnectScreenTime("health-connect.screen-time"),

    /** Deleting a workout of any source, for good. Without the key only those entered by hand go, and the page offers nothing. */
    workoutsDeleteAnySource("workouts.delete-any-source"),

    /** The vaccinations by vaccine or by date. Without the key they stand by date. */
    vaccinationsGroupBy("settings.vaccinations-group-by"),

    /** `minimumStockDoses` and `belowMinimumStock` of a medication. Without the key nothing about them shows. */
    minimumStock("medication.minimum-stock"),

    /** The delivery form `TOPICAL` and the dose unit `applications`, held back like [readinessNightParts] and named on the writes as well. */
    topical("medication.topical"),

    /** `DMY_SLASH` as a date format. A server without the key refuses it. */
    dateFormatSlashes("profile.date-format-slashes"),

    /** A marker changes its unit with its readings. Without the key a correction of a linked reading that names a unit is refused. */
    labMarkerUnitChange("labs.marker-unit-change"),
}

/** The keys of the last answer, as one text with a line for each. */
object ServerFeatureKeys {
    const val defaultsKey = "hl.server.featureKeys"

    fun record(features: List<String>, defaults: UserDefaults = UserDefaults.standard) =
        defaults.set(joined(features), forKey = defaultsKey)

    fun forget(defaults: UserDefaults = UserDefaults.standard) = defaults.removeObject(forKey = defaultsKey)

    fun storedValue(defaults: UserDefaults = UserDefaults.standard): String? = defaults.string(forKey = defaultsKey)

    fun isOpen(key: ServerFeatureKey, defaults: UserDefaults = UserDefaults.standard): Boolean =
        isOpen(key, stored = defaults.string(forKey = defaultsKey))

    fun isOpen(key: ServerFeatureKey, stored: String?): Boolean = key.rawValue in stored.orEmpty().splitOmittingEmpty('\n')

    internal fun joined(features: List<String>): String =
        features.mapNotNull { ServerFeatureKey.entries.fromRawValue(it)?.rawValue }.distinct().sorted().joinToString("\n")
}
