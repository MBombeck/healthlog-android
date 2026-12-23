#!/bin/sh
# Writes values/*.json: the answers of the iOS source to the inputs in Sources/vectors.
#
#   tools/vectors/generate.sh <iOS checkout at the commit in port/ios-ref>
#
# Needs a Mac with Swift 6, no simulator and no Xcode project. HEAVY may name a
# command the build runs under, for a machine that shares its processors.
set -eu
cd "$(dirname "$0")"
ios="$1/HealthLog"

rm -rf core
mkdir -p core/cut
rsync -a --prune-empty-dirs --include='*/' --include='*.swift' --exclude='*' \
    --exclude='Resources/' "$ios/" core/ios/
rm core/ios/Models/CoachInsight.swift core/ios/Repositories/PasskeyRepository.swift core/ios/Repositories/WithingsRepository.swift

# The iOS package lists its sources one per line; the last block of the target.
sed -n '/sources: \[/,/^            \]/p' "$1/Package.swift" | sed -n 's/^ *"\(.*\)",\{0,1\}$/ios\/\1/p' > core/sources
cat >> core/sources <<'LIST'
ios/DesignSystem/HLTimeFormat.swift
ios/DesignSystem/HLValueFormat.swift
ios/Screens/Charts/MetricChartMath.swift
ios/Screens/Medications/CadenceFormModel.swift
ios/Screens/Medications/MedicationCadenceLogic.swift
ios/WidgetShared/MedicationDoseVocabulary.swift
cut
LIST

# One top-level declaration of a file, from its first line to the closing brace.
cut_block() { # <file> <first line, as a pattern> <indentation>
    awk -v start="^${3:-}$2" -v stop="^${3:-}}" '$0 ~ start { on = 1 } on { print } on && $0 ~ stop { exit }' "$ios/$1" | grep . \
        || { echo "$1 has no $2" >&2; exit 1; }
}
{
    echo 'import Charts'
    echo 'import SwiftUI'
    cut_block Screens/Charts/MetricChartScale.swift 'enum MetricChartScale'
    cut_block Screens/Charts/MetricChartScale.swift 'enum MetricDurationFormat'
    cut_block Screens/Charts/MetricChartReferenceLines.swift 'extension MetricChartMath'
    cut_block Screens/Charts/MetricChartReferenceLines.swift 'struct MetricTargetBand'
    cut_block Screens/Charts/MetricChartReferenceLines.swift 'extension MetricKind'
    echo 'protocol HLRangeOption {}'
    cut_block DesignSystem/HLRangePicker.swift 'enum HLTimeRange'
    echo 'public enum ChartDetailStore {'
    cut_block Stores/ChartDetailStore.swift 'public enum Range' '    '
    echo '}'
} > core/cut/Charts.swift
{
    echo 'import SwiftUI'
    # Named by the code below, reached by no input.
    echo 'struct MedicationDraft { let name: String, doseStrength: String? }'
    echo 'enum MedicationPlanText { static func line(_: MedicationSchedule) -> String? { nil } }'
    cut_block Screens/Medications/AddMedicationSheet.swift 'enum MedicationFormLogic'
    cut_block Screens/Medications/MedicationScheduleRows.swift 'enum MedicationScheduleRows'
    cut_block Screens/Medications/MedicationScheduleRows.swift 'extension MedicationScheduleDTO'
} > core/cut/Medications.swift

mkdir -p values
# TZ and the language are fixed: a default of the device must not reach the values.
TZ=UTC LC_ALL=en_US.UTF-8 ${HEAVY:-} swift run -c debug vectors values
