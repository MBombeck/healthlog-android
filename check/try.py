"""The signed files on an emulator: a first installation, and an update that keeps account and data."""
import hashlib, pathlib, re, sqlite3, subprocess, sys, time
sys.path.insert(0, "tools/emulator")
import drive

OLD, APK, PLAY = "apks/old.apk", "apks/new.apk", "apks/play.apk"
APP = "dev.healthlog.android"
OUT = pathlib.Path("pictures"); OUT.mkdir(exist_ok=True)
ADDRESS, EMAIL, PASSWORD = "https://10.0.2.2:3443", "tester@example.org", "correct horse battery"
failed = []


def screen():
    """As drive.py reads it, but never the tree of the page before: an older Android writes none while something moves."""
    for _ in range(4):
        drive.adb("shell", "rm", "-f", "/sdcard/screen.xml")
        said = drive.adb("shell", "uiautomator", "dump", "/sdcard/screen.xml")
        text = drive.adb("exec-out", "cat", "/sdcard/screen.xml")
        try: return list(drive.ElementTree.fromstring(text).iter("node"))
        except drive.ElementTree.ParseError: print("no tree:", said.strip()[:120], flush=True)
    return []


drive.screen, finger = screen, drive.tap


def tap(node):
    """Where the control comes to rest, not where a rising sheet had it."""
    name = node.get("resource-id", "")
    while name and (later := drive.find(name)) is not None and later.get("bounds") != node.get("bounds"): node = later
    finger(node)


drive.tap = tap


def say(text):
    print(text, flush=True)
    with open(OUT / "results.md", "a") as file: file.write(f"- {text}\n")


def check(what, good, more=""):
    say(f"{'ok' if good else 'FAILED'}: {what} {more}")
    if not good: failed.append(what)


def shell(command): return drive.adb("shell", command).replace("\r", "")
def picture(name):
    with open(OUT / f"{name}.png", "wb") as file: subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=file)


def install(path, *flags):
    done = subprocess.run(["adb", "install", *flags, path], capture_output=True, text=True)
    check(f"install {path} {' '.join(flags)}", "Success" in done.stdout, (done.stdout + done.stderr).strip().splitlines()[-1])
    say("version " + " ".join(re.findall(r"version(?:Code|Name)=\S+", shell(f"dumpsys package {APP}"))[:2]))


def start():
    print(shell(f"am start -W -n {APP}/dev.healthlog.android.app.MainActivity"))


def network(on):
    shell(f"svc wifi {'enable' if on else 'disable'}; svc data {'enable' if on else 'disable'}")
    time.sleep(8)


def rows():
    """Rows by table in every database of the app. The app is stopped for it, so nothing is half written."""
    shell(f"am force-stop {APP}"); time.sleep(2)
    counts = {}
    for name in ("HealthLogCache", "HealthLogOutbox"):
        for end in ("", "-wal", "-shm"):
            pathlib.Path(f"/tmp/{name}{end}").unlink(missing_ok=True)
            drive.adb("pull", f"/data/data/{APP}/databases/{name}{end}", f"/tmp/{name}{end}")
        base = sqlite3.connect(f"/tmp/{name}")
        for (table,) in base.execute("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT IN ('room_master_table','android_metadata')").fetchall():
            counts[f"{name}.{table}"] = base.execute(f'SELECT count(*) FROM "{table}"').fetchone()[0]
        base.close()
    return {k: v for k, v in counts.items() if v}


def files():
    return dict(reversed(line.split(None, 1)) for line in shell(f"cd /data/data/{APP} && find . -type f -not -path './cache/*' -not -path './code_cache/*' | xargs sha256sum").splitlines())


def doses():
    return int(subprocess.run(["docker", "exec", "db", "psql", "-U", "healthlog", "-tAc", "select count(*) from medication_intake_events where taken_at is not null"], capture_output=True, text=True).stdout)


def offline_dose():
    network(False)
    drive.tap(drive.wait("plus.circle"))
    drive.tap(drive.wait("capture.picker.row.medication"))
    found = drive.wait("meds.quick.commit", "meds.quick.freelog")
    drive.tap(found)
    if found.get("resource-id").endswith("freelog"):
        drive.wait("med.intake_form.time")
        drive.tap(drive.wait("med.intake_form.save"))
    time.sleep(5)


def signed_in(name):
    shell(f"am force-stop {APP}"); time.sleep(2); start()
    page = drive.wait("house", "onboarding.welcome.cta")
    check(f"{name}: still signed in", page.get("resource-id").endswith("house"))
    time.sleep(8); picture(f"{name}-home")


def crashes(name):
    text = drive.adb("logcat", "-b", "crash", "-d")
    check(f"{name}: no crash", APP not in text, text[-3000:] if APP in text else "")
    check(f"{name}: always answering", f"ANR in {APP}" not in drive.adb("logcat", "-b", "all", "-d"))


def first():
    shell(f"pm uninstall {APP}")
    install(APK)
    start(); drive.wait("onboarding.welcome.cta"); picture("first-start")
    drive.sign_in(ADDRESS, EMAIL, PASSWORD)
    time.sleep(8); picture("first-home")
    for name in ("pills", "sparkles", "ellipsis"):
        drive.tap(drive.wait(name)); time.sleep(6); picture(f"first-{name}")
    shell("cmd uimode night yes; settings put system font_scale 1.3"); time.sleep(5)
    drive.tap(drive.wait("pills")); time.sleep(5); picture("first-dark-large")
    shell("settings put system accelerometer_rotation 0; settings put system user_rotation 1"); time.sleep(5); picture("first-landscape")
    shell("settings put system user_rotation 0; cmd uimode night no; settings put system font_scale 1.0"); time.sleep(4)
    signed_in("first")
    crashes("first")


def update(path, name):
    shell(f"pm uninstall {APP}"); drive.adb("logcat", "-b", "all", "-c")
    install(OLD, "-g"); shell(f"appops set {APP} SCHEDULE_EXACT_ALARM allow")
    start(); drive.sign_in(ADDRESS, EMAIL, PASSWORD)
    drive.tap(drive.wait("pills")); time.sleep(8)
    before = doses()
    offline_dose(); picture(f"{name}-old-offline")
    held = rows(); say(f"{name}: rows before {held}")
    waiting = {k: v for k, v in held.items() if "Outbox" in k}
    check(f"{name}: the dose waits on the phone", bool(waiting), str(waiting))
    was = files()
    install(path, "-r")
    now = files()
    check(f"{name}: the update leaves every file as it was", was == now, str(sorted(k for k in was.keys() | now.keys() if was.get(k) != now.get(k))))
    signed_in(name)
    after = rows(); say(f"{name}: rows after {after}")
    check(f"{name}: nothing waiting is lost", all(after.get(k, 0) >= v for k, v in waiting.items()))
    check(f"{name}: the server has not seen it", doses() == before)
    network(True); start(); drive.wait("house")
    end = time.monotonic() + 120
    while doses() == before and time.monotonic() < end: time.sleep(3)
    time.sleep(10)
    check(f"{name}: the dose arrives once", doses() == before + 1, f"{before} then {doses()}")
    drive.tap(drive.wait("pills")); time.sleep(5); picture(f"{name}-medications")
    crashes(name)


for name, part in (("first", first), ("apk", lambda: update(APK, "apk")), ("play", lambda: update(PLAY, "play"))):
    try: part()
    except BaseException as error:
        check(f"{name}: runs through", False, repr(error)); picture(f"{name}-stopped"); crashes(name)
        network(True)
sys.exit(1 if failed else 0)
