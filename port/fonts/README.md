# Fonts and symbols

`build.py` makes `designsystem/src/main/res/font` from Inter and Google Sans Flex, `measure.swift` prints the letter spacing in `Font.kt`. `../symbols/build.py` makes `res/raw/hl_symbols.txt` from Material Symbols Rounded, `../symbols/measure.swift` prints `metrics.json`.

The Swift programs need a Mac with Xcode but no simulator. They run against UIKit on the Mac, whose texts and symbols have the size they have on the phone:

```
SDK=$(xcrun --sdk macosx --show-sdk-path)
IOS=$SDK/System/iOSSupport
swiftc -target arm64-apple-ios18.0-macabi -sdk $SDK \
    -Fsystem $IOS/System/Library/Frameworks -I $IOS/usr/lib/swift -L $IOS/usr/lib/swift \
    -o measure measure.swift
```

They print numbers. No outline of an Apple font or symbol leaves the Mac.
