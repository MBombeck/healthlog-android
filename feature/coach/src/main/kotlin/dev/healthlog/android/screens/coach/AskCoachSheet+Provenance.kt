package dev.healthlog.android.screens.coach

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.models.displayName
import dev.healthlog.android.services.ai.CoachServerService
import dev.healthlog.android.models.ServerName

/** What an answer drew on: a chip for each metric and its span, then the values it names. */
@Composable
internal fun CoachProvenanceBody(provenance: CoachServerService.CoachProvenance) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
    val chips = CoachProvenanceBody.chips(`for` = provenance)
    if (chips.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = HLSpace.hair), Arrangement.spacedBy(HLSpace.xs)) {
            for (model in chips) key(model.id) { HLBadge(ProvenanceChip.title(model)) }
        }
    }
    val values = provenance.keyValues.orEmpty()
    if (values.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) { for (value in values) key(value.id) { KeyValueRow(value) } }
}

internal object CoachProvenanceBody {
    fun hasContent(provenance: CoachServerService.CoachProvenance): Boolean = chips(`for` = provenance).isNotEmpty() || !provenance.keyValues.isNullOrEmpty()

    /** A metric or a span without a name here has no chip. */
    fun chips(`for`: CoachServerService.CoachProvenance): List<ProvenanceChipModel> {
        if (`for`.metrics.isEmpty()) {
            return `for`.windows.filter { CoachProvenanceLabels.window(it) != null }.map { ProvenanceChipModel(metric = "", window = it, count = null) }
        }
        return `for`.metrics.filter { CoachProvenanceLabels.metric(it) != null }.map { ProvenanceChipModel(it, `for`.windows.firstOrNull(), `for`.counts?.get(it)) }
    }

    fun valueText(value: CoachServerService.CoachKeyValue): String = value.unit?.ifEmpty { null }?.let { "${value.value}\u00A0$it" } ?: value.value

    fun windowTail(value: CoachServerService.CoachKeyValue): String = value.window?.let(CoachProvenanceLabels::window)?.let { " ($it)" }.orEmpty()
}

@Composable
private fun KeyValueRow(value: CoachServerService.CoachKeyValue) = Text(
    buildAnnotatedString {
        append("${value.label}: ")
        withStyle(SpanStyle(HLText.primary)) { append(CoachProvenanceBody.valueText(value)) }
        append(CoachProvenanceBody.windowTail(value))
    },
    font = Font.hlFootnote, foregroundStyle = HLText.secondary,
)

/** The words of the contract behind one chip. */
internal data class ProvenanceChipModel(val metric: String, val window: String?, val count: Int?) {
    val id: String get() = "$metric|${window ?: "none"}"
}

internal object ProvenanceChip {
    fun title(model: ProvenanceChipModel): String = listOfNotNull(
        model.metric.ifEmpty { null }?.let(CoachProvenanceLabels::metric), model.window?.let(CoachProvenanceLabels::window), model.count?.let { "n=$it" },
    ).joinToString(", ")
}

internal object CoachProvenanceLabels {
    fun metric(word: String): String? = ServerName.catalog("insights.coach.metric.$word") ?: ServerName.kind(word)?.displayName

    fun window(word: String): String? = ServerName.catalog("insights.coach.window.$word")
}

// inlined: chipFlow, keyValueRow, metricToken, windowToken, primaryWindow: the parts above
