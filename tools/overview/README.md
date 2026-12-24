# What iOS makes of the start page, Insights, the coach, the reports and the records

`tools/values.sh` runs this with the others when the release in `port/ios-ref` moves.

`generate.sh <iOS checkout>` builds `HealthLogCore` of the checkout, without a simulator, and writes `data/src/test/resources/overview/`:

- `models.json`: every JSON text of the iOS tests, and those of `more.json`, read by every model the same test file names (`types.txt`). Each case holds every field of the value, or that iOS refuses the text, and what it writes again. `OverviewModelsTest` reads the same texts.
- `crisis.json`: what the emergency gate of the coach says to each prompt of `CrisisGatePrompts.jsonl`.
- one file for each flow of `Flows.swift`: the requests iOS sends, the answers from `answers.json`, and every field of what it made of them. `OverviewReplayTest` runs the same flows.

`Tell.swift` and `Tell.kt` turn a value into lines, "asks[0].kind" is "WEIGHT". They have to stay alike.
