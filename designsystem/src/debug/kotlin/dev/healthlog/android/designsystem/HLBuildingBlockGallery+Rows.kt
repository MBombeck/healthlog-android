package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

// Action rows, form rows, meters and the empty page.

@Composable
internal fun actionRows() {
    HLSectionHeader("Aktionszeilen: Sheet, Anlegen, extern")
    HLCard(layout = HLCardLayout.rows) {
        HLSettingsActionRow("Profil", HLSettingsActionRow.Presents.sheet, icon = "person.crop.circle") {}
        HLSettingsActionRow("Token anlegen", HLSettingsActionRow.Presents.create) {}
        HLSettingsActionRow("Datenschutzerklärung", HLSettingsActionRow.Presents.`external`, icon = "hand.raised") {}
        HLSettingsActionRow("Nicht möglich", HLSettingsActionRow.Presents.sheet, icon = "person.crop.circle", enabled = false) {}
        HLDrillRow("Alle Messungen anzeigen", count = 0, hasEntriesOutsidePeriod = true)
    }
}

@Composable
internal fun formRows() {
    var goal by remember { mutableStateOf("Allgemeine Gesundheit") }
    HLSectionHeader("Formularzeile mit Menü")
    HLCard(layout = HLCardLayout.rows) {
        HLFormPicker("Ziel", goal, { goal = it }, listOf("Allgemeine Gesundheit", "Schwangerschaft planen")) { it }
        HLRow("Vorhersagen", accessory = HLRowAccessory.Toggle(true) {})
        HLRow("Rohdatenmodus", accessory = HLRowAccessory.Toggle(false) {})
    }
}

@Composable
internal fun meters() {
    HLSectionHeader("Therapietreue, Statistik")
    HLCard {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            HLComplianceBar("30-Tage-Therapietreue", 92)
            HLComplianceBar("7-Tage-Therapietreue", 64)
            HLStatGrid(
                listOf(
                    HLStatCell("Ø Länge", "28", "Tage"),
                    HLStatCell("Schwankung", "1", "Tage"),
                    HLStatCell("Ø Periode", "5", "Tage"),
                    HLStatCell("Längster Zyklus im Jahr", "31", "Tage"),
                ),
            )
        }
    }
}

@Composable
internal fun emptyPage() {
    HlStateFreeArea {
        HLEmptyState(
            "figure.run",
            "Noch keine Workouts",
            message = "Workouts erscheinen hier, sobald Apple Watch oder Withings sie liefern.",
            actions = { HLButton("Verbinden") {} },
        )
    }
}

// omitted: identifiers: its block, HLIdentifierText, is not transferred yet
