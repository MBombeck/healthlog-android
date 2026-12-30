#!/bin/sh
# Writes values/blocks.json: the size of every building block as the iOS source at $1 lays it out.
# With a folder as $2 also pictures of them; those hold Apple's font and symbols and stay out of the repository.
# Needs a Mac with Xcode, no simulator.
set -eu
cd "$(dirname "$0")"
source="$1"
ios="$1/HealthLog"
pictures="${2:-}"
build="$(mktemp -d)"
trap 'rm -rf "$build"' EXIT
blocks="
    HLAnnouncement AccessibilityModifiers ComplianceBand CriticalAlarmFailureBanner FeatureDisabledCard HLAdaptiveGrid HLBadge 
    HLButton HLButtonLabel HLButtonPair HLButtonRow HLCard HLCardLabel HLCardMark HLChip HLComplianceBar 
    HLConfirmDestructive HLConfirmGlyph HLContrastClamp HLControlWord HLDateFormat HLDeleteAction HLDiscardGuard 
    HLDisclosureChevron HLEmptyNote HLEmptyState HLFactRow HLFlowLayout HLFormErrorText HLFormField HLFormPicker 
    HLHeadingLine HLIconButton HLIconTextRow HLInlineProgress HLLayout HLLinkButton HLLocalizedKey HLPage 
    HLPressableButtonStyle HLRow HLRow+Kinds HLRowGlyph HLRowLayout HLRowValue HLScreenBackground HLSectionHeader 
    HLSettingsActionRow+Convenience HLSettingsIconChip HLSettingsRow HLSettingsToggleRow HLSheet HLSheetPresence 
    HLSheetScaffold HLSkeleton HLStatGrid HLStatusPill HLTabHeader HLTabHeaderActions HLTextField HLTextLink 
    HLTextRole HLTileActionButton HLTileActionRow HLTimeFormat HLToggleStyle HLToolbarPriority HLValueFormat 
    HLValueText HLWholeWordText HLZoomTransition LiquidGlass Tokens Tokens+Charts Tokens+Layout Tokens+Motion 
    Tokens+Shadow Tokens+Surfaces 
    HLAccessRow HLAnchored HLBeside HLBlockState HLChartLegend HLCompactActionPair HLHeatmapGrid 
    HLHomeCard HLListDetail HLListDetailKind HLMenuLabel HLReadingHero HLRing HLRowActions HLScoreBand HLScoreRing 
    HLScoreRingLockup HLSleepRatingFaces HLSubpageTitle HLSwipeToDismiss 
"
# The silhouette of a row stands in the file of a whole page, the retry of a banner in the file of another banner.
{ echo 'import SwiftUI'; awk '/^struct HLSkeletonRow/ { on = 1 } on { print } on && /^}/ { exit }' "$ios/DesignSystem/HLAsyncListScreen.swift"; } > "$build/HLSkeletonRow.swift"
{ echo 'import SwiftUI'; awk '/^struct HLBannerRetryLabel/ { on = 1 } on { print } on && /^}/ { exit }' "$ios/DesignSystem/HLErrorBanner.swift"; } > "$build/HLBannerRetryLabel.swift"
set -- "$ios/Util/HLNumberFormat.swift" "$ios/Util/AppLanguage.swift" "$ios/Util/HLWeekStart.swift" "$ios/Services/Logger.swift" "$ios/Models/SleepNightRating.swift" blocks-stubs.swift "$build/HLSkeletonRow.swift" "$build/HLBannerRetryLabel.swift" blocks.swift
for name in $blocks; do set -- "$@" "$ios/DesignSystem/$name.swift"; done

app="$build/Blocks.app/Contents"
mkdir -p "$app/MacOS" "$app/Resources"
sdk="$(xcrun --sdk macosx --show-sdk-path)"
support="$sdk/System/iOSSupport"
swiftc -swift-version 6 -D DEBUG -parse-as-library -module-name HealthLog -o "$app/MacOS/blocks" \
    -target arm64-apple-ios26.0-macabi -sdk "$sdk" \
    -Fsystem "$support/System/Library/Frameworks" -I "$support/usr/lib/swift" -L "$support/usr/lib/swift" "$@"
xcrun actool "$ios/Resources/Assets.xcassets" --compile "$app/Resources" --platform macosx --target-device mac \
    --minimum-deployment-target 26.0 --ui-framework-family uikit > "$build/actool.log"
xcrun xcstringstool compile "$ios/Resources/Localizable.xcstrings" --output-directory "$app/Resources"
plutil -create xml1 "$app/Info.plist"
plutil -insert CFBundleIdentifier -string blocks "$app/Info.plist"
plutil -insert CFBundleExecutable -string blocks "$app/Info.plist"
"$app/MacOS/blocks" values/blocks.json "${pictures:--}" -AppleLanguages '(de)'
python3 ../portmap.py --ios "$source" stamp values/blocks.json
