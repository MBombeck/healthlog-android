# What the iOS app asks the server

`data/src/test/resources/requests/*.json` holds one file per flow: every request the iOS code sends, with method, path, query, headers and body, the answer it got, and what it made of the answer. `RequestReplayTest` in `:data` runs the same flows with the Kotlin code against a server that gives the same answers, and has to send the same requests and read the same things.

Nothing in the files is typed by hand. This package builds `HealthLogCore` of an iOS checkout and the fixture world of its UI tests (`HealthLog/App/Hermetic*.swift`) and runs both without a simulator. That world answers no write, so `main.swift` answers those itself, in the shape of `docs/api/openapi.yaml`.

```
tools/requests/generate.sh <iOS checkout at the commit in port/ios-ref>
git diff --stat data/src/test/resources/requests
```

The rows of the world are dated from today, so the answers change with every run. The requests must not: a flow that asks for something else is a change of iOS that Kotlin has to follow.
