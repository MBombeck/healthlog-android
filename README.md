# HealthLog for Android

The HealthLog app for Android. It is the iPhone app in another language and follows it release by release: same pages, same texts, same behaviour. It needs a self-hosted HealthLog server.

Early work, nothing to install yet.

## How it is built

The Swift files of the [iOS app](https://github.com/MBombeck/healthlog-iOS) are transferred to Kotlin and Jetpack Compose file by file, with the same names. `port/ios-ref` names the iOS release this code corresponds to, `port/map.tsv` lists every Swift file with its Kotlin counterpart, and [PORTING.md](PORTING.md) holds the rules.

| Module | Holds |
|---|---|
| `:core` | models, rules, formats; no Android import |
| `:data` | network, cache, outbox, repositories, stores |
| `:designsystem` | every building block, drawn on Compose Foundation |
| `:platform` | Keystore, browser sign-in, background work, Health Connect, widgets |
| `:feature:medications`, `:feature:charts`, `:feature:signin` | the screens |
| `:app` | puts them together |
| `:testing` | captures, guards and the worked examples of the rulebook; not part of the app |

Android 9 and later. Building needs JDK 21 and the Android SDK 37.1:

```
./gradlew :core:test testDebugUnitTest :app:lintDebug :app:assembleDebug
```

The application id is a placeholder and stands in one line of `gradle.properties`.

## What CI checks

Every pull request builds the app, runs the tests on the JVM and keeps the captures of all screens as an artifact: a picture in four variants, and beside it the accessibility tree as JSON.

| Guard | Fails when |
|---|---|
| port-drift, `port/portmap.py check` | a Swift file has no row, has changed, or was transferred without one of its declarations |
| forbidden, `port/forbidden.py` | Material components, Apple fonts, SF Symbols or a call that differs from Swift turn up |
| tolerant, `GuardsTest` in `:app` | an unknown value from the server would throw away a list |
| account-wipe, `GuardsTest` in `:app` | a store does not take part in signing out |
| `port/examples.py --check` | the rulebook shows code that is not the compiled code |

The first two compare against the iOS source. Locally: `git clone https://github.com/MBombeck/healthlog-iOS`, check out the commit in `port/ios-ref`, then `python3 port/portmap.py --ios <folder> check`.

## Licence

[PolyForm Noncommercial 1.0.0](LICENSE), like the iOS app.
