package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * The building blocks, each in every state. A picture in light, dark and at the
 * largest text size shows what a test cannot: whether a block still looks
 * right. iOS has one long page; here it is cut into pages of about a screen, so
 * the captures show all of it. The texts are specimens, not product copy.
 */
object HLBuildingBlockGallery {
    /** `adb shell am start -n dev.healthlog.android/.app.GalleryActivity --es page buttons` */
    const val launchArgument = "page"

    const val readyIdentifier = "blocks.ready"
    const val plainSheetIdentifier = "blocks.sheet.plain"
    const val actionSheetIdentifier = "blocks.sheet.action"
    const val endIdentifier = "blocks.end"

    /** Swift: one property of `HLBuildingBlockGallery` or its neighbours each. */
    enum class Page(val title: String, internal val body: @Composable () -> Unit) {
        type("Schrift und Farben", { typeRoles() }),
        symbols("Symbole", { symbols() }),
        buttons("Knöpfe", { buttonRows() }),
        deleting("Löschen", { deleteForms() }),
        rows("Zeilen", { rows() }),
        lists("Listenzeilen", { listRows() }),
        history("Verlauf und Werte", {
            historyRows()
            valueRows()
        }),
        glyphs("Symbolspalte und Status", {
            glyphColumn()
            statusForms()
            facts()
        }),
        actions("Aktionszeilen und Formularzeilen", {
            actionRows()
            formRows()
        }),
        values("Kennzahlen", {
            meters()
            valueForms()
            emptyNote()
            labels()
        }),
        empty("Leere Seite", { emptyPage() }),
        blocks("Aktionen", { actionBlocks() }),
        fields("Texte und Felder", { textsAndFields() }),
        banners("Hinweise und Abgleich", { banners() }),
        loading("Laden", { loading() }),
        failed("Fehler", { failed() }),
        header("Kopf und Statistik", { chartHeader() }),
        chart("Diagramm", { chartCard() }),
        parts("Kleinteile", { parts() }),
        accesses("Zugriffe", { accesses() }),
        heatmaps("Kalender und Legenden", { heatmaps() }),
        rings("Ringe", { rings() }),
        tiles("Kacheln und Karten", { tileHeads() }),
        readings("Werte und Texte", { readings() }),
    }
    // omitted: Specimen, plain, id, action: the two sheets are pages of HLSheetGallery
    // omitted: identifiers: its block is not transferred yet
    // omitted: pairLayout: HLAdaptiveGrid of the metric role
}

/** One page of the gallery in the frame of a pushed page. */
@Composable
fun HLBuildingBlockGallery(page: HLBuildingBlockGallery.Page, onBack: () -> Unit = {}) {
    val question = HLDeleteAction.confirmed("Eintrag löschen?", message = "Der Eintrag wird entfernt.") {}
    HLNavigationPage(
        onBack,
        Modifier.testTag(HLBuildingBlockGallery.readyIdentifier),
        title = page.title,
        trailing = if (page == HLBuildingBlockGallery.Page.deleting) { { HLDeleteButton(HLDeleteButton.Form.bar, question) } } else null,
    ) {
        HLPage {
            page.body()
            Text(
                "Ende der Bausteinseite",
                Modifier.testTag(HLBuildingBlockGallery.endIdentifier),
                Font.hlCaption,
                HLText.secondary,
            )
        }
    }
}

/** The contents of the gallery, for the debug app. */
@Composable
fun HLBuildingBlockGalleryIndex(onOpen: (HLBuildingBlockGallery.Page) -> Unit, onOpenSheet: (HLSheetGallery.Page) -> Unit) = HLGlassScope {
    HLPage {
        HLTabHeader("Bausteine")
        HLCard(layout = HLCardLayout.rows) {
            for (page in HLBuildingBlockGallery.Page.entries) {
                HLRowButton({ onOpen(page) }, Modifier.testTag("blocks.${page.name}")) { HLRow(page.title, accessory = HLRowAccessory.Chevron) }
            }
        }
        HLSectionHeader("Sheets")
        HLCard(layout = HLCardLayout.rows) {
            for (page in HLSheetGallery.Page.entries) {
                HLRowButton({ onOpenSheet(page) }, Modifier.testTag("blocks.sheet.${page.name}")) { HLRow(page.title) }
            }
        }
    }
}

// Sections

/** Every text role with its name, and the colours that carry a meaning. */
@Composable
private fun typeRoles() {
    HLCard {
        for (role in HLTextRole.entries) Text(role.name, role)
    }
    HLCard {
        HLFlowLayout(spacing = HLSpace.sm) {
            val status = listOf("statusOK" to HLColor.statusOK, "statusWarn" to HLColor.statusWarn, "statusBad" to HLColor.statusBad)
            for ((name, color) in status + ("userBrandTint" to HLAccent.userBrandTint)) {
                Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                    Image("circle.fill", foregroundStyle = color)
                    Text(name, font = Font.hlCaption, foregroundStyle = HLText.secondary)
                }
            }
        }
    }
}

@Composable
private fun symbols() {
    val resources = LocalResources.current
    val names = remember(resources) { HLSymbols.names(resources).sorted() }
    HLCard {
        HLFlowLayout(spacing = HLSpace.md, lineSpacing = HLSpace.md) {
            for (name in names) Image(name, font = Font.hlTitle3, foregroundStyle = HLText.primary)
        }
    }
}

@Composable
private fun buttonRows() {
    HLSectionHeader("F1 Hauptaktion, F2 Sekundäraktion")
    HLButton("Verbinden") {}
    HLButton("Jetzt synchronisieren", systemImage = "arrow.triangle.2.circlepath", variant = HLButton.Variant.secondary) {}
    HLButton("Weiter", systemImage = "chevron.right", variant = HLButton.Variant.destructive) {}
    HLButton("Sichern", enabled = false) {}
    HLButton("Weiter", systemImage = "chevron.right", variant = HLButton.Variant.destructive, enabled = false) {}
    HLButton("Sichern", isLoading = true) {}
    HLSectionHeader("Knopfpaar und kleine Knöpfe")
    HLButtonPair(
        primary = { HLButton("Alles auswählen", variant = HLButton.Variant.secondary) {} },
        secondary = { HLButton("Auswahl leeren", variant = HLButton.Variant.secondary) {} },
        order = HLButtonPairOrder.reading,
    )
    HLCard {
        HLFlowLayout(spacing = HLSpace.sm) {
            for (amount in listOf(250, 500, 750)) HLButton("+$amount ml", variant = HLButton.Variant.secondary, size = HLButton.Size.compact) {}
        }
    }
    HlOnboardingSize { HLButton("Los geht’s") {} }
    HLSectionHeader("Ältere Formen und Größen")
    HLButton("Zurückhaltend", variant = HLButton.Variant.restrained) {}
    HLButton("Ohne Rahmen", variant = HLButton.Variant.ghost) {}
    HLButton("Groß", size = HLButton.Size.large) {}
}

@Composable
private fun deleteForms() {
    val question = HLDeleteAction.confirmed("Eintrag löschen?", message = "Der Eintrag wird entfernt.") {}
    HLSectionHeader("Löschen: Zeile, Zeichen, Seite")
    HLCard(layout = HLCardLayout.rows) {
        HLDeleteButton(HLDeleteButton.Form.row, question, Modifier.testTag("blocks.delete.row"))
        HLRowLayout("Blutdruck", subtitle = "Montag, 08:15", trailing = { HLDeleteButton(HLDeleteButton.Form.icon, question) })
    }
    HLDeleteButton(HLDeleteButton.Form.page, question)
    HLSectionHeader("F3 Zeile entfernen")
    HLCard(layout = HLCardLayout.rows) {
        for (time in listOf("08:00", "20:00")) {
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                HLDeleteButton(HLDeleteButton.Form.remove, HLDeleteAction.undoable {})
                HLRowLayout(time, Modifier.weight(1f))
            }
        }
    }
    HLSectionHeader("Menü mit Löschen")
    HlDeleteConfirmation {
        val delete = rememberDeleteMenuEntry(question)
        Menu({
            Button("Bearbeiten", "pencil") {}
            Divider()
            HLDeleteMenuItem(delete)
        }, Modifier.testTag("blocks.menu")) { Text("Mehr", font = Font.hlBody, foregroundStyle = HLText.primary) }
    }
}

@Composable
private fun rows() {
    HLSectionHeader("Zeile mit Symbol und langem Titel")
    HLCard(layout = HLCardLayout.rows) {
        HLRowLayout(
            "Benachrichtigungen und Erinnerungen",
            subtitle = "Medikamente, Messungen, Wochenbericht",
            indicator = HLRowIndicator.Disclosure,
            leading = { HLSettingsIconChip("bell.badge.fill", HLAccent.userBrandTint) },
        )
        HLRowLayout(
            "Gesundheitsdaten exportieren",
            indicator = HLRowIndicator.Symbol("square.and.arrow.up"),
            leading = { HLSettingsIconChip("heart.text.square.fill", HLAccent.userBrandTint) },
        )
    }
    HLSectionHeader("Einstellungszeilen")
    var isOn by remember { mutableStateOf(true) }
    HLCard(layout = HLCardLayout.rows) {
        HLSettingsRow("server.rack", "Server", subtitle = "uitest.hermetic.local", trailing = { HLSettingsRowValueText("1.50.2") })
        HLSettingsToggleRow("Erinnern", "Zur geplanten Zeit", isOn, { isOn = it })
        HLSettingsToggleRow("Laut erinnern", null, false, {}, isBusy = true)
        HLSettingsToggleRow("Kritische Hinweise", "Vom System nicht erlaubt", false, {}, isEnabled = false)
    }
}

@Composable
private fun labels() {
    HLSectionHeader("Etikett mit langem Wort")
    HLAdaptiveGrid(minimumTileWidth = 150.dp, maximumColumns = 2) {
        labelled("Herzfrequenzvariabilität", value = "48 ms")
        labelled("Puls", value = "62 /min")
    }
}

// Pieces

@Composable
private fun labelled(label: String, value: String) = HLCard {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        HLCardLabel(label)
        Text(value, font = Font.hlHeadline, foregroundStyle = HLText.primary)
    }
}
