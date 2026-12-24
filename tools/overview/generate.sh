#!/bin/sh
# Writes the vectors and flows of the start page, Insights, the coach, the
# reports and the records, from the code of an iOS checkout.
#
#   tools/overview/generate.sh <iOS checkout, 1.7.3>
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
# The stores of the pages, and the plain rules they need. Four pieces are cut out of files that need the whole app.
app="$ios/HealthLog"
for file in "$app"/Stores/DashboardLayoutStore.swift "$app"/Stores/DashboardStore*.swift "$app"/Stores/MeasurementsRepository+TileFallback.swift \
    "$app"/Screens/Dashboard/DashboardEmptyTilePolicy.swift "$app"/Screens/Dashboard/Tiles/DashboardPulseTileSource.swift \
    "$app"/Services/AuthenticatedSessionLease.swift "$app"/Stores/TimelineStore.swift "$app"/Screens/Timeline/TimelineWindow.swift \
    "$app"/Screens/Timeline/TimelineMedications.swift "$app"/Screens/Timeline/TimelineLanes.swift "$app"/Screens/Timeline/TimelineSummary.swift \
    "$app"/Stores/ReportSelectionStore.swift "$app"/Stores/UnifiedSharingStore.swift "$app"/Stores/UnifiedSharingStore+Outputs.swift \
    "$app"/Stores/UnifiedSharingStore+VisitWindow.swift "$app"/FHIR/FHIRExportSource.swift "$app"/Services/PDF/ReportLocale+Language.swift \
    "$app"/Stores/DailyDigestStore*.swift "$app"/Stores/DismissedHintsStore.swift "$app"/Stores/HealthScoreStore*.swift "$app"/Stores/HealthScoreConfigStore.swift \
    "$app"/Stores/PersonalRecordsStore.swift "$app"/Stores/RevalidationGate.swift "$app"/Services/PersonalRecords/StreakComputer.swift \
    "$app"/Stores/ShareLinkStore.swift "$app"/Stores/StepUpRetry.swift "$app"/Stores/CoachConversationHistoryStore.swift "$app"/Stores/CoachFactsStore.swift \
    "$app"/Stores/DerivedInsightsStore.swift "$app"/Stores/CorrelationsDiscoveryStore.swift "$app"/Stores/DailyBriefingStore.swift; do
    sed "$core" "$file" > "$build/Sources/overview/$(basename "$file")"
done
{
    printf 'import Foundation\n@testable import HealthLogCore\n\n'
    sed -n '/^public enum ReportLocale:/,/^}/p' "$app/Services/PDF/DoctorReportSpec.swift"
    sed -n '/^enum ShareLinkDateFormat {/,/^}/p' "$app/Screens/Settings/Sub/ShareWithClinicianScreen.swift"
    printf 'enum ChartDetailStore {\n'
    sed -n '/func measurementsFromSeriesPoints/,/^    }/p' "$app/Stores/ChartDetailStore+Loading.swift"
    printf '}\n'
} > "$build/Sources/overview/Pieces.swift"
python3 "$here/cases.py" "$ios" "$here/types.txt" "$here/more.json" > "$build/cases.json"

cd "$build"
${HEAVY:-} swift build -c debug
values="$root/data/src/test/resources/overview"
mkdir -p "$values"
export TZ=Europe/Berlin LC_ALL=en_US.UTF-8
.build/debug/overview "$build/cases.json" "$ios/HealthLogTests/Resources/CrisisGatePrompts.jsonl" "$here/answers.json" \
    "$values" "$values"
