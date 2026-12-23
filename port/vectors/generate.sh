#!/bin/sh
# Writes values/foundation.json with the iOS source at $1, and values/dates.json. Needs a Mac with Swift, no simulator.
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
swiftc -swift-version 6 -o "$build/dates" dates.swift
"$build/dates" > values/dates.json
# The names of the texts follow from their keys, not from Swift; portmap.py makes them.
python3 ../portmap.py --ios "$1" stamp values/foundation.json values/dates.json values/string-names.json
