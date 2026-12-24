package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.models.SleepRatingLevel
import dev.healthlog.android.stores.SyncAttention
import dev.healthlog.android.stores.SyncSlotGlyph
import dev.healthlog.android.util.HLClock

// Swift: HLPartsGallery, a page of its own. Here its sections are pages of HLBuildingBlockGallery, and the blocks the
// score pages, the start page and the coach are built of stand beside them.
// omitted: launchArgument, HLPartsGallery, address: see HLBuildingBlockGallery
// omitted: CoachBubble: comes with the coach

@Composable
internal fun heatmaps() {
    HLSectionHeader("Kalender in Punkten: 5, 12, 26, 53 Wochen")
    for (weeks in listOf(5, 12, 26, 53)) {
        HLCard {
            HLHeatmapGrid(weeks, firstWeekday = 2) { row, column ->
                val steps = listOf(HLChartTints.seriesLow, HLChartTints.seriesMid, HLChartTints.series)
                if ((row + column) % 3 == 0) HLHeatmapEmptyMark() else Box(Modifier.fillMaxSize().background(steps[(row * column) % 3], Circle))
            }
        }
    }
    HLSectionHeader("Legenden")
    HLCard {
        HLChartLegend(
            listOf(
                HLChartLegend.Item(HLChartLegend.Mark.Line(HLChartTints.series), "Verlauf"),
                HLChartLegend.Item(HLChartLegend.Mark.Dashed(HLChartTints.seriesMid), "Dosis geändert"),
                HLChartLegend.Item(HLChartLegend.Mark.Area(HLChartTints.seriesLow), "Tiefschlaf"),
                HLChartLegend.Item(HLChartLegend.Mark.Point(HLColor.statusWarn), "Neuester Wert"),
            ),
        )
    }
    HLCard { HLChartScaleLegend("Schlecht", "Sehr gut", listOf(HLChartTints.seriesLow, HLChartTints.seriesMid, HLChartTints.series)) }
    HLCard {
        HLChartLegend(
            listOf(
                HLChartLegend.Item(HLChartLegend.Mark.Area(HLChartTints.series), "Tief", "1 Std. 12 Min."),
                HLChartLegend.Item(HLChartLegend.Mark.Area(HLChartTints.seriesLow), "Kern", "4 Std. 3 Min."),
            ),
            arrangement = HLChartLegend.Arrangement.Rows,
        )
    }
}

@Composable
internal fun parts() {
    var note by remember { mutableStateOf("Kontrolle beim Hausarzt") }
    HLSectionHeader("Feld auf Platte, Fläche in der Karte")
    HLCard {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            TextField("myserver.example.com", "", {}, Modifier.hlFieldPlate(), HLTextRole.fieldText.font, HLTextRole.fieldText.color)
            TextField("Notiz", note, { note = it }, Modifier.hlFieldPlate(), HLTextRole.fieldText.font, HLTextRole.fieldText.color)
            HLFactRow("Punkte", "120", Modifier.hlInsetPanel())
        }
    }
    HLSectionHeader("Kennzahlen mit Wort und Dauer")
    HLStatGrid(
        listOf(
            HLStatCell("Zeit im Bett", "7 Std. 48 Min."),
            HLStatCell("Schlafenszeit", "23:12"),
            HLStatCell("Wach", "24 Min."),
            HLStatCell("Üblich", "4.200", "Schritte", "3.100 bis 5.200"),
        ),
        minimumCellWidth = HLLayout.statCellWideMinWidth,
    )
    HLSectionHeader("Beschriftung eines Menüs")
    HLCard {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            Menu({ Button("Weihnachten") {} }) { HLMenuLabel("Weihnachten", keepsOneLine = true) }
            Menu({ Button("Gut") {} }) { HLMenuLabel("Wirkung: noch nicht beurteilt") }
        }
    }
    HLSectionHeader("Lädt, kam nicht an")
    HLCard("Überblick") { HLBlockLoading(rows = 2) }
    HLCard("Verlauf") { HLBlockLoading(height = 120.dp) }
    HLCard("Verlauf") { HLBlockFailure {} }
}

@Composable
internal fun accesses() {
    val question = HLDeleteAction.confirmed("Zugriff beenden?") {}
    HLSectionHeader("Zugriffe: laufend, wird beendet, beendet, geladen, leer")
    HLCard(layout = HLCardLayout.rows) {
        HLAccessRow(
            "Kalender", "blocks.access.revoke", question, detail = "health:read, erstellt 12.11.2026, zuletzt benutzt 20.12.2026",
            status = HLRowStatus("Darf auch schreiben", "square.and.pencil", HLBadge.Tone.warning), edit = HLRowEdit("Umbenennen") {},
        )
        HLAccessRow("Safari auf dem Mac", "blocks.access.revoking", question, detail = "Berlin, vor 2 Stunden", isRevoking = true)
        HLAccessRow("Alter Schlüssel", "blocks.access.ended", revoke = null, detail = "erstellt 03.02.2026", status = HLRowStatus("Widerrufen"))
    }
    for (isLoading in listOf(true, false)) {
        HLCard(layout = HLCardLayout.rows) {
            HLAccessList(emptyList<String>(), { it }, isLoading, localizedString("No active API tokens."), "blocks.access.empty") {}
        }
    }
    HLSectionHeader("Zeile mit Wischen und Menü")
    HLCard(layout = HLCardLayout.rows) {
        HlRowActions(HLDeleteAction.confirmed("Eintrag löschen?") {}, HLRowEdit(localizedString("Edit")) {}, HLRowShare.text("https://example.com")) { row -> HLRow("Tetanus", row, detail = "12.11.2026") }
        HlSwipeActions(leading = HLSwipeAction("Genommen", "checkmark", keepsRow = true) {}, trailing = HLSwipeAction("Später", "clock", keepsRow = true) {}) { row -> HLRow("Ramipril 5 mg", row, detail = "Fällig um 08:00") }
    }
}

@Composable
internal fun rings() {
    HLSectionHeader("Ring ohne Wort")
    HLCard {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.lg, Alignment.CenterHorizontally)) {
            HLScoreRing(0.72, 96.dp, value = "72", accessibilityLabel = "Gesundheitsscore 72")
            HLScoreRing(0.4, 96.dp, value = "+4", accessibilityLabel = "Plus 4 Punkte")
        }
    }
    HLSectionHeader("Reihe der Ringe: drei und fünf")
    HLCard { ringBand(3) }
    HLCard { ringBand(5) }
    HLSectionHeader("Bogen, Stufen, klein, Einnahmen")
    HLCard {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            HLScoreRing(0.62, 88.dp, value = "42.1", label = "ml/kg/min", arcDegrees = 220.0, ticks = listOf(0.33, 0.66))
            HLScoreRing(1.0, 88.dp, value = "78", tone = HLScoreRingTone.Band(HLScoreBand.fair), segments = listOf(0.55, 0.20, 0.18, 0.07))
            HLScoreRing(0.6, 24.dp, compact = true)
            HLRing(1.0, 88.dp, label = "heute", value = "11/11", accessibilityLabel = "Einnahmen heute")
        }
    }
}

private class RingSpecimen(val name: String, val score: Int?, val tone: HLScoreRingTone)

@Composable
private fun ringBand(count: Int) {
    val specimens = listOf(
        RingSpecimen("Bereitschaft", 84, HLScoreRingTone.Band(HLScoreBand.good)),
        RingSpecimen("Schlaf", 58, HLScoreRingTone.Band(HLScoreBand.fair)),
        RingSpecimen("Erholung", 31, HLScoreRingTone.Band(HLScoreBand.low)),
        RingSpecimen("Belastung", 81, HLScoreRingTone.NotToday),
        RingSpecimen("Stress", 100, HLScoreRingTone.Neutral),
    )
    HLScoreRingBand(specimens.take(count), { it.name }, narrowestTile = HLScoreRingLockup.tileDiameter) { specimen ->
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm), horizontalAlignment = Alignment.CenterHorizontally) {
            HLScoreRingLockup((specimen.score ?: 0) / 100.0, specimen.score?.toString(), specimen.tone, "${specimen.name} ${specimen.score}")
            Text(specimen.name, HLTextRole.tileLabel, Modifier.clearAndSetSemantics {}, lineLimit = 1, minimumScaleFactor = 0.8f)
        }
    }
}

@Composable
internal fun tileHeads() {
    HLSectionHeader("Kachelkopf")
    HLAdaptiveGrid(HLTileRole.metric, maximumColumns = 2, evenColumns = true) {
        tile("waveform.path.ecg", "Herzfrequenzvariabilität", "48 ms", listOf(41.0, 44.0, 39.0, 48.0, 46.0, 48.0))
        tile("figure.walk", "Schritte", "8.412", listOf(8412.0))
    }
    HLEmptyValuesRow(listOf("Körperfett", "VO₂max", "Knochenmasse", "Atemfrequenz", "Größe")) {}
    HLSectionHeader("Karte der Startseite")
    HLCard {
        HLHomeCardStack("Heute zu tun") {
            Column(verticalArrangement = Arrangement.spacedBy(HLLayout.homeRowSpacing)) {
                for ((title, meta, second) in listOf(Triple("Ramipril 5 mg", "Fällig seit 08:00", "Später"), Triple("Blutdruck", "Zuletzt vor 3 Tagen", null))) {
                    HLAdaptiveStack(spacing = HLAskRowBudget.pairGap) { row ->
                        HLHomeRowLabels(title, meta, if (row == null) Modifier else with(row) { Modifier.weight(1f) })
                        HLCompactActionPair(if (second == null) "Messen" else "Nehmen", second, {}, {}, sharesWidth = row == null, subject = title)
                    }
                }
            }
        }
    }
    HLSectionHeader("Drei gleiche Aktionen")
    HLCard {
        HLButtonRow(size = HLButtonRowSize.small) { for (amount in listOf(250, 500, 750)) HLButton("+$amount ml", variant = HLButton.Variant.secondary) {} }
    }
    HLSectionHeader("Sync-Platz neben dem Bild")
    HLCard {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
            for (glyph in listOf(
                SyncSlotGlyph.Done, SyncSlotGlyph.Attention(SyncAttention.FailedWrites(2)), SyncSlotGlyph.Attention(SyncAttention.Failed),
                SyncSlotGlyph.Attention(SyncAttention.Queued(1)), SyncSlotGlyph.Attention(SyncAttention.Stale(HLClock.now())),
            )) HLSyncActivityGlyph(glyph) {}
        }
    }
}

@Composable
private fun tile(icon: String, title: String, value: String, values: List<Double>) = HLCard {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        HLTileHeaderRow(icon, title) { Image("arrow.up", Modifier.clearAndSetSemantics {}, Font.hlCaption, HLText.secondary) }
        Text(value, font = Font.hlTitle3, foregroundStyle = HLText.primary)
        HLTileSparkline(values)
    }
}

@Composable
internal fun readings() {
    var draft by remember { mutableStateOf("") }
    var night by remember { mutableStateOf<SleepRatingLevel?>(SleepRatingLevel.good) }
    HLSectionHeader("Letzter Wert")
    HLReadingHero(
        "128/82", unit = "mmHg", date = HLReadingHeroStyle.dateText(HLClock.now()),
        status = { HLBadge("Im Zielbereich", tone = HLBadge.Tone.success) },
        details = { HLFactRow("Referenz", "bis 135/85") },
    )
    HLReadingHero(null, date = "Noch kein Wert")
    HLSectionHeader("Text vom Server")
    HLCard {
        HLProseBlock(
            "Dein Blutdruck lag in den letzten vier Wochen meist im Zielbereich. An Tagen mit wenig Schlaf war der obere Wert im Schnitt sechs Punkte höher. " +
                "Die Werte am Abend schwanken stärker als die am Morgen, vor allem an den Wochenenden.",
        )
    }
    HLSectionHeader("Wie war die Nacht?")
    HLCard { HLSleepRatingFaces(night) { night = it } }
    HLSectionHeader("Kleine Linien und Balken")
    HLCard {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
            Box(Modifier.height(HLChartStyle.heightCompact)) { HLSparkline(listOf(70.0, 71.2, 70.8, 70.1, 69.5, 69.8, 69.2)) }
            Box(Modifier.height(HLChartStyle.heightCompact)) { HLSparkline(listOf(4500.0, 7200.0, 8100.0, 5400.0, 9300.0, 11200.0, 6800.0), mode = HLSparkline.Mode.bar) }
        }
    }
    HLSectionHeader("F9 Eingabezeile")
    HLComposerBar(draft, { draft = it }, "Frag etwas …", onSend = {})
    HLComposerBar("Wie war mein Schlaf?", {}, "Frag etwas …", identifier = "blocks.composer", onSend = {}) {
        Button({}, Modifier.spoken("Diktieren", isSelected = false)) { HLComposerDisc("mic.fill", HLComposerDisc.Style.quiet) }
    }
}
