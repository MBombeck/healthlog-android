#!/bin/sh
# Writes values/chart-ticks.json: the ticks and domains Swift Charts chooses on its own, and where it puts the plot.
# With a folder as $2 also pictures of the blood pressure chart, drawn by the iOS source at $1, to lay beside a capture;
# those hold Apple's font and stay out of the repository.
# Needs a Mac with Xcode, no simulator.
set -eu
cd "$(dirname "$0")"
source="$1"
ios="$1/HealthLog"
pictures="${2:-}"
build="$(mktemp -d)"
trap 'rm -rf "$build"' EXIT
{
    echo 'public enum MetricKind: String, CaseIterable, Sendable {'
    awk '/^public enum MetricKind/ { on = 1 } on && /^    case/ { print } on && /^    (public|static|var)/ { exit }' "$ios/Models/Measurement.swift"
    echo '}'
} > "$build/MetricKind.swift"
blocks="$(sed -n '/^blocks="/,/^"/p' blocks.sh | sed '1d;$d')"
# The silhouette of a row stands in the file of a whole page, the retry of a banner in the file of another banner.
{ echo 'import SwiftUI'; awk '/^struct HLSkeletonRow/ { on = 1 } on { print } on && /^}/ { exit }' "$ios/DesignSystem/HLAsyncListScreen.swift"; } > "$build/HLSkeletonRow.swift"
{ echo 'import SwiftUI'; awk '/^struct HLBannerRetryLabel/ { on = 1 } on { print } on && /^}/ { exit }' "$ios/DesignSystem/HLErrorBanner.swift"; } > "$build/HLBannerRetryLabel.swift"
set -- "$ios/Util/HLNumberFormat.swift" "$ios/Util/AppLanguage.swift" "$ios/Util/HLWeekStart.swift" "$ios/Services/Logger.swift" "$ios/Models/SleepNightRating.swift" "$ios/Models/RecordedNumber.swift" blocks-stubs.swift "$build/HLSkeletonRow.swift" "$build/HLBannerRetryLabel.swift" charts.swift "$build/MetricKind.swift" \
    "$ios/Screens/Charts/MetricChartContent.swift" "$ios/Screens/Charts/MetricChartReferenceLines.swift"
for name in $blocks HLChartStyle+Marks HLChartScrubber HLChartAxis HLChartReferenceLines HLChartDateAxis; do set -- "$@" "$ios/DesignSystem/$name.swift"; done

app="$build/Charts.app/Contents"
mkdir -p "$app/MacOS" "$app/Resources"
sdk="$(xcrun --sdk macosx --show-sdk-path)"
support="$sdk/System/iOSSupport"
swiftc -swift-version 5 -D DEBUG -parse-as-library -module-name HealthLog -o "$app/MacOS/charts" \
    -target arm64-apple-ios26.0-macabi -sdk "$sdk" \
    -Fsystem "$support/System/Library/Frameworks" -I "$support/usr/lib/swift" -L "$support/usr/lib/swift" "$@"
xcrun actool "$ios/Resources/Assets.xcassets" --compile "$app/Resources" --platform macosx --target-device mac \
    --minimum-deployment-target 26.0 --ui-framework-family uikit > "$build/actool.log"
xcrun xcstringstool compile "$ios/Resources/Localizable.xcstrings" --output-directory "$app/Resources"
plutil -create xml1 "$app/Info.plist"
plutil -insert CFBundleIdentifier -string charts "$app/Info.plist"
plutil -insert CFBundleExecutable -string charts "$app/Info.plist"
"$app/MacOS/charts" values/chart-ticks.json "${pictures:--}" -AppleLanguages '(de)'
python3 ../portmap.py --ios "$source" stamp values/chart-ticks.json
