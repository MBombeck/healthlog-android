// Where a motion is at which moment, computed by SwiftUI's own `Spring` and
// `UnitCurve`. Built together with Tokens+Motion.swift, see motion.sh.
import SwiftUI

let step = 8
let moments = (0 ... 125).map { Double($0 * step) / 1000 }

/// The way from 0 to 1.
var curves: [String: [Double]] = [:]
/// What a speed of 1 per second adds to it.
var impulses: [String: [Double]] = [:]

func round(_ value: Double) -> Double { (value * 1_000_000).rounded() / 1_000_000 }

func add(_ name: String, _ spring: Spring) {
    curves[name] = moments.map { round(spring.value(target: 1.0, initialVelocity: 0, time: $0)) }
    impulses[name] = moments.map { round(spring.value(target: 0.0, initialVelocity: 1, time: $0)) }
}

func add(_ name: String, _ curve: UnitCurve, duration: Double) {
    curves[name] = moments.map { round(curve.value(at: min(1, $0 / duration))) }
}

/// A token is an opaque `Animation`. It prints what it is made of.
func add(token name: String, _ animation: Animation, curve: UnitCurve? = nil) {
    let text = String(describing: animation)
    func number(_ label: String) -> Double? {
        text.range(of: label + ": ").flatMap { Double(text[$0.upperBound...].prefix { $0.isNumber || $0 == "." }) }
    }
    if let response = number("response"), let damping = number("dampingFraction") {
        add(name, Spring(response: response, dampingRatio: damping))
    } else if let duration = number("duration"), let curve, text.contains(solver(curve)) {
        add(name, curve, duration: duration)
    } else {
        fatalError("\(name): cannot read \(text)")
    }
}

/// How `Animation` prints one of the named curves.
func solver(_ curve: UnitCurve) -> String {
    let animation: Animation = curve == .easeInOut ? .easeInOut(duration: 1) : .easeOut(duration: 1)
    let text = String(describing: animation)
    return String(text[text.range(of: "CubicSolver")!.lowerBound...])
}

add(token: "HLMotion.spring", HLMotion.spring)
add(token: "HLMotion.snap", HLMotion.snap)
add(token: "HLMotion.smooth", HLMotion.smooth, curve: .easeInOut)
add(token: "HLMotion.progress", HLMotion.progress, curve: .easeOut)

// HLPressableButtonStyle.swift, pressAnimation(isPressed:)
add("row.press", .snappy(duration: 0.016))
add("row.release", Spring(response: 0.3, dampingRatio: 0.7))
add("card.press", .easeOut, duration: 0.14)
add("card.release", Spring(response: 0.45, dampingRatio: 0.78))
// HLFloatingPeriodControl.swift
add("lens", Spring(response: 0.32, dampingRatio: 0.72))
// HLValueText.swift, HLComplianceBar.swift
add("number", .snappy(duration: 0.3))
add("compliance", .smooth(duration: 0.4))
add("smooth", .smooth)

// Drawn by the system, measured by nobody: the estimates of UnmeasuredMotion,
// so that a flight can be compared with the spring it is meant to follow.
add("sheet", Spring(response: 0.42, dampingRatio: 0.92))
// The two critically damped springs of CupertinoOverscrollEffect in Compose
// Multiplatform, which rebuilds UIScrollView.
for (name, stiffness) in [("rubberBand.back", 300.0), ("rubberBand.end", 120.0)] {
    add(name, Spring(mass: 1, stiffness: stiffness, damping: 2 * stiffness.squareRoot(), allowOverDamping: true))
}

func rows(_ table: [String: [Double]]) -> String {
    table.sorted { $0.key < $1.key }
        .map { "    \"\($0.key)\": [\($0.value.map { String(format: "%g", $0) }.joined(separator: ", "))]" }
        .joined(separator: ",\n")
}

print("""
{
  "stepMilliseconds": \(step),
  "curves": {
\(rows(curves))
  },
  "impulses": {
\(rows(impulses))
  }
}
""")
