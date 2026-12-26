package dev.healthlog.android.screens.illness

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.calendarDate
import dev.healthlog.android.designsystem.instantDate
import dev.healthlog.android.models.ServerName
import dev.healthlog.android.models.displayName
import dev.healthlog.android.models.illness.IllnessCorrelationValue
import dev.healthlog.android.models.illness.IllnessDayLogDTO
import dev.healthlog.android.models.illness.IllnessEpisodeDTO
import dev.healthlog.android.models.illness.IllnessLifecycle
import dev.healthlog.android.models.illness.IllnessRedFlag
import dev.healthlog.android.models.illness.IllnessSymptom
import dev.healthlog.android.models.illness.IllnessSymptomCatalog
import dev.healthlog.android.models.illness.IllnessType
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.iso8601WithFractionalOrDayKey
import dev.healthlog.android.util.localized

/** An episode and the ones that belong to it. */
data class IllnessEpisodeGroup(val parent: IllnessEpisodeDTO, val children: List<IllnessEpisodeDTO>) {
    val id: String get() = parent.id
}

object IllnessPresentation {
    /** Keeps the order of the server. A child stands under its parent only when both run or both are over. */
    fun groupEpisodes(episodes: List<IllnessEpisodeDTO>): List<IllnessEpisodeGroup> {
        val byID = episodes.associateBy { it.id }
        val childrenByParent = mutableMapOf<String, MutableList<IllnessEpisodeDTO>>()
        val parents = mutableListOf<IllnessEpisodeDTO>()
        for (episode in episodes) {
            val parent = episode.parentConditionId?.let(byID::get)
            if (parent != null && parent.isActive == episode.isActive) {
                childrenByParent.getOrPut(parent.id) { mutableListOf() } += episode
            } else {
                parents += episode
            }
        }
        return parents.map { IllnessEpisodeGroup(it, childrenByParent[it.id].orEmpty()) }
    }

    fun impactLabel(`for`: Int): String? = when (`for`) {
        0 -> localized("illness.daylog.impact.0")
        1 -> localized("illness.daylog.impact.1")
        2 -> localized("illness.daylog.impact.2")
        3 -> localized("illness.daylog.impact.3")
        else -> null
    }

    /** None of the blocks the page draws has anything to say. */
    fun isSettled(value: IllnessCorrelationValue): Boolean =
        value.recoveryGapDays == null && value.redFlags.isEmpty() && value.preOnset.isEmpty() && value.nadir.isEmpty() && value.returns.isEmpty()
}

/** What one row of the journal says. */
data class IllnessEpisodeRowContent(
    val title: String,
    val detail: String?,
    val status: String,
    val symbol: String,
    /** The whole row for a screen reader. */
    val spoken: String,
) {
    companion object {
        operator fun invoke(episode: IllnessEpisodeDTO, childCount: Int = 0): IllnessEpisodeRowContent {
            val span = span(of = episode)
            val flares = if (childCount > 0) localized("illness.journal.children.count", childCount) else null
            val note = if (episode.note.isNullOrEmpty()) null else localized("Note")
            return IllnessEpisodeRowContent(
                title = episode.label,
                detail = HLRowDetail.joined(listOf(episode.type.localizedLabel, span, flares, note)),
                status = episode.lifecycle.localizedLabel,
                symbol = episode.type.icon,
                spoken = localized("illness.row.a11y", episode.label, episode.type.localizedLabel, span),
            )
        }

        /** "Since 3 Nov 2026" while it runs, from and to once it is over. */
        fun span(of: IllnessEpisodeDTO): String {
            val resolvedAt = of.resolvedAt
            if (!resolvedAt.isNullOrEmpty()) {
                return localized("illness.journal.onsetResolved", IllnessDateFormat.mediumDate(of.onsetAt), IllnessDateFormat.mediumDate(resolvedAt))
            }
            return localized("illness.journal.onsetActive", IllnessDateFormat.mediumDate(of.onsetAt))
        }
    }
}

/** What one logged day says: the date, then symptoms and note, and the impact as the status. */
data class IllnessDayLogRowContent(val title: String, val detail: String?, val impact: String?) {
    companion object {
        operator fun invoke(log: IllnessDayLogDTO) = IllnessDayLogRowContent(
            title = IllnessDateFormat.mediumDate(log.date),
            detail = HLRowDetail.joined(log.symptoms.map(::symptomLabel) + log.note),
            impact = log.functionalImpact?.let { IllnessPresentation.impactLabel(it) ?: "$it" },
        )

        /** The name from the catalogue, with the grade where one was given. The person logged it, so one this build cannot name stays readable. */
        fun symptomLabel(symptom: IllnessSymptom): String {
            val base = IllnessSymptomCatalog.entry(symptom.key)?.let { localized(it.labelKey) } ?: ServerName.readable(symptom.key)
            return symptom.severity?.let { "$base ($it)" } ?: base
        }
    }
}

val IllnessType.localizedLabel: String
    get() = localized(
        when (this) {
            IllnessType.infection -> "illness.type.infection"
            IllnessType.allergy -> "illness.type.allergy"
            IllnessType.injury -> "illness.type.injury"
            IllnessType.mentalHealth -> "illness.type.mentalHealth"
            IllnessType.autoimmune -> "illness.type.autoimmune"
            IllnessType.chronic -> "illness.type.chronic"
            IllnessType.other -> "illness.type.other"
        },
    )

val IllnessType.icon: String
    get() = when (this) {
        IllnessType.infection -> "allergens"
        IllnessType.allergy -> "wind"
        IllnessType.injury -> "bandage"
        IllnessType.mentalHealth -> "brain.head.profile"
        IllnessType.autoimmune -> "shield.lefthalf.filled"
        IllnessType.chronic -> "calendar.badge.clock"
        IllnessType.other -> "cross.case"
    }

val IllnessLifecycle.localizedLabel: String
    get() = localized(
        when (this) {
            IllnessLifecycle.acute -> "illness.lifecycle.acute"
            IllnessLifecycle.chronicOngoing -> "illness.lifecycle.chronicOngoing"
            IllnessLifecycle.recurring -> "illness.lifecycle.recurring"
            IllnessLifecycle.flare -> "illness.lifecycle.flare"
            IllnessLifecycle.unknown -> "illness.lifecycle.unknown"
        },
    )

val IllnessLifecycle.allowsParent: Boolean
    get() = this == IllnessLifecycle.flare || this == IllnessLifecycle.recurring

/** The parent an edit sends. It always goes along, so an unknown course must hand back what is stored. */
fun IllnessLifecycle.parentForPatch(chosen: String?, stored: String?): String? =
    if (allowsParent) chosen else stored.takeIf { this == IllnessLifecycle.unknown }

object IllnessVitalLabel {
    /** The name of a value of the server. Null for one this build cannot name, whose row is left out. */
    fun label(`for`: String): String? = keys[`for`.uppercase()]?.let { localized(it) } ?: ServerName.kind(`for`)?.displayName

    private val keys = mapOf(
        "RESTING_HEART_RATE" to "illness.vital.restingHeartRate", "RHR" to "illness.vital.restingHeartRate",
        "RESPIRATORY_RATE" to "illness.vital.respiratoryRate",
        "BODY_TEMPERATURE" to "illness.vital.temperature", "TEMPERATURE" to "illness.vital.temperature",
        "HEART_RATE_VARIABILITY" to "illness.vital.hrv", "HRV" to "illness.vital.hrv",
        "OXYGEN_SATURATION" to "illness.vital.spo2", "SPO2" to "illness.vital.spo2",
        "FUNCTIONAL_IMPACT" to "illness.vital.functionalImpact",
        "HRV_RMSSD" to "illness.vital.hrvRmssd",
        "RECOVERY_SCORE" to "illness.vital.recovery",
        "BLOOD_PRESSURE_SYS" to "illness.vital.bloodPressureSys",
        "BLOOD_PRESSURE_DIA" to "illness.vital.bloodPressureDia",
        "PULSE" to "illness.vital.pulse",
        "WEIGHT" to "illness.vital.weight",
    )
}

val IllnessRedFlag.localizedHeadline: String
    get() = when (reason) {
        "sustained_low_spo2" -> localized("illness.redflag.sustainedLowSpo2")
        "sustained_fever" -> localized("illness.redflag.sustainedFever")
        else -> localized("illness.redflag.generic")
    }

/** Type and course of an episode. Never a colour that judges. */
@Composable
fun IllnessNeutralBadge(title: String, modifier: Modifier = Modifier, icon: String? = null, tone: HLBadge.Tone = HLBadge.Tone.neutral) =
    HLBadge(title, modifier, icon = icon, tone = tone)

object IllnessDateFormat {
    /** A plain day is the same day everywhere, a moment is the day it has here. */
    fun mediumDate(raw: String, calendar: Calendar = Calendar.current): String {
        if (raw.length == 10) return HLDateFormat.calendarDate(raw, calendar = calendar)
        return iso8601WithFractionalOrDayKey(raw)?.let { HLDateFormat.instantDate(it, calendar = calendar) } ?: raw
    }

    fun mediumDateTime(raw: String): String = iso8601WithFractionalOrDayKey(raw)?.let { HLDateFormat.dateTime(it, HLDateFormat.Style.abbreviated) } ?: raw
}
// omitted: shownEpisodes: the order of the list beside its page on an iPad
// omitted: IllnessDeleteConfirmation, candidate, request, cancel, confirm: HLDeleteAction asks; nothing on iOS uses this type any more
