package dev.healthlog.android.screens.personalrecords

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLabel
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSourceRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceCatalog
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.medicalsources.sources
import dev.healthlog.android.models.MetricKind

/** Where the usual range of a comparison comes from. */
@Composable
fun BenchmarkSourceSheet(metricLabel: String, kind: MetricKind, band: RecordBenchmarkBand) = HLSheetScaffold(localizedString("benchmark.source.title")) {
    HLPage {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                Image("chart.bar.xaxis", font = Font.hlIcon(HLIconSize.lg), foregroundStyle = HLAccent.userBrandTint)
                HLCardLabel(localizedString("benchmark.source.eyebrow"))
            }
            Text(metricLabel, font = Font.hlTitle2)
        }
        HLCard {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                HLCardLabel(localizedString("benchmark.source.sourceTitle"))
                Text(band.sourceLabel, font = Font.hlBody)
                Row(Modifier.padding(top = HLSpace.xs), Arrangement.spacedBy(HLSpace.xs)) {
                    Text(localizedString("benchmark.source.typicalRange"), font = Font.hlCaption.weight(Font.Weight.semibold), foregroundStyle = HLText.secondary)
                    Text(band.formattedRange, font = Font.hlCaption.monospacedDigit())
                }
            }
        }
        val sources = MedicalSourceCatalog.sources(MedicalSourceTopic.PersonalRecords(kind))
        if (sources.isNotEmpty()) {
            HLCard(modifier = Modifier.testTag("benchmark.source.references")) {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                        Image("text.book.closed", font = Font.hlIcon(HLIconSize.rowAction), foregroundStyle = HLText.secondary)
                        HLCardLabel(localizedString("sources.sheet.referencesTitle"))
                    }
                    for (source in sources) HLSourceRow(source.name, source.year, source.caveatKey, source.url)
                }
            }
        }
    }
}

// inlined: Layout, navigationTitle, eyebrow, sourceTitle, typicalRangeLabel, header, sourceCard, referenceRangeRow, referencesCard: in the sheet
// inlined: onDismiss: HLSheetScaffold closes the sheet it stands in
