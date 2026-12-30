// The size of every building block as SwiftUI lays it out, for HLBlockSizesTest.
// Compiled into one module with the iOS sources by blocks.sh. With a folder as
// argument it also writes pictures of the gallery sections, to look at beside
// the captures. The pictures hold Apple's font and symbols: they never go into
// the repository.
import SwiftUI
import UIKit

/// Width of a card's content on a phone of 402 points: page margin and card inset taken off.
private let row: CGFloat = 402 - 2 * HLLayout.pageMargin - 2 * HLLayout.cardInset
private let page: CGFloat = 402 - 2 * HLLayout.pageMargin

@MainActor
private func t(_ text: String) -> Text { Text(verbatim: text) }

@MainActor
private var blocks: [(name: String, width: CGFloat?, view: AnyView)] {
    func at(_ width: CGFloat?, _ name: String, _ view: some View) -> (String, CGFloat?, AnyView) { (name, width, AnyView(view)) }
    return [
        at(page, "button.primary", HLButton(t("Verbinden")) {}),
        at(page, "button.secondary", HLButton(t("Jetzt synchronisieren"), systemImage: "arrow.triangle.2.circlepath", variant: .secondary) {}),
        at(page, "button.long", HLButton(t("Verbindung trennen und alle Daten auf diesem Gerät löschen"), variant: .destructive) {}),
        at(page, "button.pair", HLButtonPair { HLButton(t("Sichern")) {} } secondary: { HLButton(t("Abbrechen"), variant: .secondary) {} }),
        at(page, "button.pair.stacked", HLButtonPair { HLButton(t("Verbindung trennen und Daten löschen")) {} } secondary: { HLButton(t("Abbrechen"), variant: .secondary) {} }),
        at(row, "row.title", HLRow(title: t("Magnesium"))),
        at(row, "row.detail", HLRow(title: t("Magnesium"), detail: t("Heute, Ziel 350 mg"), value: t("212 mg"))),
        at(row, "row.long", HLRow(title: t("Befund Hausarztpraxis Dr. Mustermann, Blutbild und Urin"), detail: t("12.11.2026, PDF, 240 KB, Hausarzt, verknüpft mit dem Besuch vom 3. November"))),
        at(row, "row.status", HLRow(title: t("INR"), detail: t("2 Werte"), value: t("1,3"), status: HLRowStatus("Über Bereich", icon: "arrow.up", tone: .warning))),
        at(row, "row.chevron", HLRow(title: t("Benachrichtigungen"), detail: t("Medikamente"), accessory: .chevron) { HLSettingsIconChip(symbol: "bell.badge.fill", tint: HLAccent.userBrandTint) }),
        at(row, "row.history", HLHistoryRow(date: t("Heute, 08:15"), detail: t("Apple Health"), value: t("128/82 mmHg"))),
        at(row, "row.drill", HLDrillRow(title: t("Alle Messungen anzeigen"), count: 248)),
        at(row, "row.fact", HLFactRow(label: t("Letzte Einnahme"), value: t("heute, 08:05"))),
        at(row, "row.fact.wraps", HLFactRow(label: t("Praxis"), value: t("Gemeinschaftspraxis Dr. med. Brandt"))),
        at(row, "row.fact.stacks", HLFactRow(label: t("Praxis oder Arzt"), value: t("Gemeinschaftspraxis Dr. med. Brandt-Lindemann und Kollegen"))),
        at(row, "row.fact.detail", HLFactRow(label: t("Arzt"), value: t("Dr. Brandt"), detail: t("Praxis am Markt"))),
        at(row, "row.facts", HLFactGroup { HLFactRow(label: t("Vorrat"), value: t("24 Stück")); HLFactRow(label: t("Nächste"), value: t("08:00")) }),
        at(row, "row.settings", HLSettingsRow(icon: "server.rack", title: "Server", subtitle: "Version", value: "1.50.2")),
        at(row, "row.action", HLSettingsActionRow(icon: "hand.raised", title: "Privacy policy", presents: .external) {}),
        at(row, "row.iconText", HLIconTextRow(icon: "bell", verbatim: "Die Erinnerung kommt zur geplanten Zeit und bleibt, bis du sie beantwortest.")),
        at(nil, "value.row", HLValueText(64, unit: .beatsPerMinute)),
        at(nil, "value.compact", HLValueText(72.4, unit: .kilograms, size: .compact)),
        at(nil, "value.tile", HLValueText(72.4, unit: .kilograms, size: .tile)),
        at(nil, "value.hero", HLValueText(72.4, unit: .kilograms, size: .hero)),
        at(nil, "value.pair.hero", HLValueText(128, 82, unit: .millimetersOfMercury, size: .hero)),
        at(nil, "rowValue", HLRowValue("1,3 mg/L")),
        at(nil, "rowValue.status", HLRowValue("1,3", status: HLRowStatus("Über Bereich", icon: "arrow.up", tone: .warning))),
        at(nil, "badge.capsule", HLBadge("Im Bereich", icon: "checkmark", tone: .success)),
        at(nil, "badge.capsule.plain", HLBadge("Im Bereich", tone: .success)),
        at(nil, "badge.text", HLBadge("Im Bereich", icon: "checkmark", tone: .success, form: .text)),
        at(nil, "chip", HLChip(verbatim: "Blutdruck", isSelected: false) {}),
        at(nil, "chip.selected", HLChip(verbatim: "Blutdruck", isSelected: true) {}),
        at(nil, "glyph", HLRowGlyph(symbol: "figure.walk")),
        at(nil, "iconChip", HLSettingsIconChip(symbol: "bell.badge.fill", tint: HLAccent.userBrandTint)),
        at(page, "card.plain", HLCard { t("Ein Satz.").font(.hlBody) }),
        at(page, "card.rows", HLCard(layout: .rows) { HLRow(title: t("Magnesium"), value: t("212 mg")); HLRow(title: t("Zink"), detail: t("Heute")) }),
        at(page, "sectionHeader", HLSectionHeader(verbatim: "Verlauf")),
        at(page, "sectionHeader.area", HLSectionHeader(verbatim: "Verlauf", rank: .area)),
        at(row, "compliance", HLComplianceBar(label: "30-Tage-Therapietreue", rate: 92)),
        at(row, "statGrid", HLStatGrid(cells: [
            HLStatCell(label: "Min", value: "52", unit: "bpm"), HLStatCell(label: "Ø", value: "58,4", unit: "bpm"),
            HLStatCell(label: "Max", value: "66", unit: "bpm"), HLStatCell(label: "Median", value: "58", unit: "bpm"),
        ])),
        at(row, "statGrid.long", HLStatGrid(cells: [
            HLStatCell(label: "Ø Länge", value: "28", unit: "Tage"), HLStatCell(label: "Schwankung", value: "1", unit: "Tage"),
            HLStatCell(label: "Ø Periode", value: "5", unit: "Tage"), HLStatCell(label: "Längster Zyklus im Jahr", value: "31", unit: "Tage"),
        ])),
        at(row, "tileActions", HLTileActions([HLTileAction.Item("med.card.action.taken", icon: "checkmark") {}, HLTileAction.Item("med.card.action.skipped", icon: "forward.end") {}], subject: nil)),
        at(page, "linkButton", HLLinkButton(t("Den Coach fragen"), systemImage: "sparkles", alignment: .leading) {}),
        at(page, "emptyState", HLEmptyState(icon: "figure.run", title: t("Noch keine Workouts"), message: t("Workouts erscheinen hier, sobald Apple Watch oder Withings sie liefern."))),
        at(row, "emptyNote", HLEmptyNote(verbatim: "Noch keine Einnahmen erfasst.")),
        at(page, "featureDisabled", FeatureDisabledCard(reason: "Die KI-Auswertung ist auf diesem Server ausgeschaltet.")),
        at(page, "alarmBanner", CriticalAlarmFailureBanner(medicationNames: ["Lisinopril", "Metformin"]) {}),
        at(row, "cardLabel", HLCardLabel(verbatim: "Verlauf")),
        at(nil, "deleteIcon", HLDeleteButton(form: .icon, action: .undoable {})),
        at(row, "deleteRow", HLDeleteButton(form: .row, action: .undoable {})),
        at(row, "statGrid.words", HLStatGrid(cells: [
            HLStatCell(label: "Zeit im Bett", value: "7 Std. 48 Min."), HLStatCell(label: "Schlafenszeit", value: "23:12"),
            HLStatCell(label: "Wach", value: "24 Min."), HLStatCell(label: "Üblich", value: "4.200", unit: "Schritte", note: "3.100 bis 5.200"),
        ], minimumCellWidth: HLLayout.statCellWideMinWidth)),
        at(row, "homeCard", HLHomeCardStack(verbatim: "Heute zu tun") { HLHomeRowLabels(title: "Ramipril 5 mg", meta: "Fällig seit 08:00") }),
        at(nil, "compactPair", HLCompactActionPair(primaryTitle: "Nehmen", secondaryTitle: "Später", onPrimary: {}, onSecondary: {})),
        at(row, "compactPair.shared", HLCompactActionPair(primaryTitle: "Nehmen", secondaryTitle: nil, sharesWidth: true, onPrimary: {}, onSecondary: {})),
        at(row, "buttonRow.small", HLButtonRow(size: .small) { ForEach([250, 500, 750], id: \.self) { amount in HLButton(t("+\(amount) ml"), variant: .secondary) {} } }),
        at(nil, "scoreRing", HLScoreRingLockup(fraction: 0.84, value: "84", tone: .band(.good), accessibilityLabel: "84")),
        at(page, "readingHero", HLReadingHero(number: "128/82", unit: "mmHg", date: t("Montag, 30. Nov., 10:41"), status: { HLBadge("Im Bereich", tone: .success) })),
        at(page, "readingHero.empty", HLReadingHero(number: nil, unit: "mmHg", date: t("Noch kein Wert"))),
        at(nil, "menuLabel", HLMenuLabel(t("Weihnachten"))),
        at(165, "menuLabel.wraps", HLMenuLabel(t("Wirkung: Anfall abgeschwächt"))),
        at(row, "legend", HLChartLegend([
            .init(.line(HLChartTints.series), t("Verlauf")), .init(.dashed(HLChartTints.seriesMid), t("Dosis geändert")),
            .init(.area(HLChartTints.seriesLow), t("Tiefschlaf")), .init(.point(HLColor.statusWarn), t("Neuester Wert")),
        ])),
        at(row, "legend.columns", HLChartLegend([
            .init(.line(HLChartTints.series), t("Periode")), .init(.area(HLChartTints.seriesMid), t("Fruchtbar")), .init(.point(HLChartTints.series), t("Eisprung")),
        ], arrangement: .columns(2))),
        at(row, "legend.rows", HLChartLegend([.init(.area(HLChartTints.series), t("Tief"), value: t("1 Std. 12 Min.")), .init(.area(HLChartTints.seriesLow), t("Kern"), value: t("4 Std. 3 Min."))], arrangement: .rows)),
        at(nil, "legend.scale", HLChartScaleLegend(low: t("Schlecht"), high: t("Sehr gut"), colors: [HLChartTints.seriesLow, HLChartTints.seriesMid, HLChartTints.series])),
        at(row, "heatmap.quarter", HLHeatmapGrid(weeks: 12, firstWeekday: 2) { _, _ in HLHeatmapEmptyMark() }),
        at(row, "heatmap.year", HLHeatmapGrid(weeks: 53, firstWeekday: 2) { _, _ in HLHeatmapEmptyMark() }),
        at(row, "accessRow", HLAccessRow(title: t("Kalender"), detail: t("health:read, erstellt 12.11.2026, zuletzt benutzt 20.12.2026"), status: HLRowStatus("Darf auch schreiben", icon: "square.and.pencil", tone: .warning), identifier: "x", revoke: .undoable {})),
        at(row, "accessRow.ended", HLAccessRow(title: t("Alter Schlüssel"), detail: t("erstellt 03.02.2026"), identifier: "x", revoke: nil)),
        at(row, "blockLoading.rows", HLBlockLoading(rows: 2)),
        at(row, "blockFailure", HLBlockFailure {}),
        at(row, "sleepFaces", HLSleepRatingFaces(selection: nil) { _ in }),
    ]
}

@MainActor
private var pictures: [(String, AnyView)] {
    func section(_ name: String, @ViewBuilder _ content: () -> some View) -> (String, AnyView) {
        (name, AnyView(VStack(spacing: HLLayout.cardGap) { content() }.hlContainerGap(HLLayout.cardGap).frame(width: page).padding(HLLayout.pageMargin).background(HLSurface.primary)))
    }
    return [
        section("type") { HLCard { VStack(alignment: .leading, spacing: HLSpace.md) { ForEach(HLTextRole.allCases, id: \.self) { role in t(role.rawValue).hlText(role) } }.frame(maxWidth: .infinity, alignment: .leading) } },
        section("buttons") {
            HLSectionHeader(verbatim: "F1 Hauptaktion, F2 Sekundäraktion")
            HLButton(t("Verbinden")) {}
            HLButton(t("Jetzt synchronisieren"), systemImage: "arrow.triangle.2.circlepath", variant: .secondary) {}
            HLButton(t("Weiter"), systemImage: "chevron.right", variant: .destructive) {}
            HLButton(t("Sichern")) {}.disabled(true)
            HLButtonPair(order: .reading) { HLButton(t("Alles auswählen"), variant: .secondary) {} } secondary: { HLButton(t("Auswahl leeren"), variant: .secondary) {} }
        },
        section("lists") {
            HLCard(layout: .rows) {
                HLRow(title: t("Befund Hausarztpraxis Dr. Mustermann, Blutbild und Urin"), detail: t("12.11.2026, PDF, 240 KB, Hausarzt, verknüpft mit Besuch")) { HLRowGlyph(symbol: "doc.text") }
                HLRow(title: t("INR"), detail: t("2 Werte, zuletzt 03.11."), value: t("1,3"), status: HLRowStatus("Über Bereich", icon: "arrow.up", tone: .warning))
                HLRow(title: t("Magnesium"), detail: t("Heute, Ziel 350 mg"), value: t("212 mg"))
                HLRow(title: t("Benachrichtigungen"), detail: t("Medikamente, Messungen"), accessory: .chevron) { HLSettingsIconChip(symbol: "bell.badge.fill", tint: HLAccent.userBrandTint) }
            }
        },
        section("glyphs") {
            HLCard {
                VStack(alignment: .leading, spacing: HLSpace.sm) {
                    HLBadge("Im Bereich", icon: "checkmark", tone: .success, form: .text)
                    HLBadge("Kritisch", icon: "exclamationmark.triangle.fill", tone: .critical, form: .text)
                    HLFlowLayout(spacing: HLSpace.sm) {
                        HLStatusPill(.connected(label: "Verbunden"))
                        HLStatusPill(.error(label: "Token abgelaufen"))
                    }
                }.frame(maxWidth: .infinity, alignment: .leading)
            }
            HLCard { HLFactGroup { HLFactRow(label: t("Letzte Einnahme"), value: t("heute, 08:05")); HLFactRow(label: t("Vorrat"), value: t("24 Stück, reicht 12 Tage")) } }
        },
        section("values") {
            HLCard {
                VStack(alignment: .leading, spacing: HLSpace.md) {
                    HLComplianceBar(label: "30-Tage-Therapietreue", rate: 92)
                    HLStatGrid(cells: [HLStatCell(label: "Ø Länge", value: "28", unit: "Tage"), HLStatCell(label: "Schwankung", value: "1", unit: "Tage"), HLStatCell(label: "Ø Periode", value: "5", unit: "Tage"), HLStatCell(label: "Längster Zyklus im Jahr", value: "31", unit: "Tage")])
                    HLValueText(72.4, unit: .kilograms, size: .hero)
                    HLValueText(83, unit: .percent, size: .tile)
                }.frame(maxWidth: .infinity, alignment: .leading)
            }
        },
        section("links") {
            HLCard {
                VStack(alignment: .leading, spacing: HLSpace.xs) {
                    HLLinkButton(t("Den Coach fragen"), systemImage: "sparkles", alignment: .leading) {}
                    HStack(spacing: HLSpace.xs) {
                        t("Wetterdaten von")
                        HLTextLink(verbatim: "Open-Meteo.com", destination: URL(string: "https://open-meteo.com")!)
                    }
                    .font(.hlFootnote)
                    .foregroundStyle(HLText.secondary)
                    HLTileActions([HLTileAction.Item("med.card.action.taken", icon: "checkmark") {}, HLTileAction.Item("med.card.action.skipped", icon: "forward.end") {}], subject: nil)
                }
            }
            HLCard { VStack(alignment: .leading) { HLSettingsToggleRow(title: "Daily", description: "Weekly", isOn: .constant(true)); HLIconTextRow(icon: "bell", verbatim: "Die Erinnerung kommt zur geplanten Zeit.") } }
        },
        section("banners") {
            CriticalAlarmFailureBanner(medicationNames: ["Lisinopril", "Metformin"]) {}
            FeatureDisabledCard(reason: "Die KI-Auswertung ist auf diesem Server ausgeschaltet.")
        },
    ]
}

@main
@MainActor
private enum Blocks {
    static func size(_ view: AnyView, width: CGFloat?) -> CGSize {
        let renderer = ImageRenderer(content: view.frame(width: width).fixedSize(horizontal: width == nil, vertical: true)
            .dynamicTypeSize(.large).environment(\.locale, Locale(identifier: "de")).environment(\.displayScale, 3))
        renderer.scale = 3
        return renderer.uiImage?.size ?? .zero
    }

    static func main() throws {
        var rows: [String: [String: Double]] = [:]
        for (name, width, view) in blocks {
            let size = size(view, width: width)
            rows[name] = ["width": size.width, "height": size.height, "room": width ?? 0]
        }
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys, .prettyPrinted]
        try encoder.encode(rows).write(to: URL(fileURLWithPath: CommandLine.arguments[1]))
        guard CommandLine.arguments.count > 2, !CommandLine.arguments[2].hasPrefix("-") else { return }
        for (name, view) in pictures {
            // The third one is the text size Android calls 200 %.
            for (label, scheme, size) in [("light", ColorScheme.light, DynamicTypeSize.large), ("dark", .dark, .large), ("accessibility1", .light, .accessibility1)] {
                let renderer = ImageRenderer(content: view.dynamicTypeSize(size).environment(\.locale, Locale(identifier: "de")).environment(\.colorScheme, scheme).environment(\.displayScale, 3))
                renderer.scale = 3
                try renderer.uiImage?.pngData()?.write(to: URL(fileURLWithPath: "\(CommandLine.arguments[2])/\(name)-\(label).png"))
            }
        }
    }
}
