#!/bin/sh
# Writes data/src/test/resources/requests/*.json: what the iOS code asks the
# server in each flow, in the world of its own UI tests.
#
#   tools/requests/generate.sh <iOS checkout at the commit in port/ios-ref>
#
# Needs a Mac with Swift 6, no simulator and about a gigabyte. The checkout is
# only read. HEAVY may name a command the build runs under.
set -eu
here="$(cd "$(dirname "$0")" && pwd)"
values="$here/../../data/src/test/resources/requests"
build="$(mktemp -d)"
trap 'rm -rf "$build"' EXIT

cp -R "$here/Package.swift" "$here/Sources" "$build/"
ios="$(cd "$1" && pwd)"
ln -s "$ios" "$build/ios"
for file in "$1"/HealthLog/App/Hermetic*.swift "$1"/HealthLog/App/FixtureSwitches.swift; do
    sed 's/^\( *\)import Foundation$/\1import Foundation\
\1@testable import HealthLogCore/' "$file" > "$build/Sources/requests/$(basename "$file")"
done
# Rows of Apple Health, which have no counterpart here.
awk '/func seedSkippedRows/ { match($0, /^ */); end = substr($0, 1, RLENGTH) "}"; print $0 "}"; skip = 1; next } skip && $0 == end { skip = 0; next } !skip' \
    "$build/Sources/requests/HermeticFixtures+Sweep.swift" > "$build/sweep" && mv "$build/sweep" "$build/Sources/requests/HermeticFixtures+Sweep.swift"

# The stores are not part of HealthLogCore. What they need of the container is in Stubs.swift.
mkdir "$build/Sources/requests/stores"
for file in Stores/MedicationsStore*.swift Stores/MedicationDetailStore*.swift Stores/ChartDetailStore*.swift \
    Stores/MedicationVisibilityStore.swift Stores/MedicationSlotMaterializationGate.swift Stores/UndoCoordinator.swift \
    Services/AuthenticatedSessionLease.swift Services/MedicationReminderCompletion.swift Services/MedicationTakeInstant.swift DesignSystem/HLTimeFormat.swift \
    Screens/Charts/MetricChartMath.swift Screens/Medications/MedicationQuickIntakeValues.swift \
    WidgetShared/ExternalTakeLog.swift WidgetShared/MedicationDoseVocabulary.swift; do
    for swift in "$build/ios/HealthLog/"$file; do
        awk '/^import / && !done { print; print "@testable import HealthLogCore"; done = 1; next } { print }' "$swift" \
            | awk '/^(public )?extension AppContainer \{/ { skip = 1 } !skip { print } skip && /^\}$/ { skip = 0 }' \
            > "$build/Sources/requests/stores/$(basename "$swift")"
    done
done

cd "$build"
${HEAVY:-} swift build -c debug
mkdir -p "$values"
# Fixed, so a default of the machine does not reach a request.
export TZ=Europe/Berlin LC_ALL=en_US.UTF-8
run=".build/debug/requests"
"$run" "$values" -uitest-hermetic -uitest-marketing -uitest-sweep -uitest-area-meds -uitest-bp-tod
"$run" "$values" -uitest-auth-journey -uitest-weblogin
"$run" "$values" -uitest-auth-journey -uitest-mfa-challenge
python3 "$here/../../port/portmap.py" --ios "$ios" stamp "$values"/*.json
