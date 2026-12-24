# What iOS 1.7.3 makes of the start page, Insights, the coach, the reports and the records

The rest of the port is checked against the release in `port/ios-ref`. These areas follow 1.7.3 already, so their values come from that code and stand apart until the reference moves.

`generate.sh <iOS checkout, 1.7.3>` builds `HealthLogCore` of the checkout, without a simulator, and writes `data/src/test/resources/overview/`:

- `models.json`: every JSON text of the iOS tests, and those of `more.json`, read by every model the same test file names (`types.txt`). Each case holds every field of the value, or that iOS refuses the text, and what it writes again. `OverviewModelsTest` reads the same texts.
- `crisis.json`: what the emergency gate of the coach says to each prompt of `CrisisGatePrompts.jsonl`.
- one file for each flow of `Flows.swift`: the requests iOS sends, the answers from `answers.json`, and every field of what it made of them. `OverviewReplayTest` runs the same flows.
- one file for each flow of `Stores.swift` and `MoreStores.swift`: the same for the stores behind the pages, with what a store shows after each step. The stores are copied out of the checkout for this. `OverviewStoresReplayTest` and `OverviewMoreStoresReplayTest` take the same steps.

A flow whose answer differs from the usual one has its own in `answers.json`, named by the flow and the address. A request nobody has an answer for is named while the tool runs.

`Tell.swift` and `Tell.kt` turn a value into lines, "asks[0].kind" is "WEIGHT". They have to stay alike.
