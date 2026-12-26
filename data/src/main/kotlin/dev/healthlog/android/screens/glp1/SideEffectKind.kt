package dev.healthlog.android.screens.glp1

import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.UnknownServerEnumLog
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue

/**
 * The side effects the server knows, each by the server's own word. [headache]
 * is offered only by a server that lists `medication.side-effect-headache`; an
 * older one refuses it. A stored one is read everywhere.
 */
enum class SideEffectKind(override val rawValue: String) : RawRepresentable {
    // Gastrointestinal
    nausea("NAUSEA"),
    vomiting("VOMITING"),
    diarrhea("DIARRHEA"),
    constipation("CONSTIPATION"),
    abdominalPain("ABDOMINAL_PAIN"),

    // Metabolic
    hypoglycemiaSymptoms("HYPOGLYCEMIA_SYMPTOMS"),
    dehydration("DEHYDRATION"),
    anorexia("ANOREXIA"),
    electrolyteFatigue("ELECTROLYTE_FATIGUE"),

    // Injection site
    injectionRedness("INJECTION_REDNESS"),
    injectionSwelling("INJECTION_SWELLING"),
    injectionBruising("INJECTION_BRUISING"),
    injectionInduration("INJECTION_INDURATION"),

    // Cognitive
    brainFog("BRAIN_FOG"),
    dizziness("DIZZINESS"),
    headache("HEADACHE"),
    lowMood("LOW_MOOD"),
    lowEnergy("LOW_ENERGY"),

    // GLP-1 specific
    earlySatiety("EARLY_SATIETY"),
    gastroparesisLike("GASTROPARESIS_LIKE"),
    dysgeusia("DYSGEUSIA"),
    gallbladderDiscomfort("GALLBLADDER_DISCOMFORT"),

    // General
    skinReaction("SKIN_REACTION"),
    other("OTHER"),

    /** An entry this app cannot name. Never offered, never sent, and never read as a symptom. */
    unknown("__unknown__"),
    ;

    /** In the order of the web. */
    enum class Category(override val rawValue: String) : RawRepresentable {
        gastrointestinal("gastrointestinal"),
        metabolic("metabolic"),
        injectionSite("injectionSite"),
        cognitive("cognitive"),
        glp1Specific("glp1Specific"),
        ;

        val kinds: List<SideEffectKind>
            get() = when (this) {
                gastrointestinal -> listOf(nausea, vomiting, diarrhea, constipation, abdominalPain)
                metabolic -> listOf(hypoglycemiaSymptoms, dehydration, anorexia, electrolyteFatigue)
                injectionSite -> listOf(injectionRedness, injectionSwelling, injectionBruising, injectionInduration)
                cognitive -> listOf(brainFog, dizziness, headache, lowMood, lowEnergy)
                glp1Specific -> listOf(earlySatiety, gastroparesisLike, dysgeusia, gallbladderDiscomfort)
            }

        companion object {
            /**
             * The groups offered for one medication. The server takes every entry
             * for every one; a tablet is just not asked about its injection site,
             * and only a GLP-1 medication about what is grouped under that class.
             */
            fun offered(`for`: Medication): List<Category> {
                val isGLP1 = `for`.treatmentClass?.uppercase() == "GLP1"
                return entries.filter { category ->
                    when (category) {
                        injectionSite -> `for`.isInjection
                        glp1Specific -> isGLP1
                        gastrointestinal, metabolic, cognitive -> true
                    }
                }
            }
        }

        fun pickerKinds(headacheOffered: Boolean): List<SideEffectKind> = if (headacheOffered) kinds else kinds - headache
    }

    /** Null keeps it from being sent. */
    val serverEntry: String?
        get() = if (this == unknown) null else rawValue

    companion object {
        fun pickerCases(headacheOffered: Boolean): List<SideEffectKind> = Category.entries.flatMap { it.pickerKinds(headacheOffered) }

        fun from(serverEntry: String): SideEffectKind {
            entries.fromRawValue(serverEntry)?.takeIf { it != unknown }?.let { return it }
            UnknownServerEnumLog.noteFirstSighting(
                of = serverEntry, vocabulary = "side-effect entry", consequence = "row kept, reported as no particular symptom",
            )
            return unknown
        }

        /**
         * What early versions of iOS stored, each as it was sent. `headache`
         * went out as dizziness, and the server keeps it so. No version of this
         * app wrote one; a backup of the iPhone could.
         */
        val legacyRaw: Map<String, SideEffectKind> = mapOf(
            "nausea" to nausea,
            "vomiting" to vomiting,
            "constipation" to constipation,
            "diarrhea" to diarrhea,
            "fatigue" to lowEnergy,
            "appetite_loss" to anorexia,
            "injection_site_reaction" to injectionRedness,
            "headache" to dizziness,
        )

        /** Its severity went from 0 to 3. */
        fun isLegacyRaw(raw: String): Boolean = raw in legacyRaw

        /** Swift: `init?(storedRaw:)`. */
        fun fromStoredRaw(raw: String): SideEffectKind? = legacyRaw[raw] ?: entries.fromRawValue(raw)
    }
}

/** The five steps of the server. */
object SideEffectSeverityBridge {
    /** From the old 0 to 3. */
    fun toServer(legacy: Int): Int = when {
        legacy <= 1 -> 1
        legacy == 2 -> 3
        else -> 5
    }

    /** The end of the key of the label. */
    fun labelKey(likert: Int): String? = when (likert) {
        1 -> "mild"
        2 -> "moderate"
        3 -> "significant"
        4 -> "severe"
        5 -> "verySevere"
        else -> null
    }
}
