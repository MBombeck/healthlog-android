# Fonts and symbols

`build.py` makes `designsystem/src/main/res/font` from Inter and Google Sans Flex, `measure.swift` prints the letter spacing in `Font.kt`. `../symbols/build.py` makes `res/raw/hl_symbols.txt` from Material Symbols Rounded, `../symbols/measure.swift` prints `metrics.json`.

`measure.swift` is an AppKit program: `swiftc -o measure measure.swift`, then `./measure designsystem/src/main/res/font <iOS checkout>/HealthLog/Resources/Localizable.xcstrings`. UIKit on the Mac is no measure for a text below 20 points: it shows everything at 77 percent and spaces the letters for that smaller size, three to five percent wider than the phone. AppKit sets the words in docs/screenshots of the iOS repository as wide as they are there. `../vectors/texts.sh` holds the widths the app is tested against.

`../symbols/measure.swift` needs a Mac with Xcode but no simulator. It runs against UIKit on the Mac, whose symbols have the size they have on the phone:

```
SDK=$(xcrun --sdk macosx --show-sdk-path)
IOS=$SDK/System/iOSSupport
swiftc -target arm64-apple-ios18.0-macabi -sdk $SDK \
    -Fsystem $IOS/System/Library/Frameworks -I $IOS/usr/lib/swift -L $IOS/usr/lib/swift \
    -o measure measure.swift
```

They print numbers. No outline of an Apple font or symbol leaves the Mac.
