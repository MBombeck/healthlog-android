package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** An area the health score is built from. A server may know one this app does not. Swift declares it in `HealthScore.swift`. */
sealed interface HealthScorePillar {
    data object BloodPressure : HealthScorePillar
    data object Glycaemia : HealthScorePillar
    data object Activity : HealthScorePillar
    data object Sleep : HealthScorePillar
    data object Adiposity : HealthScorePillar
    data object Wellbeing : HealthScorePillar
    data object Fitness : HealthScorePillar
    data object Lipids : HealthScorePillar
    data class Unknown(val raw: String) : HealthScorePillar

    val rawValue: String
        get() = when (this) {
            BloodPressure -> "BLOOD_PRESSURE"
            Glycaemia -> "GLYCAEMIA"
            Activity -> "ACTIVITY"
            Sleep -> "SLEEP"
            Adiposity -> "ADIPOSITY"
            Wellbeing -> "WELLBEING"
            Fitness -> "FITNESS"
            Lipids -> "LIPIDS"
            is Unknown -> raw
        }

    companion object {
        val known: List<HealthScorePillar> = listOf(BloodPressure, Glycaemia, Activity, Sleep, Adiposity, Wellbeing, Lipids)

        /** Still in older answers, no longer offered. */
        val retired: Set<HealthScorePillar> = setOf(Fitness)

        fun of(rawValue: String): HealthScorePillar = (known + retired).firstOrNull { it.rawValue == rawValue } ?: Unknown(rawValue)
    }
}

/** Which pillars count for this account. */
@Serializable(with = HealthScoreConfig.Serializer::class)
data class HealthScoreConfig(
    val pillars: List<HealthScorePillar>,
    val excludedPillars: List<HealthScorePillar>,
    val hasSelection: Boolean,
    val version: Int,
    val changedAt: String? = null,
    val updatedAt: String? = null,
) {
    internal object Serializer : HandWrittenCodable<HealthScoreConfig>("HealthScoreConfig") {
        override fun init(c: KeyedDecodingContainer) = HealthScoreConfig(
            pillars = c.decodeIfPresent<List<String>>("pillars").orEmpty().map(HealthScorePillar::of),
            excludedPillars = c.decodeIfPresent<List<String>>("excludedPillars").orEmpty().map(HealthScorePillar::of),
            hasSelection = tryOrNull { c.decodeIfPresent<Boolean>("hasSelection") } ?: false,
            version = tryOrNull { c.decodeIfPresent<Int>("version") } ?: 0,
            changedAt = tryOrNull { c.decodeIfPresent<String>("changedAt") },
            updatedAt = tryOrNull { c.decodeIfPresent<String>("updatedAt") },
        )
    }
}

@Serializable
data class HealthScoreConfigPatchDTO(val pillars: List<String>) {
    companion object {
        fun of(pillars: List<HealthScorePillar>) = HealthScoreConfigPatchDTO(pillars.map { it.rawValue })
    }
}

/** Why a selection makes no score. */
sealed interface HealthScoreBreadthReason {
    data object NoPillarsSelected : HealthScoreBreadthReason
    data object ThreeDomainsRequired : HealthScoreBreadthReason
    data object MeasuredPhysiologicalDomainRequired : HealthScoreBreadthReason
    data class Unknown(val raw: String) : HealthScoreBreadthReason

    val rawValue: String
        get() = when (this) {
            NoPillarsSelected -> "no_pillars_selected"
            ThreeDomainsRequired -> "three_domains_required"
            MeasuredPhysiologicalDomainRequired -> "measured_physiological_domain_required"
            is Unknown -> raw
        }

    companion object {
        fun of(rawValue: String): HealthScoreBreadthReason =
            listOf(NoPillarsSelected, ThreeDomainsRequired, MeasuredPhysiologicalDomainRequired).firstOrNull { it.rawValue == rawValue } ?: Unknown(rawValue)
    }
}

/** The codes with which the server refuses a selection for the health score. */
object HealthScoreConfigErrorCode {
    const val tooNarrow = "health_score_config.too_narrow"
    const val invalid = "health_score_config.invalid"
}
