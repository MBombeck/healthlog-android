package dev.healthlog.android.medicalsources

import dev.healthlog.android.models.MetricKind

/** Sources for a surface, in the order they are shown. Nothing for a combination nobody has decided. */
fun MedicalSourceCatalog.sources(topic: MedicalSourceTopic): List<MedicalSource> = ids(topic).map(::source)

internal fun MedicalSourceCatalog.ids(topic: MedicalSourceTopic): List<MedicalSourceID> =
    when (topic) {
        MedicalSourceTopic.Correlations -> listOf(MedicalSourceID.benjaminiHochberg1995)
        is MedicalSourceTopic.Metric -> sourcesForMetric(topic.kind)
        MedicalSourceTopic.AiAssistant -> listOf(MedicalSourceID.esh2023Hypertension, MedicalSourceID.ada2024Glycemic, MedicalSourceID.who2020PhysicalActivity, MedicalSourceID.aasm2015AdultSleep, MedicalSourceID.who2011Waist, MedicalSourceID.escEas2019Dyslipidaemia)
        MedicalSourceTopic.PulsePressureMAP -> listOf(MedicalSourceID.statpearlsPulsePressure, MedicalSourceID.statpearlsMap)
        MedicalSourceTopic.BloodPressureClassification -> listOf(MedicalSourceID.esh2023Hypertension, MedicalSourceID.esc2024Bp, MedicalSourceID.accAha2017Bp)
        MedicalSourceTopic.HomeBloodPressure -> listOf(MedicalSourceID.esh2021HomeBloodPressure, MedicalSourceID.esh2023Hypertension)
        MedicalSourceTopic.Bmi -> listOf(MedicalSourceID.who2000Bmi, MedicalSourceID.who2011Waist)
        is MedicalSourceTopic.DerivedScore -> derivedScoreSources(topic.name)
        MedicalSourceTopic.HealthStatus -> emptyList()
        MedicalSourceTopic.Breathing -> listOf(MedicalSourceID.appleSleepApnea)
        MedicalSourceTopic.EcgRhythm -> listOf(MedicalSourceID.appleEcg, MedicalSourceID.appleIrregularRhythm)
        MedicalSourceTopic.SleepRhythm -> listOf(MedicalSourceID.roenneberg2003Mctq, MedicalSourceID.wittmann2006SocialJetlag, MedicalSourceID.phillips2017Sri, MedicalSourceID.aasm2015AdultSleep)
        MedicalSourceTopic.HealthScore -> listOf(MedicalSourceID.esh2023Hypertension, MedicalSourceID.ada2024Glycemic, MedicalSourceID.who2020PhysicalActivity, MedicalSourceID.aasm2015AdultSleep, MedicalSourceID.who2011Waist, MedicalSourceID.escEas2019Dyslipidaemia)
        MedicalSourceTopic.RangeBands -> emptyList()
        MedicalSourceTopic.MedicationCompliance -> emptyList()
        is MedicalSourceTopic.Glp1Pharmacokinetics, is MedicalSourceTopic.Titration -> emptyList()
        MedicalSourceTopic.InjectionRotation -> listOf(MedicalSourceID.frid2016InjectionTechnique)
        MedicalSourceTopic.GlucoseTargets -> listOf(MedicalSourceID.ada2024Glycemic, MedicalSourceID.whoIdf2006Glucose)
        is MedicalSourceTopic.LabBiomarker -> labSources(topic.name)
        MedicalSourceTopic.LabReferenceRanges -> listOf(MedicalSourceID.abimLabReferenceRanges, MedicalSourceID.escEas2019Dyslipidaemia, MedicalSourceID.ada2024Glycemic, MedicalSourceID.kdigo2012Ckd, MedicalSourceID.who2024Haemoglobin)
        is MedicalSourceTopic.MentalHealth -> mentalHealthSources(topic.instrument)
        is MedicalSourceTopic.PersonalRecords -> personalRecordSources(topic.kind)
        MedicalSourceTopic.Nutrition -> listOf(MedicalSourceID.efsaDrv)
        MedicalSourceTopic.Cycle -> listOf(MedicalSourceID.acogCo6512015, MedicalSourceID.wilcox2000FertileWindow)
        MedicalSourceTopic.Mood -> emptyList()
        MedicalSourceTopic.IllnessRecovery -> emptyList()
        MedicalSourceTopic.Vorsorge -> emptyList()
        MedicalSourceTopic.Seizures -> listOf(MedicalSourceID.trinka2015StatusEpilepticus, MedicalSourceID.niceNg217Epilepsies, MedicalSourceID.beniczky2025IlaeSeizures, MedicalSourceID.cdcSeizureFirstAid)
    }

// omitted: DynamicSource, id, url, dynamicSources: the assessment report of a GLP-1 drug, comes with the GLP-1 catalogue

fun MedicalSourceCatalog.sourcesForMetric(kind: MetricKind): List<MedicalSourceID> =
    when (kind) {
        MetricKind.restingHeartRate, MetricKind.pulse, MetricKind.walkingHeartRate, MetricKind.averageHeartRate, MetricKind.maxHeartRate -> listOf(MedicalSourceID.aha2024Rhr)
        MetricKind.hrv, MetricKind.hrvRMSSD -> listOf(MedicalSourceID.escNaspe1996Hrv)
        MetricKind.bloodPressure -> listOf(MedicalSourceID.esh2023Hypertension, MedicalSourceID.esc2024Bp, MedicalSourceID.accAha2017Bp)
        MetricKind.spo2 -> listOf(MedicalSourceID.statpearlsPulseOx, MedicalSourceID.fda2024PulseOx)
        MetricKind.respiratoryRate -> listOf(MedicalSourceID.alaRespiratoryRate, MedicalSourceID.rcp2017News2)
        MetricKind.bodyTemperature, MetricKind.wristTemperature, MetricKind.skinTemperature, MetricKind.bodyTemperatureDeviation -> listOf(MedicalSourceID.jgim2019Temperature)
        MetricKind.glucose -> listOf(MedicalSourceID.ada2024Glycemic, MedicalSourceID.whoIdf2006Glucose)
        MetricKind.vo2Max -> listOf(MedicalSourceID.nes2011FitnessAge)
        MetricKind.weight, MetricKind.bmi -> listOf(MedicalSourceID.who2000Bmi)
        MetricKind.bodyFat, MetricKind.fatMass, MetricKind.fatFreeMass, MetricKind.leanBodyMass, MetricKind.muscleMass -> listOf(MedicalSourceID.aceBodyFatStandards)
        MetricKind.visceralFat -> listOf(MedicalSourceID.vatImagingThreshold)
        MetricKind.bodyWater -> listOf(MedicalSourceID.watson1980Tbw, MedicalSourceID.icrp89ReferenceMan)
        MetricKind.waistCircumference, MetricKind.waistToHeight -> listOf(MedicalSourceID.who2011Waist)
        MetricKind.steps, MetricKind.distanceWalkingRunning -> listOf(MedicalSourceID.stepsSaintMaurice2020, MedicalSourceID.tudorLocke2011Steps, MedicalSourceID.who2020PhysicalActivity)
        MetricKind.activeEnergy, MetricKind.flightsClimbed, MetricKind.energyExpenditureKJ -> listOf(MedicalSourceID.who2020PhysicalActivity)
        MetricKind.sleep, MetricKind.sleepScore, MetricKind.sleepEfficiency, MetricKind.sleepConsistency, MetricKind.sleepNeed, MetricKind.sleepDebt, MetricKind.sleepPerformance, MetricKind.sleepDisturbanceCount -> listOf(MedicalSourceID.aasm2015AdultSleep, MedicalSourceID.hirshkowitz2015NsfSleep, MedicalSourceID.cdc2024Sleep)
        MetricKind.pulseWaveVelocity, MetricKind.vascularAge -> listOf(MedicalSourceID.escEsh2018Pwv)
        MetricKind.phq9Score -> listOf(MedicalSourceID.kroenke2001Phq9)
        MetricKind.gad7Score -> listOf(MedicalSourceID.spitzer2006Gad7)
        MetricKind.who5Score -> listOf(MedicalSourceID.topp2015Who5)
        MetricKind.sciScore -> listOf(MedicalSourceID.espie2014Sci)
        MetricKind.recoveryScore, MetricKind.stressScore, MetricKind.strainScore, MetricKind.resilience, MetricKind.ansCharge, MetricKind.cardioLoad, MetricKind.dayStrain, MetricKind.workoutStrain, MetricKind.cardioRecovery, MetricKind.bodyBattery, MetricKind.stressLevel, MetricKind.trainingReadiness, MetricKind.acuteTrainingLoad -> listOf(MedicalSourceID.escNaspe1996Hrv)
        MetricKind.gripStrength -> listOf(MedicalSourceID.leong2015Grip)
        MetricKind.sixMinuteWalk -> listOf(MedicalSourceID.ats2002SixMinuteWalk)
        MetricKind.audioExposureEnvironment, MetricKind.audioExposureHeadphone -> listOf(MedicalSourceID.who2018Noise)
        MetricKind.walkingSteadiness, MetricKind.falls, MetricKind.stairAscentSpeed, MetricKind.stairDescentSpeed -> listOf(MedicalSourceID.appleWalkingSteadiness)
        MetricKind.walkingSpeed, MetricKind.walkingAsymmetry, MetricKind.walkingDoubleSupport, MetricKind.walkingStepLength -> listOf(MedicalSourceID.studenski2011GaitSpeed, MedicalSourceID.appleWalkingSteadiness)
        MetricKind.breathingDisturbances -> listOf(MedicalSourceID.appleSleepApnea)
        MetricKind.hypertensionEvent -> listOf(MedicalSourceID.appleHypertension)
        MetricKind.boneMass -> listOf(MedicalSourceID.icrp89ReferenceMan)
        MetricKind.timeInDaylight -> listOf(MedicalSourceID.who2020PhysicalActivity)
        MetricKind.exerciseMinutes, MetricKind.standMinutes, MetricKind.standHours -> listOf(MedicalSourceID.who2020PhysicalActivity)
        MetricKind.mood -> listOf(MedicalSourceID.topp2015Who5)
        // Nothing for a self-report, an unknown value, or an event the maker of the device detects.
        else -> emptyList()
    }

private fun derivedScoreSources(metric: String): List<MedicalSourceID> =
    when (metric) {
        "READINESS" -> listOf(MedicalSourceID.aha2024Rhr, MedicalSourceID.escNaspe1996Hrv, MedicalSourceID.aasm2015AdultSleep)
        "SLEEP_SCORE" -> listOf(MedicalSourceID.aasm2015AdultSleep, MedicalSourceID.hirshkowitz2015NsfSleep)
        "RECOVERY_SCORE", "STRESS_SCORE", "HRV_BALANCE" -> listOf(MedicalSourceID.escNaspe1996Hrv)
        "STRAIN_SCORE" -> listOf(MedicalSourceID.who2020PhysicalActivity, MedicalSourceID.aha2024Rhr)
        "FITNESS_AGE" -> listOf(MedicalSourceID.nes2011FitnessAge)
        "VASCULAR_AGE_DELTA" -> listOf(MedicalSourceID.escEsh2018Pwv)
        else -> emptyList()
    }

private fun labSources(slug: String): List<MedicalSourceID> =
    when (slug) {
        "total-cholesterol", "ldl", "hdl", "triglycerides", "apob" -> listOf(MedicalSourceID.escEas2019Dyslipidaemia)
        "lp-a" -> listOf(MedicalSourceID.eas2022Lpa, MedicalSourceID.escEas2019Dyslipidaemia)
        "omega-3-index" -> listOf(MedicalSourceID.harris2004Omega3Index)
        "fasting-glucose", "hba1c" -> listOf(MedicalSourceID.ada2024Glycemic, MedicalSourceID.whoIdf2006Glucose)
        "fasting-insulin", "homa-ir" -> listOf(MedicalSourceID.matthews1985HomaIr, MedicalSourceID.ada2024Glycemic)
        "tsh", "ft3", "ft4" -> listOf(MedicalSourceID.jonklaas2014AtaThyroid)
        "ferritin", "transferrin-saturation" -> listOf(MedicalSourceID.who2020Ferritin)
        "vitamin-d" -> listOf(MedicalSourceID.holick2011VitaminD)
        "vitamin-b12", "folate" -> listOf(MedicalSourceID.abimLabReferenceRanges)
        "hs-crp" -> listOf(MedicalSourceID.pearson2003Crp)
        "creatinine", "egfr" -> listOf(MedicalSourceID.kdigo2012Ckd)
        "hemoglobin", "hematocrit" -> listOf(MedicalSourceID.who2024Haemoglobin)
        "alt", "ast", "ggt", "sodium", "potassium", "wbc", "platelets" -> listOf(MedicalSourceID.abimLabReferenceRanges)
        else -> listOf(MedicalSourceID.abimLabReferenceRanges)
    }

private fun mentalHealthSources(instrument: String): List<MedicalSourceID> =
    when (instrument) {
        "PHQ9" -> listOf(MedicalSourceID.kroenke2001Phq9)
        "GAD7" -> listOf(MedicalSourceID.spitzer2006Gad7)
        "WHO5" -> listOf(MedicalSourceID.topp2015Who5)
        "SCI" -> listOf(MedicalSourceID.espie2014Sci)
        else -> emptyList()
    }

private fun personalRecordSources(kind: MetricKind): List<MedicalSourceID> =
    when (kind) {
        MetricKind.restingHeartRate -> listOf(MedicalSourceID.cdcNhanes, MedicalSourceID.aha2024Rhr)
        MetricKind.bloodPressure -> listOf(MedicalSourceID.accAha2017Bp, MedicalSourceID.esh2023Hypertension)
        MetricKind.bodyFat -> listOf(MedicalSourceID.aceBodyFatStandards)
        MetricKind.spo2 -> listOf(MedicalSourceID.statpearlsPulseOx)
        MetricKind.bmi -> listOf(MedicalSourceID.who2000Bmi)
        MetricKind.steps -> listOf(MedicalSourceID.tudorLocke2011Steps, MedicalSourceID.cdcNhanes)
        MetricKind.sleep -> listOf(MedicalSourceID.hirshkowitz2015NsfSleep, MedicalSourceID.cdc2024Sleep)
        else -> MedicalSourceCatalog.sourcesForMetric(kind)
    }

/** The paragraph that says how something is worked out, null where a topic has references only. */
fun MedicalSourceCatalog.methodologyKey(topic: MedicalSourceTopic): String? =
    when (topic) {
        MedicalSourceTopic.Correlations -> "sources.method.correlations"
        is MedicalSourceTopic.Metric -> when {
            // The notification has no typical range the text about a metric could mean.
            topic.kind == MetricKind.hypertensionEvent -> "sources.method.hypertensionNotification"
            sourcesForMetric(topic.kind).isEmpty() -> null
            else -> "sources.method.metricExplainer"
        }
        MedicalSourceTopic.AiAssistant -> "sources.method.aiAssistant"
        MedicalSourceTopic.PulsePressureMAP -> "sources.method.pulsePressureMAP"
        MedicalSourceTopic.BloodPressureClassification -> "sources.method.bpClassification"
        MedicalSourceTopic.HomeBloodPressure -> null
        MedicalSourceTopic.Bmi -> "sources.method.bmi"
        is MedicalSourceTopic.DerivedScore -> "sources.method.derivedScores"
        MedicalSourceTopic.HealthStatus -> "sources.method.healthStatus"
        MedicalSourceTopic.Breathing -> "sources.method.breathing"
        MedicalSourceTopic.EcgRhythm -> "sources.method.ecgRhythm"
        MedicalSourceTopic.SleepRhythm -> "sources.method.sleepRhythm"
        MedicalSourceTopic.HealthScore -> "sources.method.healthScore"
        MedicalSourceTopic.RangeBands -> "sources.method.rangeBands"
        MedicalSourceTopic.MedicationCompliance -> "sources.method.medicationCompliance"
        is MedicalSourceTopic.Glp1Pharmacokinetics -> "sources.method.glp1PK"
        is MedicalSourceTopic.Titration -> "sources.method.titration"
        MedicalSourceTopic.InjectionRotation -> "sources.method.injectionRotation"
        MedicalSourceTopic.GlucoseTargets -> "sources.method.glucoseTargets"
        is MedicalSourceTopic.LabBiomarker -> "sources.method.labBiomarker"
        MedicalSourceTopic.LabReferenceRanges -> "sources.method.labReferenceRanges"
        is MedicalSourceTopic.MentalHealth -> "sources.method.mentalHealth"
        is MedicalSourceTopic.PersonalRecords -> "sources.method.personalRecords"
        MedicalSourceTopic.Nutrition -> "sources.method.nutrition"
        MedicalSourceTopic.Cycle -> "sources.method.cycle"
        MedicalSourceTopic.Mood -> "sources.method.mood"
        MedicalSourceTopic.IllnessRecovery -> "sources.method.illnessRecovery"
        MedicalSourceTopic.Vorsorge -> "sources.method.vorsorge"
        MedicalSourceTopic.Seizures -> "sources.method.seizures"
    }

/** Every method with its title, for the page that lists them all. */
val MedicalSourceCatalog.allMethodologyKeys: List<Pair<String, String>>
    get() = listOf(
        "sources.methodTitle.correlations" to "sources.method.correlations",
        "sources.methodTitle.healthScore" to "sources.method.healthScore",
        "sources.methodTitle.derivedScores" to "sources.method.derivedScores",
        "sources.methodTitle.rangeBands" to "sources.method.rangeBands",
        "sources.methodTitle.metricExplainer" to "sources.method.metricExplainer",
        "sources.methodTitle.bpClassification" to "sources.method.bpClassification",
        "sources.methodTitle.pulsePressureMAP" to "sources.method.pulsePressureMAP",
        "sources.methodTitle.bmi" to "sources.method.bmi",
        "sources.methodTitle.healthStatus" to "sources.method.healthStatus",
        "sources.methodTitle.sleepRhythm" to "sources.method.sleepRhythm",
        "sources.methodTitle.breathing" to "sources.method.breathing",
        "sources.methodTitle.ecgRhythm" to "sources.method.ecgRhythm",
        "sources.methodTitle.hypertensionNotification" to "sources.method.hypertensionNotification",
        "sources.methodTitle.medicationCompliance" to "sources.method.medicationCompliance",
        "sources.methodTitle.glp1PK" to "sources.method.glp1PK",
        "sources.methodTitle.titration" to "sources.method.titration",
        "sources.methodTitle.injectionRotation" to "sources.method.injectionRotation",
        "sources.methodTitle.glucoseTargets" to "sources.method.glucoseTargets",
        "sources.methodTitle.labBiomarker" to "sources.method.labBiomarker",
        "sources.methodTitle.labReferenceRanges" to "sources.method.labReferenceRanges",
        "sources.methodTitle.mentalHealth" to "sources.method.mentalHealth",
        "sources.methodTitle.personalRecords" to "sources.method.personalRecords",
        "sources.methodTitle.nutrition" to "sources.method.nutrition",
        "sources.methodTitle.cycle" to "sources.method.cycle",
        "sources.methodTitle.mood" to "sources.method.mood",
        "sources.methodTitle.illnessRecovery" to "sources.method.illnessRecovery",
        "sources.methodTitle.aiAssistant" to "sources.method.aiAssistant",
        "sources.methodTitle.vorsorge" to "sources.method.vorsorge",
        "sources.methodTitle.seizures" to "sources.method.seizures",
    )
