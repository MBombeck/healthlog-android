# What the iOS app asks the server

`data/src/test/resources/requests/*.json` holds one file per flow: every request the iOS code sends, with method, path, query, headers and body, the answer it got, and what it made of the answer. `RequestReplayTest` and `StoreReplayTest` in `:data` run the same flows with the Kotlin code against a server that gives the same answers, and have to send the same requests and say the same things.

Nothing in the files is typed by hand. This package builds `HealthLogCore` of an iOS checkout and the fixture world of its UI tests (`HealthLog/App/Hermetic*.swift`) and runs both without a simulator. That world answers no write and leaves some reads empty, so `main.swift` answers those itself, in the shape of `docs/api/openapi.yaml`. `BodyData.swift` holds the flows of labs, documents, visits, readings, nutrition and workouts, `Vault.swift` the uploads, what a model reads in the background, the conversation about a document and the lab reports. `Stores.swift` does the same one level higher: it runs the stores of the medication and blood pressure pages and notes after each step what a page would show.

```
tools/requests/generate.sh <iOS checkout at the commit in port/ios-ref>
git diff --stat data/src/test/resources/requests
```

The rows of the world are dated from today, so the answers change with every run; each file names its moment, and the tests hold their clock at it. The requests must not change: a flow that asks for something else is a change of iOS that Kotlin has to follow.
