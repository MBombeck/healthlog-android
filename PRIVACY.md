# Privacy

The binding privacy policy for HealthLog (server, iOS app, and this Android app) is published at **[healthlog.dev/privacy](https://healthlog.dev/privacy)**. This page is the short technical summary for people reading the code.

## Where your data goes

- **Your own HealthLog server.** Everything you record or sync, including readings from Health Connect, goes only to the server address you configure on first launch. The app ships with no built-in server. Whoever operates that server is responsible for the data stored on it.
- **Health Connect.** The app reads only the Health Connect data types you grant, and only after you grant them. You can switch off entire data groups inside the app or revoke individual types at any time in Android's Health Connect settings.
- **An AI provider, only if you enable the coach.** All AI features are off by default. If you enable the coach, the app shows a consent screen naming the provider before any health data goes to that provider.

## What the app does not do

- No analytics, crash reporting, advertising, or tracking SDKs, and no third-party tracking domains.
- No Google Drive or cloud auto-backup of local health data (`android:allowBackup="false"`, `android:fullBackupContent="false"`, and restrictive `data_extraction_rules.xml`).
- No build-time dependency telemetry block embedded in APKs or bundles (`dependenciesInfo { includeInApk = false; includeInBundle = false }`).
- No contact with maintainer infrastructure.

## Local storage and security

- Session tokens and secrets are encrypted with the Android Keystore.
- Offline writes queued in the local outbox are encrypted on disk and removed once synced. If you sign out first, they wait, still encrypted, until the same account signs in again.
- Signing out wipes every in-memory store, the local cache and every scheduled reminder. Switching to another server or deleting the account also removes unsent entries.

To report a security issue, see [SECURITY.md](SECURITY.md).
