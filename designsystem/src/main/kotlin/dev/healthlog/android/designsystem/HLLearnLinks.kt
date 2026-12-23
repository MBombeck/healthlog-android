package dev.healthlog.android.designsystem

import dev.healthlog.android.util.localized
import java.util.Locale

/** One of the public guides under healthlog.dev/learn. */
data class HLLearnGuide(
    /** The path segment under `/learn`. */
    val slug: String,
    /** The English title of the registry the server mirrors. */
    val title: String,
    val url: String,
) {
    /** The title in the app's language, as the site prints it. */
    val localizedTitle: String get() = HLLearnLinks.localizedTitle(slug) ?: title

    /** The guide in the app's language: the site has every guide in German as well. */
    val localizedURL: String get() = HLLearnLinks.urlForLanguage(slug, HLLearnLinks.appLanguageCode) ?: url
}

/**
 * The frozen registry of the guides, the same as the server's. A concept
 * without a guide gives nothing, so no surface ever links to a page that does
 * not exist.
 */
object HLLearnLinks {
    internal const val baseURL = "https://healthlog.dev/learn"

    internal val guides: List<HLLearnGuide> = listOf(
        "understanding-your-health-metrics" to "Understanding Your Health Metrics",
        "resting-heart-rate" to "Resting Heart Rate",
        "heart-rate-variability" to "Heart Rate Variability",
        "reading-your-blood-pressure" to "Reading Your Blood Pressure",
        "sleep-consistency" to "Sleep Consistency",
        "respiratory-rate" to "Respiratory Rate",
        "blood-oxygen-spo2" to "Blood Oxygen (SpO2)",
        "body-temperature-baseline" to "Body Temperature Baseline",
        "blood-sugar-beyond-diabetes" to "Blood Sugar Beyond Diabetes",
        "vo2max-and-longevity" to "VO2 Max and Longevity",
        "beyond-the-scale" to "Beyond the Scale",
        "tracking-mood" to "Tracking Mood",
        "the-cycle-as-a-vital-sign" to "The Cycle as a Vital Sign",
        "how-wearables-measure-you" to "How Wearables Measure You",
        "reading-your-trends" to "Reading Your Trends",
        "steps-and-movement" to "Steps and Movement",
        "caffeine-alcohol-and-your-readings" to "Caffeine, Alcohol and Your Readings",
        "hydration-and-your-body" to "Hydration and Your Body",
        "stress-and-recovery" to "Stress and Recovery",
    ).map { (slug, title) -> HLLearnGuide(slug, title, "$baseURL/$slug") }

    /** The language the app runs in. */
    internal val appLanguageCode: String get() = Locale.getDefault().language

    /** Swift: `url(forSlug:languageCode:)`. Null for an unknown slug. */
    internal fun urlForLanguage(slug: String, languageCode: String): String? {
        if (slug !in guideBySlug) return null
        val base = if (languageCode.startsWith("de")) "https://healthlog.dev/de/learn" else baseURL
        return "$base/$slug"
    }

    /** One text per guide, `learn.guide.<slug>`. */
    internal fun localizedTitle(slug: String): String? = if (slug in guideBySlug) localized("learn.guide.$slug") else null

    private val guideBySlug: Map<String, HLLearnGuide> = guides.associateBy { it.slug }

    /** Concept to guide. A page of a metric passes the raw value of its kind. */
    internal val conceptToSlug: Map<String, String> = mapOf(
        "restingHeartRate" to "resting-heart-rate",
        "heartRateVariability" to "heart-rate-variability",
        "bloodPressure" to "reading-your-blood-pressure",
        "oxygenSaturation" to "blood-oxygen-spo2",
        "respiratoryRate" to "respiratory-rate",
        "bodyTemperature" to "body-temperature-baseline",
        "glucose" to "blood-sugar-beyond-diabetes",
        "vo2Max" to "vo2max-and-longevity",
        "weight" to "beyond-the-scale",
        "bodyMassIndex" to "beyond-the-scale",
        "steps" to "steps-and-movement",
        "sleep" to "sleep-consistency",
        "HEALTH_METRICS_OVERVIEW" to "understanding-your-health-metrics",
        "TRENDS" to "reading-your-trends",
        "RESILIENCE" to "stress-and-recovery",
        "MOOD" to "tracking-mood",
        "CYCLE" to "the-cycle-as-a-vital-sign",
        "WEARABLES" to "how-wearables-measure-you",
        "LAB_BIOMARKER" to "understanding-your-health-metrics",
    )

    fun url(forSlug: String): String? = guideBySlug[forSlug]?.url

    fun guide(forConcept: String): HLLearnGuide? = conceptToSlug[forConcept]?.let(guideBySlug::get)
}
