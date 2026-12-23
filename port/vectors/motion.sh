#!/bin/sh
# Writes values/motion.json: the springs and curves of the iOS source at $1 as SwiftUI computes them. Needs a Mac with Swift, no simulator.
set -eu
cd "$(dirname "$0")"
build="$(mktemp -d)"
trap 'rm -rf "$build"' EXIT
cp motion.swift "$build/main.swift"
swiftc -swift-version 5 -o "$build/motion" "$build/main.swift" "$1/HealthLog/DesignSystem/Tokens+Motion.swift"
"$build/motion" > values/motion.json
python3 ../portmap.py --ios "$1" stamp values/motion.json
