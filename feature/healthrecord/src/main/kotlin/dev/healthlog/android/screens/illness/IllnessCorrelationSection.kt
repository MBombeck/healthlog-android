package dev.healthlog.android.screens.illness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLabel
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLCardStyle
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.displayValue
import dev.healthlog.android.models.illness.IllnessCorrelationDTO
import dev.healthlog.android.models.illness.IllnessCorrelationValue
import dev.healthlog.android.models.illness.IllnessDerivedStatus
import dev.healthlog.android.models.illness.IllnessDeviationDirection
import dev.healthlog.android.models.illness.IllnessRedFlag
import dev.healthlog.android.models.illness.IllnessSleepContext
import dev.healthlog.android.models.illness.IllnessVitalDeviation
import dev.healthlog.android.models.illness.IllnessVitalReturn
import dev.healthlog.android.util.localized
import kotlin.math.abs

object IllnessCorrelationSection {
    /** With a sign: above the usual a plus, below it a minus. Without a known direction neither. */
    fun deviationValue(dev: IllnessVitalDeviation): String {
        val magnitude = HLValueFormat.number(abs(dev.deviationSd), fractionDigits = 0..1)
        return when (dev.direction) {
            IllnessDeviationDirection.above -> "+$magnitude"
            IllnessDeviationDirection.below -> "−$magnitude"
            IllnessDeviationDirection.unknown -> magnitude
        }
    }

    /** Null while the value is not back. */
    fun returnDay(ret: IllnessVitalReturn): String? = ret.returnedDay?.ifEmpty { null }?.let { IllnessDateFormat.mediumDate(it) }

    /** How long after feeling better it took, or that it is not back yet. */
    fun returnDetail(ret: IllnessVitalReturn): String {
        if (ret.returnedDay.isNullOrEmpty()) return localized("illness.correlation.returns.notYet")
        val gap = ret.gapDays ?: return ""
        return localized("illness.correlation.returns.after", HLValueFormat.number(gap, fractionDigits = 0..1))
    }
}

/** What the server found around one episode. It looks back and says nothing about what will come. */
@Composable
fun IllnessCorrelationSection(correlation: IllnessCorrelationDTO?, isLoading: Boolean, units: UnitPreferences) {
    val okValue = correlation?.takeIf { it.status == IllnessDerivedStatus.ok }?.value
    if (okValue == null && !(isLoading && correlation == null)) return
    // The method behind the gap and the flags is named once for all the cards below.
    HLSectionHeader(localizedString("illness.correlation.title"), rank = HLSectionRank.area) { HLSourcesLink(MedicalSourceTopic.IllnessRecovery) }
    if (okValue != null) {
        OkContent(okValue, units)
    } else {
        HLCard(style = HLCardStyle.outline) {
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                ProgressView(controlSize = ControlSize.small)
                Text(localizedString("illness.correlation.loading"), HLTextRole.emptyMessage)
            }
        }
    }
}

@Composable
private fun OkContent(value: IllnessCorrelationValue, units: UnitPreferences) {
    if (IllnessPresentation.isSettled(value)) {
        HLCard(style = HLCardStyle.outline) { HLEmptyNote(localizedString("illness.correlation.settled")) }
        return
    }
    value.recoveryGapDays?.let { RecoveryGapCard(it, value) }
    if (value.redFlags.isNotEmpty()) RedFlagsCard(value.redFlags, units)
    if (value.preOnset.isNotEmpty()) DeviationsCard(localizedString("illness.correlation.preOnset"), value.preOnset)
    if (value.nadir.isNotEmpty()) DeviationsCard(localizedString("illness.correlation.nadir"), value.nadir)
    if (value.returns.isNotEmpty()) ReturnsCard(value.returns)
}

@Composable
private fun RecoveryGapCard(gap: Double, value: IllnessCorrelationValue) = HLCard {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        HLCardLabel(localizedString("illness.correlation.recoveryGap.title"))
        Text(localizedString("illness.correlation.recoveryGap.value", HLValueFormat.number(gap, fractionDigits = 0..1)), HLTextRole.prose)
        // One line: what settled last, when the person felt better, and how they slept.
        val details = listOfNotNull(
            gapDriverText(value.gapDriverType),
            value.feltBetterDay?.ifEmpty { null }?.let { localizedString("illness.correlation.feltBetter", IllnessDateFormat.mediumDate(it)) },
            sleepContextText(value.sleepContext),
        )
        if (details.isNotEmpty()) Text(details.joinToString(" "), HLTextRole.rowSubtitle)
    }
}

/** A pattern in the person's own values. The line below points at a word with their doctor and tells nobody to seek care. */
@Composable
private fun RedFlagsCard(flags: List<IllnessRedFlag>, units: UnitPreferences) = HLCard {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        HLCardLabel(localizedString("illness.correlation.redFlags.title"))
        for (flag in flags) {
            key(flag.id) {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                    Text(flag.localizedHeadline, HLTextRole.rowTitle)
                    Text(redFlagDetail(flag, units), HLTextRole.rowSubtitle)
                }
            }
        }
        HLBadge(
            localizedString("illness.correlation.redFlags.seekCare"), icon = "exclamationmark.triangle", tone = HLBadge.Tone.warning, form = HLBadge.Form.text,
        )
    }
}

@Composable
private fun DeviationsCard(title: String, deviations: List<IllnessVitalDeviation>) = HLCard(title, layout = HLCardLayout.rows) {
    for (dev in deviations) {
        val label = IllnessVitalLabel.label(dev.type) ?: continue
        key(dev.id) {
            HLRow(
                label,
                detail = HLRowDetail.text(IllnessDateFormat.mediumDate(dev.day), localizedString("illness.correlation.deviation.unit")),
                value = IllnessCorrelationSection.deviationValue(dev),
            )
        }
    }
}

@Composable
private fun ReturnsCard(returns: List<IllnessVitalReturn>) = HLCard(localizedString("illness.correlation.returns.title"), layout = HLCardLayout.rows) {
    for (ret in returns) {
        val label = IllnessVitalLabel.label(ret.type) ?: continue
        key(ret.id) {
            HLRow(
                label,
                detail = IllnessCorrelationSection.returnDetail(ret).ifEmpty { null },
                value = IllnessCorrelationSection.returnDay(ret),
            )
        }
    }
}

/** The symptoms a person logged read on their own instead of in the sentence about a value. */
@Composable
private fun gapDriverText(type: String?): String? = when {
    type.isNullOrEmpty() -> null
    type.uppercase() == "FUNCTIONAL_IMPACT" -> localizedString("illness.correlation.recoveryGap.driver.symptom")
    else -> IllnessVitalLabel.label(type)?.let { localizedString("illness.correlation.recoveryGap.driver", it) }
}

@Composable
private fun sleepContextText(context: IllnessSleepContext?): String? {
    if (context == null || context.deltaMinutes == 0.0) return null
    val hours = HLValueFormat.number(abs(context.deltaMinutes) / 60, fractionDigits = 0..1)
    return localizedString(if (context.deltaMinutes > 0) "illness.correlation.sleepContext.more" else "illness.correlation.sleepContext.less", hours)
}

/** A temperature comes in °C and is read in the unit of the account. */
@Composable
private fun redFlagDetail(flag: IllnessRedFlag, units: UnitPreferences): String {
    val isTemperature = "TEMPERATURE" in flag.type.uppercase() || flag.reason == "sustained_fever"
    val worst = if (isTemperature) units.displayValue(flag.worstValue, MetricKind.bodyTemperature) else flag.worstValue
    return localizedString("illness.correlation.redFlags.detail %@ %lld", HLValueFormat.number(worst, fractionDigits = 0..1), flag.days)
}
