package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import java.io.File
import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Every block takes the room SwiftUI gives it: the same specimens, laid out by
 * the Swift code (port/vectors/blocks.swift) and here.
 */
class HLBlockSizesTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private val page = 402.dp - HLLayout.pageMargin * 2
    private val row = page - HLLayout.cardInset * 2

    private class Block(val name: String, val width: Dp?, val content: @Composable () -> Unit)

    private fun at(width: Dp?, name: String, content: @Composable () -> Unit) = Block(name, width, content)

    private val overRange = HLRowStatus("Über Bereich", icon = "arrow.up", tone = HLBadge.Tone.warning)

    private val blocks = listOf(
        at(page, "button.primary") { HLButton("Verbinden") {} },
        at(page, "button.secondary") { HLButton("Jetzt synchronisieren", systemImage = "arrow.triangle.2.circlepath", variant = HLButton.Variant.secondary) {} },
        at(page, "button.long") { HLButton("Verbindung trennen und alle Daten auf diesem Gerät löschen", variant = HLButton.Variant.destructive) {} },
        at(page, "button.pair") { HLButtonPair({ HLButton("Sichern") {} }, { HLButton("Abbrechen", variant = HLButton.Variant.secondary) {} }) },
        at(page, "button.pair.stacked") {
            HLButtonPair({ HLButton("Verbindung trennen und Daten löschen") {} }, { HLButton("Abbrechen", variant = HLButton.Variant.secondary) {} })
        },
        at(row, "row.title") { HLRow("Magnesium") },
        at(row, "row.detail") { HLRow("Magnesium", detail = "Heute, Ziel 350 mg", value = "212 mg") },
        at(row, "row.long") {
            HLRow(
                "Befund Hausarztpraxis Dr. Mustermann, Blutbild und Urin",
                detail = "12.11.2026, PDF, 240 KB, Hausarzt, verknüpft mit dem Besuch vom 3. November",
            )
        },
        at(row, "row.status") { HLRow("INR", detail = "2 Werte", value = "1,3", status = overRange) },
        at(row, "row.chevron") {
            HLRow(
                "Benachrichtigungen",
                detail = "Medikamente",
                accessory = HLRowAccessory.Chevron,
                leading = { HLSettingsIconChip("bell.badge.fill", HLAccent.userBrandTint) },
            )
        },
        at(row, "row.history") { HLHistoryRow("Heute, 08:15", "128/82 mmHg", detail = "Apple Health") },
        at(row, "row.drill") { HLDrillRow("Alle Messungen anzeigen", count = 248) },
        at(row, "row.fact") { HLFactRow("Letzte Einnahme", "heute, 08:05") },
        at(row, "row.fact.wraps") { HLFactRow("Praxis", "Gemeinschaftspraxis Dr. med. Brandt") },
        at(row, "row.fact.stacks") { HLFactRow("Praxis oder Arzt", "Gemeinschaftspraxis Dr. med. Brandt-Lindemann und Kollegen") },
        at(row, "row.fact.detail") { HLFactRow("Arzt", "Dr. Brandt", detail = "Praxis am Markt") },
        at(row, "row.facts") {
            HLFactGroup {
                HLFactRow("Vorrat", "24 Stück")
                HLFactRow("Nächste", "08:00")
            }
        },
        at(row, "row.settings") { HLSettingsRow("server.rack", "Server", subtitle = "Version", trailing = { HLSettingsRowValueText("1.50.2") }) },
        at(row, "row.action") { HLSettingsActionRow(localizedString("Privacy policy"), HLSettingsActionRow.Presents.`external`, icon = "hand.raised") {} },
        at(row, "row.iconText") { HLIconTextRow("bell", "Die Erinnerung kommt zur geplanten Zeit und bleibt, bis du sie beantwortest.") },
        at(null, "value.row") { HLValueText(64.0, HLUnit.BeatsPerMinute) },
        at(null, "value.compact") { HLValueText(72.4, HLUnit.Kilograms, size = HLValueSize.compact) },
        at(null, "value.tile") { HLValueText(72.4, HLUnit.Kilograms, size = HLValueSize.tile) },
        at(null, "value.hero") { HLValueText(72.4, HLUnit.Kilograms, size = HLValueSize.hero) },
        at(null, "value.pair.hero") { HLValueText(128.0, 82.0, HLUnit.MillimetersOfMercury, size = HLValueSize.hero) },
        at(null, "rowValue") { HLRowValue("1,3 mg/L") },
        at(null, "rowValue.status") { HLRowValue("1,3", status = overRange) },
        at(null, "badge.capsule") { HLBadge("Im Bereich", icon = "checkmark", tone = HLBadge.Tone.success) },
        at(null, "badge.capsule.plain") { HLBadge("Im Bereich", tone = HLBadge.Tone.success) },
        at(null, "badge.text") { HLBadge("Im Bereich", icon = "checkmark", tone = HLBadge.Tone.success, form = HLBadge.Form.text) },
        at(null, "chip") { HLChip("Blutdruck", isSelected = false) {} },
        at(null, "chip.selected") { HLChip("Blutdruck", isSelected = true) {} },
        at(null, "glyph") { HLRowGlyph("figure.walk") },
        at(null, "iconChip") { HLSettingsIconChip("bell.badge.fill", HLAccent.userBrandTint) },
        at(page, "card.plain") { HLCard { Text("Ein Satz.", font = Font.hlBody) } },
        at(page, "card.rows") {
            HLCard(layout = HLCardLayout.rows) {
                HLRow("Magnesium", value = "212 mg")
                HLRow("Zink", detail = "Heute")
            }
        },
        at(page, "sectionHeader") { HLSectionHeader("Verlauf") },
        at(page, "sectionHeader.area") { HLSectionHeader("Verlauf", rank = HLSectionRank.area) },
        at(row, "compliance") { HLComplianceBar("30-Tage-Therapietreue", 92) },
        at(row, "statGrid") {
            HLStatGrid(listOf(HLStatCell("Min", "52", "bpm"), HLStatCell("Ø", "58,4", "bpm"), HLStatCell("Max", "66", "bpm"), HLStatCell("Median", "58", "bpm")))
        },
        at(row, "statGrid.long") {
            HLStatGrid(
                listOf(
                    HLStatCell("Ø Länge", "28", "Tage"), HLStatCell("Schwankung", "1", "Tage"),
                    HLStatCell("Ø Periode", "5", "Tage"), HLStatCell("Längster Zyklus im Jahr", "31", "Tage"),
                ),
            )
        },
        at(row, "tileActions") {
            HLTileActions(
                listOf(
                    HLTileActionItem(localizedString("med.card.action.taken"), icon = "checkmark") {},
                    HLTileActionItem(localizedString("med.card.action.skipped"), icon = "forward.end") {},
                ),
                subject = null,
            )
        },
        at(page, "linkButton") { HLLinkButton("Den Coach fragen", systemImage = "sparkles", alignment = HLLinkButton.Alignment.leading) {} },
        at(page, "emptyState") {
            HLEmptyState("figure.run", "Noch keine Workouts", message = "Workouts erscheinen hier, sobald Apple Watch oder Withings sie liefern.")
        },
        at(row, "emptyNote") { HLEmptyNote("Noch keine Einnahmen erfasst.") },
        at(page, "featureDisabled") { FeatureDisabledCard(reason = "Die KI-Auswertung ist auf diesem Server ausgeschaltet.") },
        at(page, "alarmBanner") { CriticalAlarmFailureBanner(listOf("Lisinopril", "Metformin")) {} },
        at(row, "cardLabel") { HLCardLabel("Verlauf") },
        at(null, "deleteIcon") { HLDeleteButton(HLDeleteButton.Form.icon, HLDeleteAction.undoable {}) },
        at(row, "deleteRow") { HLDeleteButton(HLDeleteButton.Form.row, HLDeleteAction.undoable {}) },
        at(row, "statGrid.words") {
            HLStatGrid(
                listOf(
                    HLStatCell("Zeit im Bett", "7 Std. 48 Min."), HLStatCell("Schlafenszeit", "23:12"),
                    HLStatCell("Wach", "24 Min."), HLStatCell("Üblich", "4.200", "Schritte", "3.100 bis 5.200"),
                ),
                minimumCellWidth = HLLayout.statCellWideMinWidth,
            )
        },
        at(row, "homeCard") { HLHomeCardStack("Heute zu tun") { HLHomeRowLabels("Ramipril 5 mg", "Fällig seit 08:00") } },
        at(null, "compactPair") { HLCompactActionPair("Nehmen", "Später", {}, {}) },
        at(row, "compactPair.shared") { HLCompactActionPair("Nehmen", null, {}, {}, sharesWidth = true) },
        at(row, "buttonRow.small") {
            HLButtonRow(size = HLButtonRowSize.small) { for (amount in listOf(250, 500, 750)) HLButton("+$amount ml", variant = HLButton.Variant.secondary) {} }
        },
        at(null, "scoreRing") { HLScoreRingLockup(0.84, "84", HLScoreRingTone.Band(HLScoreBand.good), "84") },
        at(page, "readingHero") {
            HLReadingHero("128/82", unit = "mmHg", date = "Montag, 30. Nov., 10:41", status = { HLBadge("Im Bereich", tone = HLBadge.Tone.success) })
        },
        at(page, "readingHero.empty") { HLReadingHero(null, unit = "mmHg", date = "Noch kein Wert") },
        at(null, "menuLabel") { HLMenuLabel("Weihnachten") },
        at(165.dp, "menuLabel.wraps") { HLMenuLabel("Wirkung: Anfall abgeschwächt") },
        at(row, "legend") {
            HLChartLegend(
                listOf(
                    HLChartLegend.Item(HLChartLegend.Mark.Line(HLChartTints.series), "Verlauf"),
                    HLChartLegend.Item(HLChartLegend.Mark.Dashed(HLChartTints.seriesMid), "Dosis geändert"),
                    HLChartLegend.Item(HLChartLegend.Mark.Area(HLChartTints.seriesLow), "Tiefschlaf"),
                    HLChartLegend.Item(HLChartLegend.Mark.Point(HLColor.statusWarn), "Neuester Wert"),
                ),
            )
        },
        at(row, "legend.columns") {
            HLChartLegend(
                listOf("Periode", "Fruchtbar", "Eisprung").map { HLChartLegend.Item(HLChartLegend.Mark.Area(HLChartTints.series), it) },
                arrangement = HLChartLegend.Arrangement.Columns(2),
            )
        },
        at(row, "legend.rows") {
            HLChartLegend(
                listOf("Tief" to "1 Std. 12 Min.", "Kern" to "4 Std. 3 Min.").map { (label, value) -> HLChartLegend.Item(HLChartLegend.Mark.Area(HLChartTints.series), label, value) },
                arrangement = HLChartLegend.Arrangement.Rows,
            )
        },
        at(null, "legend.scale") { HLChartScaleLegend("Schlecht", "Sehr gut", listOf(HLChartTints.seriesLow, HLChartTints.seriesMid, HLChartTints.series)) },
        at(row, "heatmap.quarter") { HLHeatmapGrid(12, firstWeekday = 2) { _, _ -> HLHeatmapEmptyMark() } },
        at(row, "heatmap.year") { HLHeatmapGrid(53, firstWeekday = 2) { _, _ -> HLHeatmapEmptyMark() } },
        at(row, "accessRow") {
            HLAccessRow(
                "Kalender", "x", HLDeleteAction.undoable {}, detail = "health:read, erstellt 12.11.2026, zuletzt benutzt 20.12.2026",
                status = HLRowStatus("Darf auch schreiben", "square.and.pencil", HLBadge.Tone.warning),
            )
        },
        at(row, "accessRow.ended") { HLAccessRow("Alter Schlüssel", "x", revoke = null, detail = "erstellt 03.02.2026") },
        at(row, "blockLoading.rows") { HLBlockLoading(rows = 2) },
        at(row, "blockFailure") { HLBlockFailure {} },
        at(row, "sleepFaces") { HLSleepRatingFaces(null) {} },
    )

    @Test
    fun `blocks take the room they take on iOS`() {
        assumeTrue(variant == CaptureVariant.germanLight)
        val expected = Json.parseToJsonElement(File(System.getProperty("healthlog.vectors"), "blocks.json").readText()).jsonObject
        assertEquals(expected.keys, blocks.mapTo(mutableSetOf()) { it.name })
        val screen = capture("blocks-sizes") {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (block in blocks) {
                    Box(Modifier.testTag("size.${block.name}").then(if (block.width == null) Modifier else Modifier.width(block.width))) { block.content() }
                }
            }
        }
        val differences = blocks.mapNotNull { block ->
            val size = expected.getValue(block.name).jsonObject.mapValues { it.value.jsonPrimitive.double }
            val width = size.getValue("width")
            // iOS cuts the long detail after its second line, here it takes the third.
            val height = size.getValue("height") + if (block.name == "row.long") 18.3 else 0.0
            val frame = screen.elements.first { it.id == "size.${block.name}" }.frame
            "${block.name}: iOS $width x $height, here ${frame.width} x ${frame.height}"
                .takeIf { abs(frame.height - height) > height(block.name) || abs(frame.width - (width - excess(block.name))) > maxOf(figures(block.name), width * 0.01) }
        }
        assertEquals(differences.joinToString("\n"), emptyList<String>(), differences)
    }

    /** The digits of the rounded face are as wide as on iOS. Its comma and its slash are other shapes, a point or two wider at the largest size. */
    private fun figures(name: String): Double = if (name.startsWith("value.")) 2.3 else 1.0

    /**
     * The Swift code runs with UIKit on the Mac, which spaces a text for the
     * smaller size it shows it at (port/fonts/README.md). A block that is as
     * wide as its words is wider there by this much for every letter; figures
     * in the rounded face with equal digits are not.
     */
    private fun excess(name: String): Double = when (name) {
        // Letters times size times the spacing the Mac adds at that size.
        "badge.capsule", "badge.capsule.plain", "badge.text" -> "Im Bereich".length * 12 * 0.0215
        "chip", "chip.selected" -> "Blutdruck".length * 15 * 0.0186
        "rowValue" -> "1,3 mg/L".length * 15 * 0.0186
        "rowValue.status" -> "Über Bereich".length * 12 * 0.0215
        "value.row" -> "64bpm".length * 15 * 0.0186
        "value.compact" -> "kg".length * 12 * 0.0215
        "value.tile", "value.hero" -> "kg".length * 15 * 0.0186
        "value.pair.hero" -> "mmHg".length * 15 * 0.0186
        "menuLabel" -> "Weihnachten".length * 15 * 0.0186
        "legend.scale" -> "SchlechtSehr gut".length * 12 * 0.0215
        else -> 0.0
    }

    /**
     * The Mac that lays out the Swift code gives a line of San Francisco up to
     * a point and a third more than the iPhone (port/fonts), so a block may
     * miss that much for every line of text it stacks.
     */
    private fun height(name: String): Double = 1.34 * when (name) {
        "alarmBanner", "emptyState", "featureDisabled", "statGrid", "statGrid.long", "statGrid.words", "row.fact.stacks", "accessRow" -> 3
        "card.rows", "row.facts", "row.long", "rowValue.status", "button.long", "row.iconText", "row.fact.detail", "homeCard", "legend.rows" -> 2
        else -> 1
    }
}
