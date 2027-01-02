<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/logo-readme-dark.svg" />
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/logo-readme.svg" />
    <img src="docs/assets/logo-readme.png" alt="HealthLog logo" width="120" height="120" />
  </picture>
</p>

<h1 align="center">HealthLog for Android</h1>

<p align="center">
  The native Android app for <a href="https://github.com/MBombeck/HealthLog">HealthLog</a>, the self-hosted health tracker you run on your own server.<br />
  <strong>Your health on your Android phone. Your data on your server.</strong>
</p>

<p align="center">
  <a href="https://github.com/MBombeck/healthlog-android/releases/latest"><img src="https://img.shields.io/github/v/release/MBombeck/healthlog-android?sort=semver&color=success&cacheSeconds=60" alt="Latest release" /></a>
  <img src="https://img.shields.io/badge/Android-9%2B-3DDC84?logo=android&logoColor=white" alt="Android 9 or later" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin and Jetpack Compose" />
  <img src="https://img.shields.io/badge/Health%20Connect-35%20types-4285F4" alt="Health Connect sync for 35 data types" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-PolyForm--Noncommercial--1.0.0-blue.svg" alt="License: PolyForm Noncommercial 1.0.0" /></a>
</p>

<p align="center">
  <a href="https://github.com/MBombeck/healthlog-android/releases/latest"><strong>Download the APK</strong></a> |
  <a href="https://healthlog.dev">Website</a> |
  <a href="https://demo.healthlog.dev">Live Demo</a> |
  <a href="https://docs.healthlog.dev">Documentation</a> |
  <a href="https://github.com/MBombeck/HealthLog">Server project</a> |
  <a href="https://github.com/MBombeck/healthlog-iOS">iOS app</a> |
  <a href="https://healthlog.dev/support">Support</a>
</p>

---

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/android-home-dark.png" />
    <img src="docs/screenshots/android-home-light.png" width="160" alt="Home on Android: daily briefing lead sentence, health, sleep and readiness score rings, due items and metric tiles with 7-day trends. Synthetic demo data." />
  </picture>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/android-readiness-dark.png" />
    <img src="docs/screenshots/android-readiness-light.png" width="160" alt="Readiness score page on Android: score ring, 30-day bar history and contributing factors with their own bands. Synthetic demo data." />
  </picture>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/android-medications-dark.png" />
    <img src="docs/screenshots/android-medications-light.png" width="160" alt="Medications on Android: cards per medication with last and next intake, 30-day compliance and quick Take and Skip actions. Synthetic demo data." />
  </picture>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/android-insights-dark.png" />
    <img src="docs/screenshots/android-insights-light.png" width="160" alt="Insights on Android: score strip, correlation cards, blood pressure, weight and trend charts. Synthetic demo data." />
  </picture>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/android-sharing-dark.png" />
    <img src="docs/screenshots/android-sharing-light.png" width="160" alt="Sharing screen on Android: per-type selection of what goes into a revocable doctor link, PDF report or ZIP export. Synthetic demo data." />
  </picture>
</p>

HealthLog for Android is the native Kotlin and Jetpack Compose client for [HealthLog](https://github.com/MBombeck/HealthLog). It talks directly to the server you run yourself in a homelab, on a NAS, or on a small VPS: syncing Health Connect in the background, reminding you about your medications on time, and putting your vitals, labs, documents, and scores in one calm interface. It follows the [iOS app](https://github.com/MBombeck/healthlog-iOS) closely, with the same texts and the same look. [What is still missing](#what-is-still-missing) is listed below.

The app needs a [HealthLog server](https://github.com/MBombeck/HealthLog) to talk to. It has no built-in server and no vendor cloud. On first launch you enter your own server address (or scan its setup QR code), and every entry lands in the same database your HealthLog web app uses. The Health Connect sync is built in, so you need only one of the two Android apps. [HealthLog Sync](https://github.com/MBombeck/healthlog-android-sync) is the small one: take it if you look at your data in the browser and only want the background sync, if your server is still on 1.50, or if you want to send screen time, which this app does not do.

HealthLog is a personal health record-keeping and wellness tool. It is not a medical device and does not diagnose, treat, cure, or prevent any disease. It helps you log, visualise, and export your own data, and leaves clinical judgement to a clinician.

## Getting the app

This is an early version. It has been tested on emulators with Android 9, 14 and 16, and nobody has reported from a real phone yet. Please do not rely on it as your only medication reminder for now.

- **APK:** the newest version is on the [releases page](https://github.com/MBombeck/healthlog-android/releases/latest), signed, with its SHA-256 beside it. [Obtainium](https://github.com/ImranR98/Obtainium) can follow this repository and install updates. Every version is signed with the certificate `f70d98e4a6ef4b675c560f9a5af18687286bb576725bc24641db1b3a6c28d89d` (SHA-256), so a newer one installs over an older one and keeps account and data.
- **Google Play:** not yet. It will cost €1.99 there. The source and the APK here stay free.
- **Build it yourself:** see [Building from source](#building-from-source).

### How to test

1. Install the APK and sign in to your own server, or look around on the [public demo](#try-it-with-the-demo).
2. Add a medication that is due in a few minutes, lock the phone and wait. Did the reminder come, with sound, and on time? Try it again after a restart and without a network.
3. Record a few values, also without a network, and see whether they reach your server once the phone is online again.
4. On a server with HealthLog 1.51 or newer, connect Health Connect under **Settings**, **Integrations**.
5. Set a large font and the dark look, and watch for anything cut off or hard to read.

Tell us in an [issue](https://github.com/MBombeck/healthlog-android/issues) what went wrong, with the phone, the Android version and the version of the app. A note that everything worked helps as well, in [Discussion #2313](https://github.com/MBombeck/HealthLog/discussions/2313).

## Try it with the demo

You can look around without setting up a server first. Enter `https://demo.healthlog.dev` and sign in with `demo` / `demo123demo123`. It holds about a year of synthetic health data; you can browse every screen, while changes are not persisted.

## What the app does

- **Home.** Your day in one read: score rings at the top with a lead sentence from the daily briefing, "To do today" for due medications and check-ins, and the metric tiles you picked with 7-day trends. A "+" button lets you log any metric, dose, mood, or cycle entry quickly.
- **A page for every score.** Readiness, sleep score, health score, recovery, strain, and stress each open with their own ring, the contributing factors in their bands, and 30-day, 90-day, or full history charts.
- **Medications and exact reminders.** Daily, weekly, interval, cyclic, rolling, and as-needed (PRN) schedules, with local exact alarms and Take/Skip action buttons right inside the notification. A widget shows the next dose, and one that is due can be recorded there. Includes a dose ledger and compliance rate, retroactive intake corrections, low-stock runway alerts, supplement composition, and GLP-1 support (drug-level curves, titration plans, injection-site rotation, pen inventory, and side effects).
- **Health Connect sync built in.** Reads 35 Health Connect data types with full history import and incremental change-log sync including deletions. Needs a server with HealthLog 1.51 or newer.
- **Vitals, charts, and timeline.** Detail views for every tracked metric with selectable ranges, ESC/ESH and ADA reference bands, the 7-day blood pressure protocol, ECG viewer, correlations, and a unified Timeline across conditions, medications, vaccinations, visits, and measurements.
- **Health record and document vault.** Lab results with OCR review, imaging exams, doctor visits, conditions/episodes, allergies, vaccinations, family history, preventive checkups, symptoms, mood, menstrual cycle, workouts, and validated self-checks (WHO-5, PHQ-9, GAD-7, SCI). The document vault previews PDFs and photos inline and accepts PDFs and images straight from Android's system share sheet.
- **Sharing with your doctor.** Pick the exact data types, time range, and output form: a scoped, revocable share link, a server-rendered PDF doctor report, a ZIP archive, or FHIR export.
- **Optional AI coach.** A conversational coach grounded in your recorded data, with dictation on phones that recognise speech on the device (Android 12 and newer) and concrete if-then proposals you accept or dismiss. Off until you explicitly enable a provider and consent.
- **Offline outbox and privacy.** Doses, readings, mood, labs, symptoms, cycle and illness entries made offline wait in an encrypted queue and go out when the connection returns. Other changes need a connection. Tokens live in the Android Keystore, backups are disabled (`android:allowBackup="false"`), and there is zero tracking or telemetry.

The app is available in English, German, Dutch, Korean, Spanish, Russian, and Simplified Chinese. Translations are managed at [translate.healthlog.dev](https://translate.healthlog.dev).

## What is still missing

Known limits of this version:

- It has never run on a real phone so far, only on emulators.
- After an update from 0.1.0, the start page can be empty once if the phone has no network. Reminders that are already set still ring, and the page fills as soon as the server is reachable.
- Medications counted from the last dose, such as "every 3 days after the last one", need a server with HealthLog 1.51.0 or newer. An older server can store the same dose twice when you tick it both in the browser and on the phone, or ask for it on a wrong day.

The iOS app and the web app can do a few things this app cannot do yet:

- Push messages from your server. Reminders come from the phone itself, so a dose you took on another device is known here only after the next sync.
- More widgets for the home screen. So far there is one, with the next dose.
- A demo without any server
- Your own AI provider key, set up in the app
- Reading a medication from a photo of its box
- Importing an Apple Health export
- A two-column layout on tablets

## What syncs with Health Connect

| Group | Data types read from Health Connect | Notes |
| --- | --- | --- |
| Activity and workouts | Steps, distance, floors climbed, active calories, elevation gained, VO2 max, wheelchair pushes, exercise sessions | Daily totals are aggregated by day; workouts include heart rate, distance, elevation, and energy details when allowed. |
| Body and vitals | Weight, body fat, lean body mass, body water mass, bone mass, height, basal metabolic rate, blood pressure, heart rate, resting heart rate, HRV (RMSSD), blood glucose, blood oxygen, respiratory rate, body temperature, skin temperature | Heart rate and older oxygen readings are aggregated cleanly; deletions in Health Connect propagate to your server. |
| Sleep and mindfulness | Sleep sessions (with stages), mindfulness sessions | Preserves titles and notes where available. |
| Nutrition and hydration | Hydration, nutrition records | Daily hydration totals clear days emptied in Health Connect. |
| Cycle | Menstruation flow, menstruation periods, intermenstrual bleeding, basal body temperature, ovulation tests, cervical mucus, sexual activity | Sensitive groups stay opt-in and can be toggled off per group in the app. |
| Server only | Medication intakes, notes, documents, questionnaires | Written directly to your HealthLog server (or queued in the local outbox while offline). |

You choose per data group in the app and per data type in Android's Health Connect permission sheet what HealthLog may read. Initial import walks backwards week by week so recent days appear first and resumes across interruptions; afterwards only incremental changes are read.

## Requirements

- **Android 9 (API 28) or later.** Health Connect is built into Android 14 and newer, and available via the Google Play Health Connect app on Android 9 to 13.
- **A HealthLog server** that your phone reaches over HTTPS with a certificate Android trusts. The app refuses plain `http://` addresses, also on your home network or over a VPN. Some features need HealthLog 1.51 or newer. The app hides what your server does not offer.

## Signing in and privacy

You sign in only to your own server. Your email or username and password work everywhere; on current HealthLog servers the app also opens your instance's login page in Chrome Custom Tabs so passkeys, password managers, and SSO work the same way as on the web.

There is no HealthLog cloud, no analytics SDK, no crash telemetry, and no advertising. See [PRIVACY.md](PRIVACY.md) for the short technical summary (binding policy at [healthlog.dev/privacy](https://healthlog.dev/privacy)) and [SECURITY.md](SECURITY.md) for how to report security issues.

## Architecture and modules

The app is written in pure Kotlin and Jetpack Compose Foundation (no Material component theme override) and tracks the iOS reference (`port/ios-ref`, `port/map.tsv`, [PORTING.md](PORTING.md)).

| Module | Purpose |
| --- | --- |
| `:core` | Domain models, clinical rules, pharmacokinetics, formatting (pure JVM, zero Android imports) |
| `:core-sync` | Health Connect reader, change-log engine, history backfill, and batch uploader |
| `:data` | API client, stale-while-revalidate cache, encrypted offline outbox, repositories, and stores |
| `:designsystem` | Custom Compose Foundation design system, tokens, typography, charts, and accessibility |
| `:platform` | Android Keystore, Custom Tabs auth, WorkManager, exact medication alarms, and Health Connect glue |
| `:feature:*` | Screen modules (`home`, `medications`, `charts`, `healthrecord`, `wellbeing`, `movement`, `coach`, `settings`, `signin`) |
| `:app` | Shell, navigation, deep links, Android share target, and release/play build variants |
| `:testing` | Screen capture harness, layout/accessibility guards, and contract tests (not shipped) |

## Building from source

Building requires **JDK 21** and **Android SDK 37.1** (Android Studio or command-line SDK tools).

```bash
git clone https://github.com/MBombeck/healthlog-android.git
cd healthlog-android

# Run unit tests, Android Lint, and build a debug APK
./gradlew :core:test testDebugUnitTest :app:lintDebug :app:assembleDebug

# Release APK (with R8 minification and resource shrinking)
./gradlew :app:assembleRelease

# Google Play variant (omits the direct battery-exemption prompt per Play policy)
./gradlew :app:assemblePlay
```

`gradle.properties` defines `healthlog.applicationId` in one place (`dev.healthlog.android`).

### Verification guards

Every change is verified against both JVM/Robolectric tests (capturing screens across four locale/theme/font-scale variants) and repository guards:

- `python3 port/forbidden.py` checks for banned UI components or platform drift.
- `python3 port/tokens.py --ios <ios-dir> --check`, `port/strings.py`, `port/symbols/build.py --check`, and `port/portmap.py` keep design tokens, translations, icons, and files aligned with `healthlog-iOS`.
- `python3 port/examples.py --check` checks that [PORTING.md](PORTING.md) matches compiled code.
- `tools/emulator/reminders.py` tests exact medication alarms across Doze mode, reboots, revoked permissions, and clock changes on an emulator.

## Feedback, bug reports and contributions

- **Try the app** on your phone against your own server (or `demo.healthlog.dev`) and report what breaks.
- **Open an [issue](https://github.com/MBombeck/healthlog-android/issues)** with your Android version, phone model, what happened vs. what you expected, and a screenshot (or the reminder log exported from Settings if an alarm misfired).
- **Pull requests** are welcome for bug fixes and tests; for larger changes please open an issue first.
- **Translations** go through [translate.healthlog.dev](https://translate.healthlog.dev), not pull requests.
- **Security issues** should be reported privately as described in [SECURITY.md](SECURITY.md).

## License

HealthLog for Android is licensed under the [PolyForm Noncommercial License 1.0.0](LICENSE), the same license as [HealthLog](https://github.com/MBombeck/HealthLog) and [HealthLog iOS](https://github.com/MBombeck/healthlog-iOS): free to use, build, and modify for noncommercial purposes. Commercial use requires a separate agreement.

Typography uses fonts built from [Inter](https://github.com/rsms/inter) and [Google Sans Flex](https://github.com/googlefonts/googlesans-flex) (SIL Open Font License 1.1), and icons use [Material Symbols](https://github.com/google/material-design-icons) (Apache License 2.0). Their licenses ship inside the app under `designsystem/src/main/assets/licenses`; font subsetting details are in [port/fonts/README.md](port/fonts/README.md).

---

<p align="center">
  <a href="https://healthlog.dev">healthlog.dev</a> |
  <a href="https://demo.healthlog.dev">Live Demo</a> |
  <a href="https://docs.healthlog.dev">Docs</a> |
  <a href="https://github.com/MBombeck/HealthLog">Server project</a> |
  <a href="https://github.com/MBombeck/healthlog-iOS">iOS app</a> |
  <a href="https://github.com/sponsors/MBombeck">GitHub Sponsors</a> |
  <a href="https://buymeacoffee.com/mbombeck">Buy Me a Coffee</a>
</p>
