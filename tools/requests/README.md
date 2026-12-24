# What the iOS app asks the server

`data/src/test/resources/requests/*.json` holds one file per flow: every request the iOS code sends, with method, path, query, headers and body, the answer it got, and what it made of the answer. `RequestReplayTest` and `StoreReplayTest` in `:data` run the same flows with the Kotlin code against a server that gives the same answers, and have to send the same requests and say the same things.

Nothing in the files is typed by hand. This package builds `HealthLogCore` of an iOS checkout and the fixture world of its UI tests (`HealthLog/App/Hermetic*.swift`) and runs both without a simulator. That world answers no write and leaves some reads empty, so `main.swift` answers those itself, in the shape of `docs/api/openapi.yaml`. `BodyData.swift` holds the flows of labs, documents, visits, readings, nutrition and workouts, `Vault.swift` the uploads, what a model reads in the background, the conversation about a document and the lab reports. `Stores.swift` does the same one level higher: it runs the stores of the medication and blood pressure pages and notes after each step what a page would show.

```
tools/requests/generate.sh <iOS checkout at the commit in port/ios-ref>
git diff --stat data/src/test/resources/requests
```

The rows of the world are dated from today, so the answers change with every run; each file names its moment, and the tests hold their clock at it. The requests must not change: a flow that asks for something else is a change of iOS that Kotlin has to follow.

## The world behind the captures

`testing/hermetic/sweep.json` holds every answer that world gives to a read, in English, German and Korean, for one moment. `HermeticWorld` in `:testing` answers with it, so a capture of this app shows the same person as the capture of the iPhone `port/treediff.py` compares it with. Once a run of the iPhone has been taken in that wrote down its requests, its own answers take the place of this file, capture by capture.

```
HL_MOMENT=2027-01-10T08:41:00Z tools/requests/generate.sh <iOS checkout> world
```

It is asked every path the iOS source names (`questions.py`) and the lines of `questions.txt`, which holds the reads whose answer depends on their query. `{id}` stands for each id in the answer of the path before it. HL_MOMENT is the moment of the iPhone captures; without it the world is dated from now.
