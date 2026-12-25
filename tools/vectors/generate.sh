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
rm -f core/ios/Models/CoachInsight.swift core/ios/Repositories/PasskeyRepository.swift core/ios/Repositories/WithingsRepository.swift

# The iOS package lists its sources one per line; the last block of the target.
sed -n '/sources: \[/,/^            \]/p' "$1/Package.swift" | sed -n 's/^ *"\(.*\)",\{0,1\}$/ios\/\1/p' > core/sources
cat >> core/sources <<'LIST'
ios/DesignSystem/HLTimeFormat.swift
ios/DesignSystem/HLValueFormat.swift
ios/Models/MedicationReminderDelivery.swift
ios/Models/MedicationReminderRunway.swift
ios/Screens/Charts/MetricChartMath.swift
ios/Screens/Medications/CadenceFormModel.swift
ios/Screens/Medications/ActiveMedicationsSection+AdHocResolution.swift
ios/Screens/Medications/MedicationCadenceLogic.swift
ios/Screens/Medications/MedicationLowStockTrigger.swift
ios/Services/MedicationReminderCompletion.swift
ios/Services/MedicationReminderSlot.swift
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
    echo 'enum HLRowDetail { static func joined(_: [String?]) -> String? { nil } }'
    echo 'enum MedicationRhythmText { static func line(_: ScheduleEntry) -> String? { nil } }'
    echo 'enum MedicationPlanText { static func line(_: MedicationSchedule) -> String? { nil } }'
    cut_block Screens/Medications/AddMedicationSheet.swift 'enum MedicationFormLogic'
    cut_block Screens/Medications/MedicationScheduleRows.swift 'enum MedicationScheduleRows'
    cut_block Screens/Medications/MedicationScheduleRows.swift 'extension MedicationScheduleDTO'
} > core/cut/Medications.swift

# The rules of the medication cards and pages, out of the views that hold them.
members() { # <file> <type> <first lines, as patterns>
    file=$1 type=$2
    shift 2
    echo "$type {"
    for member in "$@"; do cut_block "$file" "$member" '    '; done
    echo '}'
}
{
    echo 'import SwiftUI'
    cut_block Screens/Medications/MedicationQuickIntakeValues.swift 'enum MedicationDueRule'
    members Screens/Medications/ActiveMedicationsSection.swift 'enum ActiveMedicationsSection' \
        'nonisolated static func lastTakenAt' 'nonisolated static func snoozedUntil' 'nonisolated static func serverWindowStatus' \
        'nonisolated static func resolveDispatchDose'
    members Screens/Medications/ActiveMedicationRow.swift 'enum MedicationCard' \
        'nonisolated static func resolveWindowStatus' 'nonisolated static func computeNextDose'
    members Screens/Medications/MedicationDetailScreen+Sections.swift 'enum MedicationHeroSection' \
        'nonisolated static func lastTaken' 'nonisolated static func latestTake' 'nonisolated static func nextDose'
    members Screens/Medications/MedicationHeroNextDose.swift 'extension MedicationHeroSection' \
        'enum NextWording' 'nonisolated static func nextWording' 'private nonisolated static func isSameSlot' 'nonisolated static func livePhase'
    members Screens/Medications/MedicationDetailDoseActions.swift 'enum MedicationDetailDoseActions' \
        'nonisolated static func offersActions' 'nonisolated static func currentOpenDose' 'nonisolated static func openDose' 'nonisolated static func look'
    members Screens/Medications/MedicationInventorySection.swift 'enum MedicationInventorySection' \
        'nonisolated static func isEmpty' 'enum SummaryLine' 'nonisolated static func summaryLine' 'nonisolated static func capacityDoseString' \
        'nonisolated static func expiredUnitsString' 'nonisolated static func remainingDoseString' 'nonisolated static func runwayWithinThreshold' \
        'nonisolated static func doseString'
    # Two functions of one name; the first is taken above.
    awk '/nonisolated static func doseString.*units: Double,/ { on = 1; print "extension MedicationInventorySection {" } on { print } on && /^    }/ { print "}"; exit }' \
        "$ios/Screens/Medications/MedicationInventorySection.swift"
} > core/cut/Cards.swift

# The closure that opens on a line, as the body of a function.
cut_closure() { # <file> <opening line, as a pattern> <signature>
    echo "    $3 {"
    awk -v start="$2" '!on && $0 ~ start { on = 1; match($0, /^ */); depth = RLENGTH; next }
        on { match($0, /^ */); if (RLENGTH == depth && $0 ~ /^ *}/) exit; print }' "$ios/$1" | grep . || { echo "$1 has no $2" >&2; exit 1; }
    echo '    }'
}
# The form for a new medication without its view: the values it holds, its rules and its save, line by line.
form=Screens/Medications/AddMedicationSheet.swift
{
    echo 'import SwiftUI'
    cut_block Screens/Medications/EditMedicationFormState.swift 'enum MedicationTrackIntakeWrite'
    cut_block Screens/Medications/EditMedicationFormState.swift 'enum MedicationEditorFocus'
    cut_block Screens/Medications/MedicationTrackIntakeSection.swift 'struct MedicationTrackIntakeFormValue'
    cut_block Screens/Medications/MedicationTreatmentClassOption.swift 'enum MedicationTreatmentClassOption'
    cut_block Screens/Medications/MedicationDeliveryFormOption.swift 'enum MedicationDeliveryFormOption'
    cut_block $form 'struct ScheduleTimeRow'
    cut_block $form 'enum MedicationCategoryOption'
    # The row of the category without its words and its list. A new one is made by the server, which no input reaches.
    cut_block Screens/Medications/MedicationCategoryPick.swift 'struct MedicationCategoryPick' \
        | awk '/^    init.*EditMedicationFormState/ || /^    var displayName/ || /^    static func options/ { skip = 1 } !skip { print } /^    }/ { skip = 0 }'
    echo 'struct FormContainer { let medicationsRepo: MedicationsRepository }'
    echo 'final class MedicationCategoriesModel {'
    echo '    var newName = ""'
    echo '    func resolve(_ pick: MedicationCategoryPick, repo _: MedicationsRepository?) throws -> MedicationCategoryPick { pick }'
    cut_block Screens/Medications/MedicationCategoryPick.swift 'func isValid' '    '
    cut_block Screens/Medications/MedicationCategoryPick.swift 'nonisolated static func shown' '    '
    echo '}'
    echo 'enum CadenceWeekdayChips {'
    cut_block Screens/Medications/CadencePicker.swift 'static func toggled' '    '
    echo '}'
    echo 'nonisolated(unsafe) var heldNow = Date.now, heldZone = TimeZone.gmt'
    echo 'enum CourseWindowRow {'
    cut_block Screens/Medications/CourseWindowRow.swift 'nonisolated static func today' '    ' | sed 's/= \.now/= heldNow/; s/ProfileDay\.timeZone/heldZone/'
    cut_block Screens/Medications/CourseWindowRow.swift 'nonisolated static func normalized' '    '
    echo '}'
    echo 'final class AddMedicationForm {'
    echo '    final class Store {'
    echo '        enum WriteOutcome { case success, queued, failed(HLError) }'
    echo '        var medications: [Medication] = [], bodies: [MedicationsRepository.MedicationCreate] = []'
    echo '        func create(_ body: MedicationsRepository.MedicationCreate) -> WriteOutcome { bodies.append(body); return .success }'
    echo '    }'
    echo '    let store = Store(), container: FormContainer? = nil'
    echo '    let onSaved: () -> Void = {}'
    sed -n 's/^    @State private var/    var/p' "$ios/$form"
    for part in 'private var isOneShot' 'private var formFingerprint' 'private var isDirty' 'private func enforceTimeConstraints' \
        'private var isValid' 'private func save' 'private var parsedDosesPerUnit'; do
        cut_block $form "$part" '    '
    done | sed 's/^    private /    /; s/ async//; s/await //'
    cut_closure $form 'onChange.of: cadenceKind' 'func cadenceKindChanged(_ oldKind: CadenceKind, _ newKind: CadenceKind)'
    cut_closure Screens/Medications/CourseWindowRow.swift 'onChange.of: startsOn' 'func startsOnChanged(_ newStart: Date?)'
    cut_closure Screens/Medications/CourseWindowRow.swift 'set: . noEnd in' 'func setNoEnd(_ noEnd: Bool)' | sed 's/Self\./CourseWindowRow./'
    cut_closure Screens/Medications/InjectionSiteTrackingSection.swift 'set: . isOn in' 'func setAllowed(_ isOn: Bool, site: InjectionSite)'
    echo '}'
} > core/cut/Form.swift


mkdir -p values
# TZ and the language are fixed: a default of the device must not reach the values.
TZ=UTC LC_ALL=en_US.UTF-8 ${HEAVY:-} swift run -c debug vectors values
python3 ../../port/portmap.py --ios "$1" stamp values/*.json
