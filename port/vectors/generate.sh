#!/bin/sh
# Writes values/foundation.json with the iOS source at $1. Needs a Mac with Swift, no simulator.
set -eu
cd "$(dirname "$0")"
ios="$1/HealthLog"
build="$(mktemp -d)"
trap 'rm -rf "$build"' EXIT
swiftc -swift-version 6 -o "$build/vectors" main.swift \
    "$ios/Util/HLNumberFormat.swift" \
    "$ios/Util/JSONDecoder+HLDefault.swift" \
    "$ios/Models/MedicationDoseHistory.swift"
"$build/vectors" > values/foundation.json
