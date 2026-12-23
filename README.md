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
| `:feature:medications`, `:feature:charts`, `:feature:signin`, `:feature:settings` | the screens |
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
| `port/tokens.py`, `port/strings.py`, `port/symbols/build.py` with `--check` | a colour, a measure, a text or a symbol is not what the iOS source or its table says |
| `port/examples.py --check` | the rulebook shows code that is not the compiled code |

The checks against the iOS source need a copy of it. Locally: `git clone https://github.com/MBombeck/healthlog-iOS`, check out the commit in `port/ios-ref`, then `python3 port/portmap.py --ios <folder> check`.

By hand, before a release and after a change to the sign-in or the network: the workflow "Real server" installs the app on an emulator and walks from the first account to the second sign-in against the published server image.

At night and by hand: the workflow "Reminders" puts a phone to sleep, restarts it, takes its rights away and turns its clock, and looks whether each reminder still comes (`tools/emulator/reminders.py`, one case for everything a phone does to an alarm). What an emulator cannot show, the battery rules of Samsung and Xiaomi over days, the reminder log in the settings of the app does: a tester shares it from the phone.

`./gradlew :app:assemblePlay` is the release without the direct question about the battery, which Google Play does not allow.

## Licence

[PolyForm Noncommercial 1.0.0](LICENSE), like the iOS app.

The texts are set in fonts built from [Inter](https://github.com/rsms/inter) and [Google Sans Flex](https://github.com/googlefonts/googlesans-flex) (SIL Open Font License 1.1), the symbols are [Material Symbols](https://github.com/google/material-design-icons) (Apache License 2.0). Their licences ship with the app in `designsystem/src/main/assets/licenses`; what was changed stands in [port/fonts](port/fonts/README.md).
