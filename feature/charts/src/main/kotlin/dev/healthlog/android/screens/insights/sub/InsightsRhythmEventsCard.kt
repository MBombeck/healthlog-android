package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowMetrics
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlContainerGap
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.RhythmEventsDTO
import dev.healthlog.android.models.displayName
import dev.healthlog.android.models.ServerName
import dev.healthlog.android.screens.mood.filter
import dev.healthlog.android.stores.SourcePriorityRow
import dev.healthlog.android.util.localized

/** The notices a watch raised by itself, on the overview of the insights. */
@Composable
fun InsightsRhythmEventsCard(events: List<RhythmEventsDTO.Event>) {
    val shown = events.filter(InsightsRhythmEventsCard::isNameable)
    if (shown.isEmpty()) return
    Column(Modifier.fillMaxWidth().testTag("insights.rhythmEvents"), verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
        HlContainerGap(HLLayout.cardGap) {
            HLSectionHeader(localizedString("Device health notifications"), rank = HLSectionRank.area)
            HLCard(null) {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                    for (event in shown) DeviceEventRow(event)
                    if (shown.any { it.type == "HYPERTENSION_EVENT" }) HypertensionNoticeNote()
                    DeviceEventsDisclaimer()
                    HLSourcesLink(MedicalSourceTopic.EcgRhythm)
                }
            }
        }
    }
}

object InsightsRhythmEventsCard {
    fun accessibilityLabel(label: String, verdict: String?, source: String?): String =
        listOfNotNull(label, verdict, source?.let { localized("Recorded by %@", it) }).joinToString(". ")

    fun eventLabel(`for`: String): String? = when (`for`) {
        "IRREGULAR_RHYTHM_NOTIFICATION" -> localized("Irregular rhythm notification")
        "HIGH_HEART_RATE_EVENT" -> localized("High heart rate notification")
        "LOW_HEART_RATE_EVENT" -> localized("Low heart rate notification")
        "WALKING_STEADINESS_EVENT" -> localized("Walking steadiness alert")
        "BREATHING_DISTURBANCE_EVENT" -> localized("Breathing disturbance during sleep")
        "HYPERTENSION_EVENT" -> localized("Hypertension notification")
        "LOW_CARDIO_FITNESS_EVENT" -> localized("Low cardio fitness notification")
        else -> ServerName.kind(`for`)?.displayName
    }

    /** An event of a newer server without any words here is left out, not shown as a code. */
    fun isNameable(event: RhythmEventsDTO.Event): Boolean = eventLabel(event.type) != null || verdictLabel(event.classification) != null

    fun verdictLabel(`for`: String?): String? = when (`for`) {
        "IRREGULAR" -> localized("Your device flagged a possible irregular rhythm.")
        "NOT_DETECTED" -> localized("Your device did not flag an irregular rhythm.")
        "INCONCLUSIVE" -> localized("Your device could not make a reading.")
        "LOW" -> localized("Your device flagged low walking steadiness.")
        "VERY_LOW" -> localized("Your device flagged very low walking steadiness.")
        "LOW_FITNESS" -> localized("Your device flagged low cardio fitness.")
        "FIRED" -> localized("Your device flagged this event.")
        else -> null
    }

    fun sourceLabel(`for`: String?, deviceType: String?): String? = when {
        !deviceType.isNullOrEmpty() -> deviceType
        `for`.isNullOrEmpty() || `for`.uppercase() in setOf("MANUAL", "IMPORT") -> null
        else -> SourcePriorityRow.localizedLabel(forSource = `for`)
    }

    fun symbol(`for`: String): String = when (`for`) {
        "HIGH_HEART_RATE_EVENT", "LOW_HEART_RATE_EVENT" -> "heart.fill"
        "WALKING_STEADINESS_EVENT" -> "figure.walk"
        "BREATHING_DISTURBANCE_EVENT" -> "wind"
        "HYPERTENSION_EVENT", "LOW_CARDIO_FITNESS_EVENT" -> "heart.text.square"
        else -> "waveform.path.ecg"
    }
}

/** One notice. On the page of its own metric the day leads, for the name stands in the heading. */
@Composable
fun DeviceEventRow(event: RhythmEventsDTO.Event, leadsWithDay: Boolean = false) {
    val ownLabel = InsightsRhythmEventsCard.eventLabel(event.type)
    val ownVerdict = InsightsRhythmEventsCard.verdictLabel(event.classification)
    val whenText = HLDateFormat.dateTime(event.occurredAt)
    val lead = if (leadsWithDay) whenText else ownLabel ?: ownVerdict.orEmpty()
    // The verdict that stands in for the name is not said twice.
    val verdict = if (ownLabel == null && !leadsWithDay) null else ownVerdict
    val source = InsightsRhythmEventsCard.sourceLabel(event.source, event.deviceType)
    val spoken = InsightsRhythmEventsCard.accessibilityLabel(lead, verdict, source)
    Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }, horizontalArrangement = Arrangement.spacedBy(HLRowMetrics.gap)) {
        HLRowGlyph(InsightsRhythmEventsCard.symbol(event.type))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HLRowMetrics.labelSpacing)) {
            Text(lead, HLTextRole.rowTitle)
            if (verdict != null) Text(verdict, HLTextRole.rowSubtitle, Modifier.testTag("insights.rhythmEvents.verdict"))
            val foot = if (leadsWithDay) source else listOfNotNull(whenText, source).joinToString(", ")
            if (foot != null) Text(foot, HLTextRole.footnote, Modifier.testTag("insights.rhythmEvents.source"))
        }
    }
}

@Composable
fun DeviceEventsDisclaimer() = Text(
    localizedString(
        "These are alerts your device produced using its own built-in detection. They are shown here for your awareness only. This is not a medical assessment by HealthLog, and HealthLog does not diagnose any condition. If a notification concerns you, talk to your doctor.",
    ),
    HLTextRole.note, Modifier.fillMaxWidth().testTag("insights.rhythmEvents.disclaimer"),
)
// inlined: footLine: DeviceEventRow, as one text that breaks where it must
// inlined: HLSpace.xs 0 of 1: day and source are one line of text
