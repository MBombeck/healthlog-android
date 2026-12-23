#!/bin/sh
# Writes values/tokens.json: the design tokens as the iOS source at $1 computes them. Needs a Mac with Swift, no simulator.
set -eu
cd "$(dirname "$0")"
ios="$1/HealthLog/DesignSystem"
build="$(mktemp -d)"
trap 'rm -rf "$build"' EXIT
python3 ../tokens.py --ios "$1" --probe > "$build/main.swift"
# The heading rule needs UIKit and holds no token.
echo 'import SwiftUI
extension View { func hlHeadingLine() -> some View { self } }' > "$build/heading.swift"
swiftc -swift-version 5 -o "$build/tokens" "$build/main.swift" "$build/heading.swift" \
    "$ios/Tokens.swift" "$ios/Tokens+Charts.swift" "$ios/Tokens+Layout.swift" "$ios/Tokens+Surfaces.swift" \
    "$ios/HLLayout.swift" "$ios/HLTextRole.swift"
"$build/tokens" > values/tokens.json
python3 ../portmap.py --ios "$1" stamp values/tokens.json
