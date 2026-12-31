# core-sync

The sync from Health Connect to the server, taken over from HealthLog Sync (`MBombeck/healthlog-android-sync`, Apache-2.0, see `LICENSE`) at commit `5c5310559990b008b26a7f697b4ce557dd7cc21f`. The plan is one module both apps use, kept in that repository and bound in here as a submodule. Until it is split off there, this copy stands in for it. Fix a fault there first and take it over here, so it is not fixed twice.

What differs from the original:

- `SyncHost` instead of the `Application` of the sync app. The app around the sync answers in `SyncEnvironment` what the module does not know: the HTTP client with the headers of a proxy, the start of the history, the notifications.
- `SyncWorker` waits while the separate app is installed, tells the app after every run, runs in the foreground from the background as well once the app is exempt from the battery saving, and its notification can stop it. `SyncWorker.stop` does the same from a page of the app and leaves the hourly run in place.
- `StateResponse.readFrom` cuts the history to what the person chose.
- `SentTotals`: a day total names the number this phone sent before (`replaces`, server capability `day-total-replaces`), and a deletion no longer sends thirty days again, only the days whose total changed. The sync app has its own answer to the same (`Replacing`, `74b6c47`), which sends the thirty days. Taken over from there: a day the phone may not read whole is never lowered.
- `SentMeals` does the same for meals (`meal-replaces`), taken over from `74b6c47` with its `SentLedger`.
- A refusal counts only from HealthLog itself, and an answer that leaves an item out has not taken the batch. Taken over from `1c7a2ba` there.
- A type Health Connect cannot read is left out of the run and named in the log, and everything else goes on; its place in the change log and in the history stays where it was. Taken over from `b1e5cf2`, `433075d`, `4088574` and `80461d2`.
- An item answered with `write_failed` or `upsert_failed` is sent again under a new key and holds the change log back for two retries. After that it is counted as skipped and what lies behind it goes on. Taken over from `7713a00`, without the pause between the requests that only exists there. Such a run also reports `server`, because this app shows no list of what was skipped; so does one with an item the server refused as `unwritable`.
- A type the server asks for again (`rereads`) is read once more and goes out under a key of its own, an item stored only in part counts as `partial`, and a pairing code may carry gaps and capitals. Taken over from `7725cbb`, `f117281`, `286d6ad`, `6e04cfe`, `a4b975d` and `dd5161a`, without the texts and without the days of phone use.
- Screen time is the variant without it (`src/play` there): access to the usage of other apps belongs to the separate app.
- No screens, no texts, and no test of the manifests: which build may ask for the exemption from the battery saving stands in `:app`.
