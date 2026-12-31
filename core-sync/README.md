# core-sync

The sync from Health Connect to the server, taken over from HealthLog Sync (`MBombeck/healthlog-android-sync`, Apache-2.0, see `LICENSE`) at commit `2e9a96a549575fcecbff7e2f0d9122d825c7ef66`. The plan is one module both apps use, kept in that repository and bound in here as a submodule. Until it is split off there, this copy stands in for it. Fix a fault there first and take it over here, so it is not fixed twice.

CI holds the copy against that commit, which `port/sync-ref` names. Every file that differs stands in `port/sync-differences.tsv` with the checksums of both sides and the reason, and a difference without a reason fails the build. A change in the sync app after that commit shows up as a warning. To take over a newer state: move `port/sync-ref`, copy the files, and run `port/sync_copy.py check`.

What an app around it sees that the sync app does not have:

- `SyncHost` instead of the `Application`. The app answers in `SyncEnvironment` what the module does not know: the HTTP client with the headers of a proxy, the start of the history, the notifications and whether they are heard.
- `SyncWorker` waits while the separate app is installed and tells the app after every run.
- `StateResponse.readFrom` cuts the history to what the person chose.
- A refusal counts only from HealthLog itself. A login page in front of the server neither ends the connection nor drops an item.
- Up to 0.1.0 the day totals this phone had sent stood in a file of their own. `EarlierTotals` moves them into the `SentLedger` once, so the first run after the update can still name the number it replaces.
- Screen time is the variant without it (`src/play` there): access to the usage of other apps belongs to the separate app.
