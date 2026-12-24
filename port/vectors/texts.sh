#!/bin/sh
# Writes values/texts.json: how wide San Francisco sets the texts of the iOS source at $1. Needs a Mac with Swift, no simulator.
set -eu
cd "$(dirname "$0")"
build="$(mktemp -d)"
trap 'rm -rf "$build"' EXIT
cp texts.swift "$build/main.swift"
swiftc -swift-version 5 -o "$build/texts" "$build/main.swift"
"$build/texts" "$1/HealthLog/Resources/Localizable.xcstrings" > values/texts.json
python3 ../portmap.py --ios "$1" stamp values/texts.json
