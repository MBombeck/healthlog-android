# Security Policy

HealthLog for Android handles personal health data, so security reports are prioritised as soon as they arrive.

## Supported versions

| Version | Supported |
| --- | --- |
| Current release / preview on `main` | Yes |
| Older builds | No, please update first and verify whether the issue still reproduces |

The app supports Android 9 (API 28) and later.

## Reporting a vulnerability

**Please do not open a public issue, discussion, or pull request for a security problem.**

Report it privately, in this order of preference:

1. Through GitHub private vulnerability reporting: [Report a vulnerability](https://github.com/MBombeck/healthlog-android/security/advisories/new).
2. By email to **security@bombeck.io**.

Helpful to include: the app version (Settings > About), Android version and device model, steps to reproduce, impact, and a suggested fix if you have one. Please use synthetic data in examples and never send real health records, tokens, or account details.

## What happens next

- Acknowledgement within 72 hours.
- Initial assessment within one week.
- A fix and coordinated disclosure, typically within 30 days once a fixed build is available.

You will be credited in the advisory unless you prefer to remain anonymous.

## Scope

In scope for this repository:

- The Android app (`:app`, `:core`, `:core-sync`, `:data`, `:designsystem`, `:platform`, `:feature:*`).
- Session, token, and Android Keystore handling, Custom Tabs authentication, and offline outbox encryption.
- Local caching, exports, Android share-sheet document intake, and complete data wipe on sign-out.
- Health Connect permission handling and data scoping.

Out of scope:

- The HealthLog server and web app: report those to [MBombeck/HealthLog](https://github.com/MBombeck/HealthLog/security/advisories/new) (same email address).
- Vulnerabilities in third-party libraries (report upstream; an exploitable path through HealthLog is in scope).
- Attacks requiring a rooted device or physical access to an unlocked device.
- Denial of service against a self-hosted server and social engineering.

## Safe harbour

Good-faith security research against your own account on your own HealthLog server is welcome. Please do not test against `demo.healthlog.dev` or someone else's instance, do not access or modify other people's data, and give us reasonable time to ship a fix before public disclosure.
