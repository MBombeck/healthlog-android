# Expected values from the iOS code

`values/*.json` holds what the iOS app answers to 6,600 inputs: which doses a plan has around both changes of the clocks in seven time zones, when a dose is due, which dose an intake counts for, what a medication card says and which dose a tap on it books, what the ledger of settled doses makes of writes and pushes, the axes of a chart, the decoding of server answers (broken ones too), what the form for a new medication holds and sends after 256 courses of input, and values, units, clocks and durations, metric and imperial. The formats run in fourteen languages and regions in depth, and briefly in every region the five languages of the interface pair with: English on a phone in Germany is `en_DE`, 204 pairs that write in some forty ways.

The values are not typed and not computed by the Kotlin side. This package builds the original Swift files of an iOS checkout and runs them. The Kotlin tests read the same rows and have to answer the same, numbers to the last bit: `*VectorTest.kt` in `:core` and `:feature:medications`, and `CoreFormatVectorTest` in `:designsystem`.

## Writing them again

```
tools/vectors/generate.sh <iOS checkout at the commit in port/ios-ref>
git diff --stat tools/vectors/values
```

It needs a Mac with Swift 6 and about half a gigabyte for the build, no simulator. The run is repeatable: without a change in the Swift code the files stay the same. A new macOS can bring new language data; then only `formats.json` changes, and `CoreFormatVectorTest` says whether Android follows. How iOS writes the five languages of the interface stands in `AppleRegions.kt`, because every Android version brings other language data; for the languages without texts of their own `AppleSpelling` in `IcuFormats.kt` corrects what ICU spells differently.

- `generate.sh` copies the Swift files to `core/ios` and cuts what is pure out of a few view files (`core/cut`): the chart scale, the periods, the rules of the medication form, of the cards and of the page of a medication (`cut/Cards.swift`), and the values, rules and save of its sheet, which run here as a class without the view (`cut/Form.swift`). Both folders are ignored by git and never part of the app.
- `Sources/vectors` holds the inputs. A new rule gets a row there, not a number in a Kotlin test. A key that no Kotlin test reads fails the run, so an answer cannot go unchecked.
- `HEAVY=<command>` runs the build under a limiter, for a machine that shares its processors.

`port/vectors` is the smaller sibling for the helpers of `util`: rounding, dates as text, plain numbers.
