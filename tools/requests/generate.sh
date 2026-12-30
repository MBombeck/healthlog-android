#!/bin/sh
# Writes data/src/test/resources/requests/*.json: what the iOS code asks the
# server in each flow, in the world of its own UI tests.
#
#   tools/requests/generate.sh <iOS checkout at the commit in port/ios-ref> [world]
#
# With "world" it only writes testing/hermetic/*.json, the answers behind the
# captures. HL_MOMENT=2026-12-24T08:41:00Z dates them.
#
# Needs a Mac with Swift 6, no simulator and about a gigabyte. The checkout is
# only read. HEAVY may name a command the build runs under.
set -eu
here="$(cd "$(dirname "$0")" && pwd)"
# VALUES writes them somewhere else, to look at a new flow before it replaces anything.
values="${VALUES:-$here/../../data/src/test/resources/requests}"
build="$(mktemp -d)"
trap 'rm -rf "$build"' EXIT

cp -R "$here/Package.swift" "$here/Sources" "$build/"
ios="$(cd "$1" && pwd)"
ln -s "$ios" "$build/ios"
for file in "$1"/HealthLog/App/Hermetic*.swift "$1"/HealthLog/App/Fixture*.swift; do
    sed -e 's/^\( *\)import Foundation$/\1import Foundation\
\1@testable import HealthLogCore/' -e 's/\([^.A-Za-z]\)Date()/\1Date.now/g' "$file" > "$build/Sources/requests/$(basename "$file")"
done
# Rows of Apple Health, which have no counterpart here.
awk '/func seedSkippedRows/ { match($0, /^ */); end = substr($0, 1, RLENGTH) "}"; print $0 "}"; skip = 1; next } skip && $0 == end { skip = 0; next } !skip' \
    "$build/Sources/requests/HermeticFixtures+Sweep.swift" > "$build/sweep" && mv "$build/sweep" "$build/Sources/requests/HermeticFixtures+Sweep.swift"

# The stores are not part of HealthLogCore. What they need of the container is in Stubs.swift.
mkdir "$build/Sources/requests/stores"
for file in Stores/MedicationsStore*.swift Stores/MedicationDetailStore*.swift Stores/ChartDetailStore*.swift \
    MedicalSources/MedicalSource.swift Stores/MedicationVisibilityStore.swift Stores/MedicationSlotMaterializationGate.swift Stores/UndoCoordinator.swift \
    Services/AuthenticatedSessionLease.swift Services/MedicationReminderCompletion.swift Services/MedicationTakeInstant.swift DesignSystem/HLTimeFormat.swift DesignSystem/HLDateFormat.swift DesignSystem/HLAnnouncement.swift \
    Screens/Charts/MetricChartMath.swift Screens/Medications/MedicationQuickIntakeValues.swift \
    WidgetShared/ExternalTakeLog.swift WidgetShared/MedicationDoseVocabulary.swift \
    WatchConnectivity/WatchPayload.swift WatchConnectivity/WatchSnapshot+NextDose.swift WatchConnectivity/WatchSnapshot+Extras.swift \
    WatchConnectivity/WatchSnapshot+Today.swift WatchConnectivity/WatchEntryUnits.swift WatchConnectivity/WatchDoseTracker.swift; do
    for swift in "$build/ios/HealthLog/"$file; do
        awk '/^import / && !done { print; print "@testable import HealthLogCore"; done = 1; next } { print }' "$swift" \
            | awk '/^(public )?extension AppContainer \{/ { skip = 1 } !skip { print } skip && /^\}$/ { skip = 0 }' \
            > "$build/Sources/requests/stores/$(basename "$swift")"
    done
done

# The one number the search of the test world asks its repository for.
{
    echo 'enum RecordSearchRepository {'
    sed -n '/static let firstLimit/p' "$build/ios/HealthLog/Stores/RecordSearchRepository.swift" | grep .
    echo '}'
} > "$build/Sources/requests/stores/RecordSearchRepository.swift"

# Swift 6 finds self in a closure inside a closure, the language mode of this package does not.
fanout="$build/Sources/requests/stores/MedicationsStore+CardCompliance.swift"
sed 's/^\( *\)complianceCardSnapshots\[\$0\] != nil || failed/\1self.complianceCardSnapshots[$0] != nil || self.failed/' "$fanout" > "$build/fanout" && mv "$build/fanout" "$fanout"

# The rules for the watch decide whether the list of today asks for the day before as well.
functions() { # <file> <names>
    file="$build/ios/HealthLog/$1"
    shift
    for name in "$@"; do
        awk -v start="^    (private )?static func $name\\\\(" '$0 ~ start { on = 1 } on { print } on && /^    }/ { exit }' "$file" | grep . || { echo "$file has no $name" >&2; exit 1; }
    done
}
{
    printf 'import Foundation\n@testable import HealthLogCore\n\nextension WatchSnapshot {\n'
    functions WatchConnectivity/WatchSnapshotBuilder.swift plannedDoses nameableUntil isSlot limits dayCalendar
    printf '}\n\nenum MedicationLiveActivityPlan {\n'
    functions LiveActivity/MedicationLiveActivityPlan.swift isOwed takeableUntil isSparse onTimeSpan
    printf '}\n\nextension WatchSnapshot.Dose {\n'
    sed -n '/^    static let takeLead/p' "$build/ios/HealthLog/WatchConnectivity/WatchDoseFrames.swift" | grep .
    echo '}'
} > "$build/Sources/requests/stores/WatchRules.swift"

# A repository the core leaves out, because its answer is declared beside a screen.
{
    echo "import Foundation" && echo "@testable import HealthLogCore"
    grep -v "^import " "$build/ios/HealthLog/Repositories/PasskeyRepository.swift"
    awk '/^public struct PasskeyEntry:/ { on = 1 } on { print } on && /^}$/ { exit }' "$build/ios/HealthLog/Screens/Settings/PasskeyManagementScreen.swift"
} > "$build/Sources/requests/stores/PasskeyRepository.swift"

cd "$build"
${HEAVY:-} swift build -c debug
mkdir -p "$values"
# Fixed, so a default of the machine does not reach a request.
export TZ=Europe/Berlin LC_ALL=en_US.UTF-8
run=".build/debug/requests"
# The world the captures stand in: the boot of the iOS screenshot sweep.
world="$here/../../testing/hermetic"
mkdir -p "$world"
python3 "$here/questions.py" "$ios" > questions
"$run" "$world/sweep.json" --world -uitest-hermetic -uitest-phase8 insightsAccessibility -uitest-marketing -uitest-sweep < questions
python3 "$here/../../port/portmap.py" --ios "$ios" stamp "$world"/*.json
[ "${2:-}" = world ] && exit
"$run" "$values" -uitest-hermetic -uitest-marketing -uitest-sweep -uitest-area-meds -uitest-bp-tod
"$run" "$values" -uitest-auth-journey -uitest-weblogin
"$run" "$values" -uitest-auth-journey -uitest-mfa-challenge
[ -n "${VALUES:-}" ] || python3 "$here/../../port/portmap.py" --ios "$ios" stamp "$values"/*.json
