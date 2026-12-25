package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Label
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.foregroundStyle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.sources
import dev.healthlog.android.models.SleepSession
import dev.healthlog.android.models.SleepSourceDiscrepancy
import dev.healthlog.android.screens.insights.SleepDurationFormat
import dev.healthlog.android.stores.SourcePriorityRow
import dev.healthlog.android.util.localized

/** Two devices tell the same night differently: what each one says. */
@Composable
fun SleepSourceDiscrepancyNote(session: SleepSession) {
    val discrepancy = session.sourceDiscrepancy?.takeIf { it.sources.isNotEmpty() } ?: return
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.xxs)) {
        Label(localizedString("sleep.sourceDiscrepancy.title"), "exclamationmark.triangle", font = HLTextRole.rowSubtitle.font, foregroundStyle = HLTextRole.rowSubtitle.color)
        Text(SleepSourceDiscrepancyNote.detail(discrepancy), font = Font.hlCaption2, foregroundStyle = HLText.secondary)
    }
}

object SleepSourceDiscrepancyNote {
    fun detail(discrepancy: SleepSourceDiscrepancy): String {
        val claims = discrepancy.sources.joinToString(", ") { bucket ->
            val name = bucket.deviceType?.takeIf { it.isNotEmpty() } ?: SourcePriorityRow.localizedLabel(forSource = bucket.source)
            "$name ${SleepDurationFormat.hoursMinutes(bucket.asleepMinutes)}"
        }
        if (discrepancy.deltaMinutes <= 0) return claims
        return localized("sleep.sourceDiscrepancy.detail %@ %@", claims, SleepDurationFormat.hoursMinutes(discrepancy.deltaMinutes))
    }
}
