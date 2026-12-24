package dev.healthlog.android.medicalsources

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.util.RawRepresentable

/** One published reference behind something the app says. */
data class MedicalSource(val id: MedicalSourceID, val name: String, val year: Int, val url: String) {
    val caveatKey: String get() = "sources.caveat.${id.rawValue}"
}

enum class MedicalSourceID(override val rawValue: String) : RawRepresentable {
    esh2023Hypertension("esh-2023-hypertension"),
    stepsSaintMaurice2020("steps-saint-maurice-2020"),
    who2020PhysicalActivity("who-2020-physical-activity"),
    bts2017EmergencyOxygen("bts-2017-emergency-oxygen"),
    niceNg115Copd("nice-ng115-copd"),
    ada2024Glycemic("ada-2024-glycemic"),
    ispad2022Pediatric("ispad-2022-pediatric"),
    aceBodyFatStandards("ace-body-fat-standards"),
    aasm2015AdultSleep("aasm-2015-adult-sleep"),
    watson1980Tbw("watson-1980-tbw"),
    icrp89ReferenceMan("icrp-89-reference-man"),
    aha2024Rhr("aha-2024-rhr"),
    statpearlsPulseOx("statpearls-pulse-ox"),
    accAha2017Bp("acc-aha-2017-bp"),
    esc2024Bp("esc-2024-bp"),
    statpearlsPulsePressure("statpearls-pulse-pressure"),
    statpearlsMap("statpearls-map"),
    escEsh2018Pwv("esc-esh-2018-pwv"),
    fda2024PulseOx("fda-2024-pulse-ox"),
    jgim2019Temperature("jgim-2019-temperature"),
    rcp2017News2("rcp-2017-news2"),
    alaRespiratoryRate("ala-respiratory-rate"),
    vatImagingThreshold("vat-imaging-threshold"),
    wilcox2000FertileWindow("wilcox-2000-fertile-window"),
    acogCo6512015("acog-co651-2015"),
    phillips2017Sri("phillips-2017-sri"),
    cdc2024Sleep("cdc-2024-sleep"),
    who2000Bmi("who-2000-bmi"),
    whoIdf2006Glucose("who-idf-2006-glucose"),
    escNaspe1996Hrv("esc-naspe-1996-hrv"),

    /** The paper behind the week of blood pressure at home. The server's id is not fixed yet and stands here alone. */
    esh2021HomeBloodPressure("esh-2021-hbpm-position"),
    benjaminiHochberg1995("benjamini-hochberg-1995"),
    escEas2019Dyslipidaemia("esc-eas-2019-dyslipidaemia"),
    eas2022Lpa("eas-2022-lpa"),
    kdigo2012Ckd("kdigo-2012-ckd"),
    matthews1985HomaIr("matthews-1985-homa-ir"),
    harris2004Omega3Index("harris-2004-omega3-index"),
    kroenke2001Phq9("kroenke-2001-phq9"),
    spitzer2006Gad7("spitzer-2006-gad7"),
    topp2015Who5("topp-2015-who5"),
    espie2014Sci("espie-2014-sci"),
    roenneberg2003Mctq("roenneberg-2003-mctq"),
    wittmann2006SocialJetlag("wittmann-2006-social-jetlag"),
    tudorLocke2011Steps("tudor-locke-2011-steps"),
    hirshkowitz2015NsfSleep("hirshkowitz-2015-nsf-sleep"),
    cdcNhanes("cdc-nhanes"),
    efsaDrv("efsa-drv"),
    who2020Ferritin("who-2020-ferritin"),
    holick2011VitaminD("holick-2011-vitamin-d"),
    jonklaas2014AtaThyroid("jonklaas-2014-ata-thyroid"),
    pearson2003Crp("pearson-2003-crp"),
    who2024Haemoglobin("who-2024-haemoglobin"),
    abimLabReferenceRanges("abim-2026-lab-reference-ranges"),
    frid2016InjectionTechnique("frid-2016-injection-technique"),
    nes2011FitnessAge("nes-2011-fitness-age"),
    who2011Waist("who-2011-waist"),
    leong2015Grip("leong-2015-grip"),
    ats2002SixMinuteWalk("ats-2002-six-minute-walk"),
    who2018Noise("who-2018-noise"),
    appleEcg("apple-ecg"),
    appleIrregularRhythm("apple-irregular-rhythm"),
    appleWalkingSteadiness("apple-walking-steadiness"),
    appleSleepApnea("apple-sleep-apnea"),
    appleHypertension("apple-hypertension-notifications"),
    studenski2011GaitSpeed("studenski-2011-gait-speed"),
    trinka2015StatusEpilepticus("trinka-2015-status-epilepticus"),
    niceNg217Epilepsies("nice-ng217-epilepsies"),
    beniczky2025IlaeSeizures("beniczky-2025-ilae-seizures"),
    cdcSeizureFirstAid("cdc-seizure-first-aid"),
    ;
}

/** What a surface needs references for. Drugs and questionnaires go by their raw value, their own types come with their areas. */
sealed interface MedicalSourceTopic {
    data object Correlations : MedicalSourceTopic
    data class Metric(val kind: MetricKind) : MedicalSourceTopic
    data object AiAssistant : MedicalSourceTopic
    data object PulsePressureMAP : MedicalSourceTopic
    data object BloodPressureClassification : MedicalSourceTopic

    /** The value for readings at home beside a week of blood pressure. */
    data object HomeBloodPressure : MedicalSourceTopic
    data object Bmi : MedicalSourceTopic
    data class DerivedScore(val name: String) : MedicalSourceTopic
    data object HealthStatus : MedicalSourceTopic
    data object Breathing : MedicalSourceTopic
    data object EcgRhythm : MedicalSourceTopic
    data object SleepRhythm : MedicalSourceTopic
    data object HealthScore : MedicalSourceTopic
    data object RangeBands : MedicalSourceTopic
    data object MedicationCompliance : MedicalSourceTopic
    data class Glp1Pharmacokinetics(val drugID: String) : MedicalSourceTopic
    data class Titration(val drugID: String) : MedicalSourceTopic
    data object InjectionRotation : MedicalSourceTopic
    data object GlucoseTargets : MedicalSourceTopic
    data class LabBiomarker(val name: String) : MedicalSourceTopic
    data object LabReferenceRanges : MedicalSourceTopic
    data class MentalHealth(val instrument: String) : MedicalSourceTopic
    data class PersonalRecords(val kind: MetricKind) : MedicalSourceTopic
    data object Nutrition : MedicalSourceTopic
    data object Cycle : MedicalSourceTopic
    data object Mood : MedicalSourceTopic
    data object IllnessRecovery : MedicalSourceTopic
    data object Vorsorge : MedicalSourceTopic
    data object Seizures : MedicalSourceTopic

    val showsHubLink: Boolean get() = this == AiAssistant

    val accessibilitySuffix: String
        get() = when (this) {
            Correlations -> "correlations"
            is Metric -> "metric.${kind.rawValue}"
            AiAssistant -> "aiAssistant"
            PulsePressureMAP -> "pulsePressureMAP"
            BloodPressureClassification -> "bpClassification"
            HomeBloodPressure -> "homeBloodPressure"
            Bmi -> "bmi"
            is DerivedScore -> "derived.$name"
            HealthStatus -> "healthStatus"
            Breathing -> "breathing"
            EcgRhythm -> "ecgRhythm"
            SleepRhythm -> "sleepRhythm"
            HealthScore -> "healthScore"
            RangeBands -> "rangeBands"
            MedicationCompliance -> "medicationCompliance"
            is Glp1Pharmacokinetics -> "glp1.pk.$drugID"
            is Titration -> "glp1.titration.$drugID"
            InjectionRotation -> "injectionRotation"
            GlucoseTargets -> "glucoseTargets"
            is LabBiomarker -> "lab.$name"
            LabReferenceRanges -> "labReferenceRanges"
            is MentalHealth -> "mentalHealth.$instrument"
            is PersonalRecords -> "personalRecords.${kind.rawValue}"
            Nutrition -> "nutrition"
            Cycle -> "cycle"
            Mood -> "mood"
            IllnessRecovery -> "illnessRecovery"
            Vorsorge -> "vorsorge"
            Seizures -> "seizures"
        }

    // omitted: allSurfacedForTest: the test lists the topics itself
}
