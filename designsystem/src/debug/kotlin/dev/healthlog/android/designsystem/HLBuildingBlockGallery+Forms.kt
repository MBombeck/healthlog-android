package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// The target forms of rows, values, status, facts and empty notes.

@Composable
internal fun listRows() {
    HLSectionHeader("Listenzeile: Datenzeilen ohne Pfeil, Menüzeile mit Pfeil")
    HLCard(layout = HLCardLayout.rows) {
        HLRowButton({}) {
            HLRow(
                "Befund Hausarztpraxis Dr. Mustermann, Blutbild und Urin",
                detail = HLRowDetail.text("12.11.2026", "PDF", "240 KB", "Hausarzt", "verknüpft mit Besuch"),
                leading = { HLRowGlyph("doc.text") },
            )
        }
        HLRow(
            "INR",
            detail = HLRowDetail.text("2 Werte", "zuletzt 03.11."),
            value = "1,3",
            status = HLRowStatus("Über Bereich", icon = "arrow.up", tone = HLBadge.Tone.warning),
        )
        HLRow("Magnesium", detail = HLRowDetail.text("Heute", "Ziel 350 mg"), value = "212 mg")
        HLRow("iPhone von Alex", detail = HLRowDetail.text("Diese Sitzung", "Berlin"), accessory = HLRowAccessory.Menu, leading = { HLRowGlyph("iphone") })
        HLRow(
            "Benachrichtigungen",
            detail = HLRowDetail.text("Medikamente", "Messungen", "Wochenbericht"),
            accessory = HLRowAccessory.Chevron,
            leading = { HLSettingsIconChip("bell.badge.fill", HLAccent.userBrandTint) },
        )
        HLRow("Wochenbericht", detail = "Montags, 08:00", accessory = HLRowAccessory.Toggle(true) {})
    }
}

@Composable
internal fun historyRows() {
    HLSectionHeader("Verlauf, Drill-Zeile und Zubehör")
    HLCard(layout = HLCardLayout.rows) {
        HLHistoryRow("Heute, 08:15", "128/82 mmHg", detail = "Apple Health")
        HLHistoryRow(
            "Gestern, 21:40",
            "141/90 mmHg",
            detail = "Manuell, nach dem Sport",
            status = HLRowStatus("Erhöht", icon = "arrow.up", tone = HLBadge.Tone.warning),
        )
        HLDrillRow("Alle Messungen anzeigen", count = 248)
    }
    HLCard(layout = HLCardLayout.rows) {
        HLRow("Datenschutzerklärung", accessory = HLRowAccessory.External, leading = { HLRowGlyph("hand.raised") })
        HLRow("Weitere Werte", detail = "3 ausgeblendet", accessory = HLRowAccessory.Expand(false))
        HLRow("Weniger Werte", accessory = HLRowAccessory.Expand(true))
    }
}

@Composable
internal fun valueRows() {
    HLSectionHeader("Zeile mit Wert und Status")
    HLCard(layout = HLCardLayout.rows) {
        HLRowLayout(
            "INR",
            subtitle = "2 Werte",
            trailing = { HLRowValue("1,3", status = HLRowStatus("Über Bereich", icon = "arrow.up", tone = HLBadge.Tone.warning)) },
        )
        HLRowLayout(
            "C-reaktives Protein",
            subtitle = "5 Werte",
            trailing = { HLRowValue("2,1 mg/L", status = HLRowStatus("Im Bereich", icon = "checkmark", tone = HLBadge.Tone.success)) },
        )
        HLRowLayout("Blutdruck", subtitle = "Heute, 08:15", trailing = { HLValueText(128.0, 82.0, HLUnit.MillimetersOfMercury) })
    }
}

@Composable
internal fun glyphColumn() {
    HLSectionHeader("Symbolspalte")
    HLCard(layout = HLCardLayout.rows) {
        HLRowLayout("Blutdruck messen", subtitle = "Seit drei Tagen kein Wert", leading = { HLRowGlyph("heart.fill", tint = HLAccent.userBrandTint) })
        HLRowLayout("Mehr bewegen", subtitle = "Schritte unter deinem Mittel", leading = { HLRowGlyph("figure.walk") })
        HLRowLayout("Ohne Symbol", subtitle = "Der Text beginnt trotzdem hier", leading = { HLRowGlyph(null) })
        HLRowLayout(
            "Mit Symbolkachel",
            indicator = HLRowIndicator.Disclosure,
            leading = { HLSettingsIconChip("bell.badge.fill", HLAccent.userBrandTint) },
        )
    }
}

@Composable
internal fun statusForms() {
    HLSectionHeader("Status als Text und als Kapsel")
    HLCard {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            HLBadge("Im Bereich", icon = "checkmark", tone = HLBadge.Tone.success, form = HLBadge.Form.text)
            HLBadge("Unter Bereich", icon = "arrow.down", tone = HLBadge.Tone.warning, form = HLBadge.Form.text)
            HLBadge("Kritisch", icon = "exclamationmark.triangle.fill", tone = HLBadge.Tone.critical, form = HLBadge.Form.text)
            HLStatusPill(HLStatusPill.State.Disconnected("Nicht verbunden"), form = HLBadge.Form.text)
            HLFlowLayout(spacing = HLSpace.sm) {
                HLStatusPill(HLStatusPill.State.Connected("Verbunden"))
                HLStatusPill(HLStatusPill.State.Warning("Verzögert"))
                HLStatusPill(HLStatusPill.State.Error("Token abgelaufen"))
                HLStatusPill(HLStatusPill.State.Unknown("Unbekannt"))
                HLBadge(localizedString("Weekly"))
            }
        }
    }
}

@Composable
internal fun facts() {
    HLSectionHeader("Fakten")
    HLCard {
        HLFactGroup {
            HLFactRow("Letzte Einnahme", "heute, 08:05")
            HLFactRow("Nächste Einnahme", "morgen, 08:00")
            HLFactRow("Vorrat", "24 Stück, reicht 12 Tage")
        }
    }
}

@Composable
internal fun valueForms() {
    HLSectionHeader("Kennzahl, Kachel, Rasterzelle")
    HLCard {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            HLValueText(72.4, HLUnit.Kilograms, size = HLValueSize.hero)
            HLValueText(83.0, HLUnit.Percent, size = HLValueSize.tile)
            HLValueRangeText(71.2, 73.1, HLUnit.Kilograms)
            HLValueDeltaText(-0.8, HLUnit.Kilograms)
            HLValueText(null, HLUnit.Kilograms)
            HLAdaptiveGrid(minimumTileWidth = 90.dp, maximumColumns = 3) {
                compactCell("Minimum", value = 71.2)
                compactCell("Mittel", value = 72.0)
                compactCell("Maximum", value = 73.1)
            }
        }
    }
}

@Composable
internal fun emptyNote() {
    HLSectionHeader("Leer in einer Karte")
    HLCard {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            HLCardLabel("Verlauf")
            HLEmptyNote("Noch keine Einnahmen erfasst.")
        }
    }
}

@Composable
private fun compactCell(label: String, value: Double) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
    Text(label, font = Font.hlCaption, foregroundStyle = HLText.secondary)
    HLValueText(value, HLUnit.Kilograms, size = HLValueSize.compact, fractionDigits = 1..1)
}

// omitted: values: valueForms, because the pages are an enum and have a function of that name
