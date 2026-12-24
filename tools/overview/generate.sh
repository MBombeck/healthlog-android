#!/bin/sh
# Writes the vectors and flows of the start page, Insights, the coach, the
# reports and the records, from the code of an iOS checkout.
#
#   tools/overview/generate.sh <iOS checkout at the commit in port/ios-ref>
#
# Needs a Mac with Swift 6 and no simulator. The checkout is only read. HEAVY
# may name a command the build runs under.
set -eu
here="$(cd "$(dirname "$0")" && pwd)"
root="$here/../.."
ios="$(cd "$1" && pwd)"
build="${BUILD:-$(mktemp -d)}"
[ -n "${BUILD:-}" ] || trap 'rm -rf "$build"' EXIT

rm -rf "$build/Sources"
cp -R "$here/Package.swift" "$here/Sources" "$build/"
[ -e "$build/ios" ] || ln -s "$ios" "$build/ios"
{
    printf '@testable import HealthLogCore\n\nlet readers: [Reader] = [\n'
    sed 's/.*/    reader(&.self),/' "$here/types.txt"
    printf ']\n'
} > "$build/Sources/overview/Types.swift"
core="s/^\( *\)import Foundation\$/\1import Foundation\\
\1@testable import HealthLogCore/"
for file in "$root/tools/requests/Sources/requests/Recorder.swift" \
    "$ios"/HealthLog/Services/AI/CoachServerService*.swift "$ios"/HealthLog/Services/AI/CoachLaunchScope.swift "$ios"/HealthLog/Services/AI/CrisisGate*.swift; do
    case "$file" in
        */Recorder.swift) cp "$file" "$build/Sources/overview/" ;;
        *Notice.swift) ;;
        *) sed "$core" "$file" > "$build/Sources/overview/$(basename "$file")" ;;
    esac
done
python3 "$here/cases.py" "$ios" "$here/types.txt" "$here/more.json" > "$build/cases.json"

cd "$build"
${HEAVY:-} swift build -c debug
values="$root/data/src/test/resources/overview"
mkdir -p "$values"
export TZ=Europe/Berlin LC_ALL=en_US.UTF-8
.build/debug/overview "$build/cases.json" "$ios/HealthLogTests/Resources/CrisisGatePrompts.jsonl" "$here/answers.json" \
    "$values" "$values"
python3 "$root/port/portmap.py" --ios "$ios" stamp "$values"/*.json
