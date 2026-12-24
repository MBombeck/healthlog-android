package dev.healthlog.android.models.seizures

import dev.healthlog.android.models.TolerantServerEnum
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.localized
import kotlinx.serialization.Serializable

// The words of the diary, as the server and the web have them, so all of them
// name a value the same way. A word this app does not know is `unrecognized`,
// and `choices` are the ones a person can pick, in the server's order.

/** A word of the diary with its name. */
interface SeizureWord : RawRepresentable {
    val label: String
}

private const val UNRECOGNIZED = "__UNRECOGNIZED__"

private fun label(vocabulary: String, word: RawRepresentable): String =
    localized(if (word.rawValue == UNRECOGNIZED) "seizures.notRecorded" else "seizures.$vocabulary.${word.rawValue}")

/** Whether it was a seizure or only suspected. */
@Serializable(with = SeizureCertainty.Serializer::class)
enum class SeizureCertainty(override val rawValue: String) : SeizureWord {
    confirmed("CONFIRMED"),
    suspected("SUSPECTED"),
    unrecognized(UNRECOGNIZED),
    ;

    override val label: String get() = label("certainty", this)

    companion object {
        val choices: List<SeizureCertainty> = entries - unrecognized
    }

    object Serializer : TolerantServerEnum<SeizureCertainty>(SeizureCertainty.entries, unknownFallback = unrecognized, wireVocabulary = "seizure certainty")
}

/** Awake, asleep or on waking. */
@Serializable(with = SeizureSleepState.Serializer::class)
enum class SeizureSleepState(override val rawValue: String) : SeizureWord {
    awake("AWAKE"),
    asleep("ASLEEP"),
    onWaking("ON_WAKING"),
    unknown("UNKNOWN"),
    unrecognized(UNRECOGNIZED),
    ;

    override val label: String get() = label("sleepState", this)

    companion object {
        val choices: List<SeizureSleepState> = entries - unrecognized
    }

    object Serializer : TolerantServerEnum<SeizureSleepState>(SeizureSleepState.entries, unknownFallback = unrecognized, wireVocabulary = "seizure sleepState")
}

/** How the duration came about. */
@Serializable(with = SeizureDurationSource.Serializer::class)
enum class SeizureDurationSource(override val rawValue: String) : SeizureWord {
    timed("TIMED"),
    estimated("ESTIMATED"),
    unknown("UNKNOWN"),
    unrecognized(UNRECOGNIZED),
    ;

    override val label: String get() = label("durationSource", this)

    companion object {
        val choices: List<SeizureDurationSource> = entries - unrecognized
    }

    object Serializer :
        TolerantServerEnum<SeizureDurationSource>(SeizureDurationSource.entries, unknownFallback = unrecognized, wireVocabulary = "seizure durationSource")
}

/** How sure the start is. */
@Serializable(with = SeizureOnsetPrecision.Serializer::class)
enum class SeizureOnsetPrecision(override val rawValue: String) : SeizureWord {
    exact("EXACT"),
    approx("APPROX"),
    unknownTime("UNKNOWN_TIME"),
    unrecognized(UNRECOGNIZED),
    ;

    override val label: String get() = label("onsetPrecision", this)

    companion object {
        val choices: List<SeizureOnsetPrecision> = entries - unrecognized
    }

    object Serializer :
        TolerantServerEnum<SeizureOnsetPrecision>(SeizureOnsetPrecision.entries, unknownFallback = unrecognized, wireVocabulary = "seizure onsetPrecision")
}

/** The emergency care that followed. */
@Serializable(with = SeizureEmergency.Serializer::class)
enum class SeizureEmergency(override val rawValue: String) : SeizureWord {
    noneNoted("NONE"),
    emsCalled("EMS_CALLED"),
    edVisit("ED_VISIT"),
    admitted("ADMITTED"),
    unrecognized(UNRECOGNIZED),
    ;

    override val label: String get() = label("emergency", this)

    companion object {
        val choices: List<SeizureEmergency> = entries - unrecognized
    }

    object Serializer : TolerantServerEnum<SeizureEmergency>(SeizureEmergency.entries, unknownFallback = unrecognized, wireVocabulary = "seizure emergency")
}

/** How a rescue dose was given. */
@Serializable(with = SeizureRescueRoute.Serializer::class)
enum class SeizureRescueRoute(override val rawValue: String) : SeizureWord {
    buccal("BUCCAL"),
    intranasal("INTRANASAL"),
    rectal("RECTAL"),
    oral("ORAL"),
    sublingual("SUBLINGUAL"),
    im("IM"),
    ivByEms("IV_BY_EMS"),
    unrecognized(UNRECOGNIZED),
    ;

    override val label: String get() = label("route", this)

    companion object {
        val choices: List<SeizureRescueRoute> = entries - unrecognized
    }

    object Serializer : TolerantServerEnum<SeizureRescueRoute>(SeizureRescueRoute.entries, unknownFallback = unrecognized, wireVocabulary = "seizure route")
}

/** What a rescue dose did. */
@Serializable(with = SeizureRescueEffect.Serializer::class)
enum class SeizureRescueEffect(override val rawValue: String) : SeizureWord {
    stopped("STOPPED"),
    reduced("REDUCED"),
    noEffect("NO_EFFECT"),
    unknown("UNKNOWN"),
    unrecognized(UNRECOGNIZED),
    ;

    override val label: String get() = label("effect", this)

    companion object {
        val choices: List<SeizureRescueEffect> = entries - unrecognized
    }

    object Serializer : TolerantServerEnum<SeizureRescueEffect>(SeizureRescueEffect.entries, unknownFallback = unrecognized, wireVocabulary = "seizure effect")
}

/** Who saw it or gave a dose. */
@Serializable(with = SeizureObserverRole.Serializer::class)
enum class SeizureObserverRole(override val rawValue: String) : SeizureWord {
    selfReported("SELF"),
    parent("PARENT"),
    partner("PARTNER"),
    family("FAMILY"),
    carer("CARER"),
    teacher("TEACHER"),
    clinician("CLINICIAN"),
    paramedic("PARAMEDIC"),
    other("OTHER"),
    unrecognized(UNRECOGNIZED),
    ;

    override val label: String get() = label("observer", this)

    companion object {
        val choices: List<SeizureObserverRole> = entries - unrecognized
    }

    object Serializer : TolerantServerEnum<SeizureObserverRole>(SeizureObserverRole.entries, unknownFallback = unrecognized, wireVocabulary = "seizure observer")
}

/** What may have triggered it, by the guess of the person. */
@Serializable(with = SeizureTrigger.Serializer::class)
enum class SeizureTrigger(override val rawValue: String) : SeizureWord {
    missedDose("MISSED_DOSE"),
    sleepDeprivation("SLEEP_DEPRIVATION"),
    fever("FEVER"),
    illness("ILLNESS"),
    menstruation("MENSTRUATION"),
    alcohol("ALCOHOL"),
    flashingLights("FLASHING_LIGHTS"),
    stress("STRESS"),
    other("OTHER"),
    noneIdentified("NONE_IDENTIFIED"),
    unrecognized(UNRECOGNIZED),
    ;

    override val label: String get() = label("trigger", this)

    companion object {
        val choices: List<SeizureTrigger> = entries - unrecognized
    }

    object Serializer : TolerantServerEnum<SeizureTrigger>(SeizureTrigger.entries, unknownFallback = unrecognized, wireVocabulary = "seizure trigger")
}

/** An injury during the seizure. */
@Serializable(with = SeizureInjury.Serializer::class)
enum class SeizureInjury(override val rawValue: String) : SeizureWord {
    noneNoted("NONE"),
    tongueBite("TONGUE_BITE"),
    head("HEAD"),
    fallOther("FALL_OTHER"),
    burn("BURN"),
    fracture("FRACTURE"),
    other("OTHER"),
    unrecognized(UNRECOGNIZED),
    ;

    override val label: String get() = label("injury", this)

    companion object {
        val choices: List<SeizureInjury> = entries - unrecognized
    }

    object Serializer : TolerantServerEnum<SeizureInjury>(SeizureInjury.entries, unknownFallback = unrecognized, wireVocabulary = "seizure injury")
}

/** What followed the seizure. */
@Serializable(with = SeizurePostictal.Serializer::class)
enum class SeizurePostictal(override val rawValue: String) : SeizureWord {
    sleep("SLEEP"),
    confusion("CONFUSION"),
    headache("HEADACHE"),
    weaknessTodd("WEAKNESS_TODD"),
    speech("SPEECH"),
    agitation("AGITATION"),
    other("OTHER"),
    unrecognized(UNRECOGNIZED),
    ;

    override val label: String get() = label("postictal", this)

    companion object {
        val choices: List<SeizurePostictal> = entries - unrecognized
    }

    object Serializer : TolerantServerEnum<SeizurePostictal>(SeizurePostictal.entries, unknownFallback = unrecognized, wireVocabulary = "seizure postictal")
}

/** What was seen, in order. */
@Serializable(with = SeizureSemiology.Serializer::class)
enum class SeizureSemiology(override val rawValue: String) : SeizureWord {
    aura("AURA"),
    behaviourArrest("BEHAVIOUR_ARREST"),
    staring("STARING"),
    automatisms("AUTOMATISMS"),
    tonic("TONIC"),
    clonic("CLONIC"),
    myoclonic("MYOCLONIC"),
    atonicDrop("ATONIC_DROP"),
    spasms("SPASMS"),
    headEyeVersion("HEAD_EYE_VERSION"),
    vocalisation("VOCALISATION"),
    cyanosis("CYANOSIS"),
    drooling("DROOLING"),
    breathingChange("BREATHING_CHANGE"),
    unrecognized(UNRECOGNIZED),
    ;

    override val label: String get() = label("semiology", this)

    companion object {
        val choices: List<SeizureSemiology> = entries - unrecognized
    }

    object Serializer : TolerantServerEnum<SeizureSemiology>(SeizureSemiology.entries, unknownFallback = unrecognized, wireVocabulary = "seizure semiology")
}

/** The four classes of ILAE 2025, in the order of the picker. */
@Serializable(with = SeizureIlaeClass.Serializer::class)
enum class SeizureIlaeClass(override val rawValue: String) : SeizureWord {
    focal("FOCAL"),
    generalized("GENERALIZED"),
    unknown("UNKNOWN"),
    unclassified("UNCLASSIFIED"),
    unrecognized(UNRECOGNIZED),
    ;

    override val label: String get() = label("ilaeClass", this)

    companion object {
        val choices: List<SeizureIlaeClass> = entries - unrecognized
    }

    object Serializer : TolerantServerEnum<SeizureIlaeClass>(SeizureIlaeClass.entries, unknownFallback = unrecognized, wireVocabulary = "seizure ilaeClass")
}

/** The seizure type of ILAE 2025. The "undetermined" ones stand for "not sure" within their class. */
@Serializable(with = SeizureIlaeType.Serializer::class)
enum class SeizureIlaeType(override val rawValue: String) : SeizureWord {
    focalPreserved("FOCAL_PRESERVED"),
    focalImpaired("FOCAL_IMPAIRED"),
    focalUndetermined("FOCAL_UNDETERMINED"),
    focalToBilateralTc("FOCAL_TO_BILATERAL_TC"),
    generalizedUndetermined("GENERALIZED_UNDETERMINED"),
    generalizedTc("GENERALIZED_TC"),
    genClonic("GEN_CLONIC"),
    genTonic("GEN_TONIC"),
    genMyoclonic("GEN_MYOCLONIC"),
    genMyoclonicAtonic("GEN_MYOCLONIC_ATONIC"),
    genAtonic("GEN_ATONIC"),
    genNegativeMyoclonic("GEN_NEGATIVE_MYOCLONIC"),
    genSpasms("GEN_SPASMS"),
    absenceTypical("ABSENCE_TYPICAL"),
    absenceAtypical("ABSENCE_ATYPICAL"),
    absenceMyoclonic("ABSENCE_MYOCLONIC"),
    eyelidMyoclonia("EYELID_MYOCLONIA"),
    unknownUndetermined("UNKNOWN_UNDETERMINED"),
    unknownPreserved("UNKNOWN_PRESERVED"),
    unknownImpaired("UNKNOWN_IMPAIRED"),
    unknownBilateralTc("UNKNOWN_BILATERAL_TC"),
    unclassified("UNCLASSIFIED"),
    unrecognized(UNRECOGNIZED),
    ;

    val ilaeClass: SeizureIlaeClass
        get() = when (this) {
            focalPreserved, focalImpaired, focalUndetermined, focalToBilateralTc -> SeizureIlaeClass.focal
            generalizedUndetermined, generalizedTc, genClonic, genTonic, genMyoclonic, genMyoclonicAtonic, genAtonic, genNegativeMyoclonic, genSpasms,
            absenceTypical, absenceAtypical, absenceMyoclonic, eyelidMyoclonia,
            -> SeizureIlaeClass.generalized
            unknownUndetermined, unknownPreserved, unknownImpaired, unknownBilateralTc -> SeizureIlaeClass.unknown
            unclassified -> SeizureIlaeClass.unclassified
            unrecognized -> SeizureIlaeClass.unrecognized
        }

    /** The entry for the class itself: "not sure" at the second step. */
    val isParent: Boolean get() = this == focalUndetermined || this == generalizedUndetermined || this == unknownUndetermined

    /** Bilateral tonic-clonic. */
    val isConvulsive: Boolean get() = this == focalToBilateralTc || this == generalizedTc || this == unknownBilateralTc

    override val label: String get() = localized(if (this == unrecognized) "seizures.untyped" else "seizures.ilae.$rawValue")

    companion object {
        /** The types of a class, the one for the class itself first. */
        fun types(`in`: SeizureIlaeClass): List<SeizureIlaeType> = entries.filter { it != unrecognized && it.ilaeClass == `in` }.sortedByDescending { it.isParent }
    }

    object Serializer : TolerantServerEnum<SeizureIlaeType>(SeizureIlaeType.entries, unknownFallback = unrecognized, wireVocabulary = "seizure ILAE type")
}
