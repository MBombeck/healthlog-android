// The blood pressure chart of the iOS source in a program of its own, and what Swift Charts chooses where nobody asks for
// anything: ticks, domains, the place of the plot. See charts.sh.
import Charts
import SwiftUI

public struct SeriesPoint: Identifiable { public let id: String; public let at: Date; public let value: Double; public let secondary: Double? }
public struct SeriesReferenceLine: Identifiable, Equatable {
    public enum Kind { case lower, upper, unknown }
    public enum Source { case personal, clinical, unknown }
    public enum AppliesTo: String { case value, secondary, unknown }
    public var value: Double; public var kind: Kind; public var source: Source; public var appliesTo: AppliesTo = .value
    public var label: String
    public var id: String { "\(appliesTo.rawValue).\(kind).\(value)" }
    var shownLabel: String { label }
}
public struct UnitPreferences {}
enum MetricChartMath { static func logDomain(for _: [SeriesPoint]) -> ClosedRange<Double> { 0 ... 1 } }
struct ChartDetailStore {
    func plotReferenceLines(units _: UnitPreferences) -> [SeriesReferenceLine] { [] }
    func displayUnit(units _: UnitPreferences) -> String { "" }
}
extension MetricKind { var isUnknown: Bool { false } }

private let base = Date(timeIntervalSince1970: 1_796_031_660) // 2026-11-30T09:41:00Z
private let sys = [120, 118, 118, 120, 123, 125, 126, 125, 122, 120, 118, 118, 121, 123, 125, 126, 124, 121, 119, 118, 119, 122, 125, 126, 125, 122, 120, 118, 119, 122.0]
private let dia = [75, 77, 80, 81, 79, 76, 75, 78, 81, 81, 78, 76, 75, 77, 80, 81, 79, 76, 75, 78, 81, 81, 78, 76, 75, 77, 80, 81, 79, 76.0]
private func points(_ count: Int, _ step: Double) -> [SeriesPoint] {
    (0 ..< count).map { i in SeriesPoint(id: "p\(i)", at: base.addingTimeInterval(-Double(count - 1 - i) * step - 7200), value: sys[i % 30], secondary: dia[i % 30]) }
}
struct PlotKey: PreferenceKey { static let defaultValue: CGRect? = nil; static func reduce(value: inout CGRect?, nextValue: () -> CGRect?) { value = nextValue() ?? value } }

struct BP: View {
    let days: Double; let pts: [SeriesPoint]; let lines: [SeriesReferenceLine]; let selected: Date?
    var domain: ClosedRange<Double> = 60 ... 160
    var step: Double? = 20
    let onPlot: (CGRect) -> Void
    var body: some View {
        let x = base.addingTimeInterval(-days * 86400) ... base
        Chart {
            MetricChartContent.marks(for: .bloodPressure, points: pts, emphasisTint: HLColor.inkGraphite,
                                     references: HLChartReferenceLines(lines: lines, unit: "mmHg"), bands: MetricTargetBand.bands(from: lines))
            HLChartScrubber.marks(selectedDate: selected, in: pts, date: \.at, value: \.value, secondary: \.secondary) { p in
                HLScrubCallout(title: "Mo., 16. Nov., 08:41", value: "\(Int(p.value))/\(Int(p.secondary!))", unit: "mmHg")
            }
        }
        .chartXScale(domain: x)
        .chartYScale(domain: domain)
        .hlChartAxes(dates: [x.lowerBound, x.upperBound], unit: "mmHg", values: step.map { .stride(by: $0) })
        .chartBackground { proxy in GeometryReader { g in Color.clear.preference(key: PlotKey.self, value: proxy.plotFrame.map { g[$0] }) } }
        .onPreferenceChange(PlotKey.self) { r in if let r { MainActor.assumeIsolated { onPlot(r) } } }
        .frame(width: 338, height: 220)
        .background(HLSurface.secondary)
    }
}
private struct Row: Encodable { var low = 0.0, high: Double, count = 0, ticks: [Double] }
private struct Plot: Encodable { let leading, top, width, height: Double }
private struct Values: Encodable { var ticks: [Row] = [], domains: [Row] = [], plot: Plot }

@main struct Main {
    /// Draws the chart once and collects the ticks it asks the axis for.
    @MainActor static func ticks(_ domain: ClosedRange<Double>, _ values: AxisMarkValues) -> [Double] {
        var ticks: Set<Double> = []
        let chart = Chart { RuleMark(y: .value("v", domain.lowerBound)) }.chartYScale(domain: domain).chartYAxis {
            AxisMarks(position: .leading, values: values) { value in
                let _ = ticks.insert(value.as(Double.self)!)
                AxisGridLine()
            }
        }.frame(width: 300, height: 220)
        _ = ImageRenderer(content: chart).uiImage
        return ticks.sorted()
    }

    @MainActor private static func domain(_ high: Double) -> Row {
        var ticks: Set<Double> = [], end = 0.0
        let chart = Chart { PointMark(x: .value("x", 1), y: .value("y", high)); PointMark(x: .value("x", 2), y: .value("y", high * 0.9)) }
            .chartYAxis { AxisMarks { value in
                let _ = ticks.insert(value.as(Double.self)!)
                AxisGridLine()
            } }
            .chartOverlay { proxy in
                let _ = (end = proxy.value(atY: 0, as: Double.self) ?? 0)
                Color.clear
            }
            .frame(width: 338, height: 220)
        _ = ImageRenderer(content: chart).uiImage
        return Row(low: high, high: (end * 1e6).rounded() / 1e6, ticks: ticks.sorted())
    }

    @MainActor static func main() throws {
        var plot = CGRect.zero
        let clinical = [SeriesReferenceLine(value: 140, kind: .upper, source: .clinical, label: "Obergrenze"),
                        SeriesReferenceLine(value: 90, kind: .upper, source: .clinical, appliesTo: .secondary, label: "")]
        let personal = [SeriesReferenceLine(value: 120, kind: .lower, source: .personal, label: "Ziel unten"),
                        SeriesReferenceLine(value: 129, kind: .upper, source: .personal, label: "Ziel oben"),
                        SeriesReferenceLine(value: 70, kind: .lower, source: .personal, appliesTo: .secondary, label: "Ziel unten"),
                        SeriesReferenceLine(value: 79, kind: .upper, source: .personal, appliesTo: .secondary, label: "Ziel oben")]
        let charts = [
            ("month", BP(days: 29, pts: points(30, 86400), lines: clinical, selected: nil) { plot = $0 }),
            ("selected", BP(days: 29, pts: points(30, 86400), lines: personal, selected: base.addingTimeInterval(-14 * 86400)) { _ in }),
            ("edge", BP(days: 29, pts: points(30, 86400), lines: clinical, selected: base) { _ in }),
            ("day", BP(days: 1, pts: points(4, 14400), lines: [], selected: nil) { _ in }),
        ]
        for (name, chart) in charts {
            let renderer = ImageRenderer(content: chart.environment(\.locale, Locale(identifier: "de_DE")))
            renderer.scale = 3
            let picture = renderer.uiImage?.pngData()
            if CommandLine.arguments.count > 2, !CommandLine.arguments[2].hasPrefix("-") {
                try picture?.write(to: URL(fileURLWithPath: "\(CommandLine.arguments[2])/chart-\(name).png"))
            }
        }
        var values = Values(plot: Plot(leading: plot.minX, top: plot.minY, width: plot.width, height: plot.height))
        for low in stride(from: 40.0, through: 80, by: 10) {
            for high in stride(from: 110.0, through: 200, by: 10) {
                values.ticks.append(Row(low: low, high: high, count: 3, ticks: ticks(low ... high, .automatic(desiredCount: 3))))
                values.ticks.append(Row(low: low, high: high, count: 4, ticks: ticks(low ... high, .automatic)))
            }
        }
        for (low, high) in [(5.0, 22.5), (8, 20), (0, 1), (0, 12), (60, 85), (71, 75), (0, 12000)] {
            values.ticks.append(Row(low: low, high: high, count: 3, ticks: ticks(low ... high, .automatic(desiredCount: 3))))
            values.ticks.append(Row(low: low, high: high, count: 4, ticks: ticks(low ... high, .automatic)))
        }
        for high in [3.0, 5, 14, 23, 48, 52, 61, 68, 74.6, 78, 83, 96, 104, 118, 131, 142, 152, 165, 171, 188, 203, 240] { values.domains.append(domain(high)) }
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        try encoder.encode(values).write(to: URL(fileURLWithPath: CommandLine.arguments[1]))
    }
}
