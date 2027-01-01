"""The signed files on an emulator: a first installation, and an update that keeps account and data."""
import os, pathlib, re, sqlite3, subprocess, sys, time
sys.path.insert(0, "tools/emulator")
import drive

OLD, PUBLIC, APK, PLAY = "apks/old.apk", "apks/public.apk", "apks/new.apk", "apks/play.apk"
APP = "dev.healthlog.android"
OUT = pathlib.Path("pictures"); OUT.mkdir(exist_ok=True)
ADDRESS, EMAIL, PASSWORD = "https://10.0.2.2:3443", "tester@example.org", "correct horse battery"
failed = []


OLD_PHONE = pathlib.Path("tree.jar").exists()


def screen():
    """As drive.py reads it, but never the tree of the page before: an older Android writes none while something moves."""
    for _ in range(4):
        place = "/data/local/tmp/tree.xml" if OLD_PHONE else "/sdcard/screen.xml"
        drive.adb("shell", "rm", "-f", place)
        read = ("runtest", "tree.jar", "-c", "Tree") if OLD_PHONE else ("dump", place)
        done = subprocess.run(["adb", "shell", "uiautomator", *read], capture_output=True, text=True)
        text = drive.adb("exec-out", "cat", place)
        try: return list(drive.ElementTree.fromstring(text).iter("node"))
        except drive.ElementTree.ParseError: print("no tree:", (done.stdout + done.stderr).strip()[:600 if OLD_PHONE else 120], flush=True)
    return []


drive.screen, finger = screen, drive.tap


def tap(node):
    """Where the control comes to rest, not where a rising sheet had it."""
    name = node.get("resource-id", "")
    while name and (later := drive.find(name)) is not None and later.get("bounds") != node.get("bounds"): node = later
    finger(node)


drive.tap = tap


def sign_in():
    """The server lets an address sign in five times in a quarter of an hour. Here it is asked more often."""
    sql("delete from rate_limits where key like 'auth:login%'")
    drive.sign_in(ADDRESS, EMAIL, PASSWORD)


def say(text):
    print(text, flush=True)
    with open(OUT / "results.md", "a") as file: file.write(f"- {text}\n")


def check(what, good, more=""):
    say(f"{'ok' if good else 'FAILED'}: {what} {more}")
    if not good: failed.append(what)


def shell(command): return drive.adb("shell", command).replace("\r", "")
def shot():
    """With two screens a warning stands before the picture."""
    data = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout
    return data[max(data.find(b"\x89PNG"), 0):]


def bright():
    """The corner of the page, as light as it is: raw pixels after the head."""
    data = subprocess.run(["adb", "exec-out", "screencap"], capture_output=True).stdout
    middle = data[len(data) // 2 - len(data) % 4: len(data) // 2 + 40000]
    return sum(middle) / max(len(middle), 1)


def follow_the_phone():
    """The app is dark until someone chooses, as on iOS."""
    drive.tap(drive.wait("ellipsis")); drive.tap(drive.wait("more.toolbar.gear")); drive.tap(drive.wait("settings.hub.dashboard")); time.sleep(3)
    for _ in range(8):
        if drive.find("settings.dashboard.appearancePicker") is not None: break
        shell("input swipe 300 900 300 500 400"); time.sleep(2)
    drive.wait("settings.dashboard.appearancePicker"); drive.tap(by_text("Dark")); time.sleep(2); drive.tap(by_text("System")); time.sleep(3)


def picture(name):
    with open(OUT / f"{name}.png", "wb") as file: file.write(shot())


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
    return int(subprocess.run(["docker", "exec", "db", "psql", "-U", "healthlog", "-tAc", "select count(*) from medication_intake_events where taken_at is not null and deleted_at is null"], capture_output=True, text=True).stdout)


def offline_dose():
    network(False)
    drive.tap(drive.wait("plus.circle"))
    drive.wait("capture.picker.row.medication"); time.sleep(3)
    # The version before had the middle of this row under the three buttons.
    left, top, right, _ = map(int, re.findall(r"\d+", drive.wait("capture.picker.row.medication").get("bounds")))
    shell(f"input tap {(left + right) // 2} {top + 30}"); time.sleep(3)
    found = drive.wait("meds.quick.commit", "meds.quick.freelog")
    drive.tap(found)
    if found.get("resource-id").endswith("freelog"):
        drive.wait("med.intake_form.time")
        time.sleep(2); drive.tap(drive.wait("med.intake_form.save")); time.sleep(6)
        if any((n.get("resource-id") or "").endswith("med.intake_form.save") for n in drive.screen()):
            say("the form of the dose is still open, its button is tapped once more"); drive.tap(drive.wait("med.intake_form.save"))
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
    sign_in()
    time.sleep(8); picture("first-home")
    for name in ("pills", "sparkles", "ellipsis"):
        drive.tap(drive.wait(name)); time.sleep(6); picture(f"first-{name}")
    shell("cmd uimode night yes; settings put system font_scale 1.3"); time.sleep(5)
    drive.tap(drive.wait("pills")); time.sleep(5); picture("first-dark-large")
    shell("cmd uimode night no; settings put system font_scale 1.0"); time.sleep(4)
    signed_in("first")
    crashes("first")


def due_now(name):
    """One dose of it is due since five minutes, and none of it is taken yet."""
    now = time.time(); at = tuple(time.strftime("%H:%M", time.gmtime(now + 60 * shift)) for shift in (-5, -5, 60))
    sql(f"update medication_schedules set window_start='{at[0]}', times_of_day=array['{at[1]}'], window_end='{at[2]}' where medication_id in (select id from medications where name like '{name}')")
    sql(f"delete from medication_intake_events where medication_id in (select id from medications where name like '{name}')"); forget()


def twice():
    """The same dose ticked once more without a network: the server keeps one, and the phone says so."""
    again(); before = doses(); offline_dose(); picture("twice-offline"); held = rows(); say(f"twice: waiting {held.get('HealthLogOutbox.outbox_operations', 0)}")
    network(True); start(); drive.wait("house"); time.sleep(40); look("twice-after")
    said = [line.strip()[:200] for line in shell(f"dumpsys notification --noredact | grep -A60 'pkg={APP} ' | grep -E 'android.(title|text)='").splitlines()]
    say(f"twice: {before} then {doses()}, the phone says {said}; rows {rows()}")
    check("twice: one dose stays one", doses() == before)


def update(path, name, old=OLD):
    shell(f"pm uninstall {APP}"); drive.adb("logcat", "-b", "all", "-c")
    due_now("Lisinopril%")
    install(old, "-g"); shell(f"appops set {APP} SCHEDULE_EXACT_ALARM allow")
    start(); sign_in()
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
    if name == "apk": twice()


def texts(nodes=None): return [n.get("text") or n.get("content-desc") for n in nodes or drive.screen() if n.get("text") or n.get("content-desc")]


def tree(name):
    with open(OUT / "trees.txt", "a") as file:
        file.write(f"== {name}\n" + "".join(f"{n.get('resource-id','').split('/')[-1]} | {n.get('text')} | {n.get('content-desc')} | {n.get('bounds')}\n" for n in drive.screen() if n.get("resource-id") or n.get("text") or n.get("content-desc")))


def look(name): time.sleep(3); picture(name); tree(name)


def by_text(*wanted, seconds=20):
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        nodes = drive.screen()
        for text in wanted:
            if (node := next((n for n in nodes if text in (n.get("text"), n.get("content-desc"))), None)) is not None: return node
        time.sleep(1)
    raise AssertionError(f"none of {wanted} on the screen: {texts()}")


def take_testamin():
    """Its button: a due one also says for which dose."""
    end = time.monotonic() + 20
    while time.monotonic() < end:
        if (node := next((n for n in drive.screen() if (n.get("content-desc") or "").startswith("Take, Testamin 5 mg")), None)) is not None: return node
        time.sleep(1)
    raise AssertionError(f"no button for Testamin: {texts()}")


def sql(query): return subprocess.run(["docker", "exec", "db", "psql", "-U", "healthlog", "-tAc", query], capture_output=True, text=True).stdout.strip()


def forget():
    """A plan changed behind the server's back: its stored list of medications would go to the phone with the old time for up to ten minutes. No change through the app or the browser does that."""
    subprocess.run(["docker", "restart", "app"], capture_output=True)
    for _ in range(60):
        if subprocess.run(["curl", "-fsS", "-o", "/dev/null", "http://localhost:3000/api/version"], capture_output=True).returncode == 0: return
        time.sleep(1)
    raise AssertionError("the server did not come back")


def until(what, look, seconds=40):
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        if look(): return
        time.sleep(1)
    raise AssertionError(what)


def pid(): return shell(f"pidof {APP}").strip()


def allow():
    """Whatever the app or the system asks for the reminders: yes, as the sheet says."""
    quiet = 0
    for _ in range(12):
        nodes = drive.screen()
        # Something still moves behind the page: nothing was read, which does not mean nothing is asked.
        if not nodes: time.sleep(3); continue
        ours = next((n for n in nodes if n.get("resource-id", "").endswith(("onboarding.notifications.allow", "onboarding.onTime.allow"))), None)
        asked = next((n for n in nodes if "permission_allow" in n.get("resource-id", "")), None)
        if any(n.get("package") == "com.android.settings" for n in nodes):
            switch = next((n for n in nodes if n.get("checkable") == "true"), None)
            if switch is not None and switch.get("checked") == "false": finger(switch); time.sleep(2); look("p1-alarms")
            shell("input keyevent KEYCODE_BACK"); time.sleep(3)
        elif asked is not None: finger(asked); time.sleep(3)
        elif ours is not None: drive.tap(ours); time.sleep(4)
        else:
            # While a page is on its way the screen can be read without it.
            quiet += 1
            if quiet == 2: return
            time.sleep(3); continue
        quiet = 0
    say(f"still asked: {texts()}")


def again():
    """Every point starts on the start page."""
    shell(f"am force-stop {APP}"); time.sleep(2); start(); drive.wait("house", "onboarding.onTime.allow", "onboarding.notifications.allow"); time.sleep(3); allow(); drive.wait("house"); time.sleep(2)


def enter(node, text): drive.type_into(lambda: node(), text); drive.hide_keyboard()


def point_1():
    drive.tap(drive.wait("pills")); drive.tap(drive.wait("medications.header.addButton")); drive.wait("hl.sheet.confirm"); time.sleep(2); look("p1-form")
    enter(lambda: drive.fields()[0], "Testamin"); enter(lambda: drive.fields()[1], "5 mg")
    drive.tap(drive.wait("hl.sheet.confirm")); time.sleep(5); look("p1-asked"); allow(); look("p1-after")
    until("the server has it", lambda: sql("select count(*) from medications where name='Testamin'") == "1")


def point_4():
    # A dose that is due now: outside its time the button asks for the details of an extra one.
    now = time.time(); at = [time.strftime("%H:%M", time.gmtime(now + 60 * shift)) for shift in (-5, -5, 60)]
    sql("update medication_schedules set window_start='%s', times_of_day=array['%s'], window_end='%s' where medication_id in (select id from medications where name='Testamin')" % tuple(at))
    sql("update medications set created_at = created_at - interval '2 days' where name='Testamin'")
    sql("delete from medication_intake_events where taken_at is null and medication_id in (select id from medications where name='Testamin')"); forget()
    # The offer to undo stays five seconds, and reading this screen takes as long. The phone's own setting for people who need more time keeps it.
    shell("settings put secure accessibility_interactive_ui_timeout_ms 60000; settings put secure accessibility_non_interactive_ui_timeout_ms 60000")
    again(); drive.tap(drive.wait("pills")); time.sleep(5); before = doses()
    drive.tap(take_testamin()); time.sleep(1); picture("p4-tapped")
    until("the dose is on the server", lambda: doses() == before + 1)
    # Android 9 has no such setting: there every reading before the tap costs the offer.
    if int(shell("getprop ro.build.version.sdk")) >= 29: look("p4-offer")
    drive.tap(drive.wait("hl.undoToast.undo", seconds=15)); picture("p4-undone")
    try: until("undo takes it back", lambda: doses() == before)
    finally:
        say("rows: " + sql("select string_agg(concat_ws(' ', e.scheduled_for, e.taken_at, e.skipped, e.deleted_at), ' | ') from medication_intake_events e join medications m on m.id = e.medication_id where m.name = 'Testamin'"))
        shell("settings delete secure accessibility_interactive_ui_timeout_ms; settings delete secure accessibility_non_interactive_ui_timeout_ms")


def value_of(picker):
    """The word at the right of a row: only that opens the menu, as on iOS."""
    box = lambda n: list(map(int, re.findall(r"\d+", n.get("bounds"))))
    _, top, _, bottom = box(drive.wait(picker))
    return max((n for n in drive.screen() if n.get("text") and top <= sum(box(n)[1::2]) / 2 <= bottom), key=lambda n: box(n)[2])


def measure(kind, *values):
    drive.tap(drive.wait("plus.circle")); drive.tap(drive.wait("capture.picker.row.measurement")); drive.wait("hl.sheet.confirm"); time.sleep(2)
    if len(drive.fields()) != len(values) + 1 or kind not in texts():
        finger(value_of("measure-sheet.kind.picker")); time.sleep(2); look(f"p6-kinds-{kind}"); drive.tap(by_text(kind)); time.sleep(2)
    for index, value in enumerate(values): enter(lambda: drive.fields()[index], value)
    look(f"p6-{kind}"); drive.tap(drive.wait("hl.sheet.confirm")); time.sleep(4)


def point_6():
    measure("Blood pressure", "131", "84"); measure("Weight", "77")
    until("both on the server", lambda: sql("select count(*) from measurements where value in (131,84,77)") == "3")
    drive.tap(drive.wait("house")); time.sleep(6); look("p6-home")
    for _ in range(4):
        if any("131/84" in t for t in texts()) and any("77" in t and "kg" in t for t in texts()): return
        shell("input swipe 500 1500 500 800 500"); time.sleep(3)
    look("p6-home-below"); raise AssertionError(f"not both on the start page: {texts()}")


def point_7():
    drive.tap(drive.wait("ellipsis")); drive.tap(drive.wait("more.toolbar.gear")); drive.tap(drive.wait("settings.hub.integrations")); look("p7-integrations")
    if "Health Connect" not in texts() and not shell("pm list packages | grep -i healthconnect; pm list packages com.google.android.apps.healthdata").strip():
        say("point 7: no Health Connect on this phone and no Play Store to fetch it, the page is not offered"); return
    drive.tap(by_text("Health Connect")); look("p7-page")
    page = texts(); drive.tap(by_text("Connect to Health Connect")); time.sleep(10); look("p7-asked")
    say(f"point 7: the page says {page}, after the button {sorted(set(n.get('package') for n in drive.screen()))}: {texts()[:12]}")
    shell("am force-stop org.chromium.webview_shell; am force-stop com.android.chrome")


def point_9():
    follow_the_phone(); again(); was = pid(); drive.tap(drive.wait("pills")); time.sleep(3)
    shell("cmd uimode night yes"); look("p9-dark"); dark = bright(); shell("cmd uimode night no"); look("p9-light"); light = bright()
    assert light > dark + 60, f"the look did not follow the phone: {dark:.0f} then {light:.0f}"
    assert was == pid(), "the app was started anew"


def point_10():
    shell("cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural"); time.sleep(6)
    gestures = "gestural" in shell("cmd overlay list | grep '\\[x\\]'"); say(f"gesture navigation: {gestures}")
    size = list(map(int, re.findall(r"\d+", shell("wm size").split(":")[-1])))
    for speed in (250, 1800):
        again(); drive.tap(drive.wait("ellipsis")); drive.tap(drive.wait("more.toolbar.gear")); drive.tap(drive.wait("settings.hub.account")); time.sleep(3)
        for goal in ("settings.hub.account", "more.toolbar.gear"):
            if gestures: shell(f"input swipe 1 {size[1] // 2} {size[0] * 3 // 4} {size[1] // 2} {speed}")
            else: shell("input keyevent KEYCODE_BACK")
            time.sleep(3); drive.wait(goal, seconds=10)
    look("p10-more")


def point_11():
    drive.tap(drive.wait("pills")); drive.tap(drive.wait("medications.header.addButton")); drive.wait("hl.sheet.confirm"); time.sleep(2)
    enter(lambda: drive.fields()[0], "Drehmin")
    shell("settings put system accelerometer_rotation 0; settings put system user_rotation 1; cmd window user-rotation lock 1; wm user-rotation lock 1"); time.sleep(5); look("p11-across")
    wide = max(int(re.findall(r"\d+", n.get("bounds"))[2]) for n in drive.screen()); kept = "Drehmin" in texts()
    shell("settings put system user_rotation 0; cmd window user-rotation lock 0; wm user-rotation lock 0"); time.sleep(5); look("p11-upright")
    # A phone stays upright, as on iOS. Tablets and open foldables turn.
    assert wide < 1500, f"the phone turned: {wide}"
    assert kept and "Drehmin" in texts(), "what was typed is gone"


def point_12():
    for page in ("house", "pills", "sparkles"):
        drive.tap(drive.wait(page)); time.sleep(4); shell(f"dumpsys gfxinfo {APP} reset")
        for _ in range(3): shell("input swipe 500 1600 500 500 300"); shell("input swipe 500 600 500 1700 300")
        said = shell(f"dumpsys gfxinfo {APP}")
        say(f"12 {page}: " + ", ".join(re.findall(r"(?:Total frames rendered|Janky frames|90th percentile): .*", said)[:3]) + " (emulator, no graphics chip)")


def points():
    shell(f"pm uninstall {APP}"); drive.adb("logcat", "-b", "all", "-c")
    install(APK); start(); sign_in(); time.sleep(5)
    for number, part in ((1, point_1), (4, point_4), (6, point_6), (7, point_7), (9, point_9), (10, point_10), (11, point_11), (12, point_12)):
        try: again(); part(); check(f"point {number}", True)
        except BaseException as error:
            check(f"point {number}", False, repr(error)[:1500]); look(f"p{number}-stopped")
            shell("settings put system user_rotation 0; cmd uimode night no; input keyevent KEYCODE_HOME")
    crashes("points")


def sizes():
    """Every page that matters in both languages and looks, at the usual and the largest font."""
    shell(f"pm uninstall {APP}"); install(APK, "-g"); shell(f"appops set {APP} SCHEDULE_EXACT_ALARM allow")
    say(shell("wm size").strip() + " " + shell("wm density").strip().replace("\n", " "))
    start(); sign_in()
    time.sleep(5); follow_the_phone()
    for language, night, font in (("de-DE", "no", "2.0"), ("de-DE", "yes", "1.0"), ("en-US", "no", "1.0"), ("en-US", "yes", "2.0")):
        name = f"{language[:2]}-{'dark' if night == 'yes' else 'light'}-{font[0]}"
        shell(f"cmd locale set-app-locales {APP} --user 0 --locales {language}; cmd uimode night {night}; settings put system font_scale {font}"); time.sleep(3)
        try:
            again(); time.sleep(4); look(f"{name}-1home")
            for index, page in enumerate(("pills", "sparkles", "ellipsis"), 2): drive.tap(drive.wait(page)); look(f"{name}-{index}{page}")
            drive.tap(drive.wait("more.toolbar.gear")); look(f"{name}-5settings")
            drive.tap(drive.wait("settings.hub.account")); look(f"{name}-6account")
            again(); drive.tap(drive.wait("plus.circle")); look(f"{name}-7log")
            drive.tap(drive.wait("capture.picker.row.measurement")); look(f"{name}-8measurement")
            again(); drive.tap(drive.wait("pills")); drive.tap(drive.wait("medications.header.addButton")); look(f"{name}-9medication")
            check(f"{name}: all pages", True)
        except BaseException as error: check(f"{name}: all pages", False, repr(error)[:800]); look(f"{name}-stopped")
    if "fold" in os.environ.get("DEVICE", ""):
        print(shell("cmd device_state print-states")); again(); drive.tap(drive.wait("pills")); drive.tap(drive.wait("medications.header.addButton")); drive.wait("hl.sheet.confirm"); time.sleep(2)
        enter(lambda: drive.fields()[0], "Faltmin"); was = pid(); look("fold-open")
        drive.adb("emu", "fold"); time.sleep(6); shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard"); time.sleep(3); look("fold-closed"); closed = "Faltmin" in texts()
        drive.adb("emu", "unfold"); time.sleep(6); look("fold-open-again")
        check("folding keeps what was typed", closed and "Faltmin" in texts() and was == pid())
        screen = list(map(int, re.findall(r"\d+", shell("dumpsys window displays | grep -m1 -o 'cur=[0-9x]*'"))))
        root = next(list(map(int, re.findall(r"\d+", n.get("bounds")))) for n in drive.screen() if n.get("resource-id") == "android:id/content")
        check("opened, the app has the whole width", root[0] == 0 and root[2] == screen[0], f"{root} of {screen}")
    crashes("sizes")


def alarms():
    """When the phone wakes the app, as the system has it written down."""
    return [time.strftime("%d. %H:%M", time.gmtime(int(t) / 1000)) for t in re.findall(r"type 0 when (\d+) %s\}" % re.escape(APP), shell("dumpsys alarm"))][:5]


def notices(): return len(re.findall(r"NotificationRecord\(\S+ pkg=%s " % APP, shell("dumpsys notification --noredact")))


def reminder(opened=False):
    """A reminder that the released version planned rings after the update: with the app not opened since, or opened without a network, where its list is gone."""
    name = "reminder-offline" if opened else "reminder"
    shell(f"pm uninstall {APP}"); drive.adb("logcat", "-b", "all", "-c")
    due = time.time() // 60 * 60 + 8 * 60; clock = lambda t: time.strftime("%H:%M", time.gmtime(t))
    sql("update medication_schedules set window_start='%s', times_of_day=array['%s'], window_end='%s' where medication_id in (select id from medications where name like 'Lisinopril%%')" % (clock(due), clock(due), clock(due + 3600)))
    sql("delete from medication_intake_events where taken_at is null"); forget()
    install(PUBLIC, "-g"); shell(f"appops set {APP} SCHEDULE_EXACT_ALARM allow"); start(); sign_in(); time.sleep(5)
    drive.tap(drive.wait("pills")); time.sleep(15); look(f"{name}-old"); card = [t for t in texts() if t.startswith("Lisinopril 10 mg. ")]; shell("input keyevent KEYCODE_HOME"); time.sleep(5)
    told = time.strftime("%-I:%M", time.gmtime(due)); check(f"{name}: the phone has the plan with the new time", any(f". {told}" in t for t in card), f"{told} in {card}")
    say(f"{name}: due {clock(due)}, before the update {alarms()}")
    check(f"{name}: nothing rang before the update", notices() == 0 and time.time() < due - 30)
    install(APK, "-r"); time.sleep(10); say(f"{name}: after the update {alarms()}")
    if opened:
        network(False); start(); drive.wait("house"); time.sleep(5); look(f"{name}-empty"); drive.tap(drive.wait("pills")); look(f"{name}-empty-medications")
        shell("input keyevent KEYCODE_HOME"); say(f"{name}: after it was opened {alarms()}")
    while time.time() < due + 90 and not notices(): time.sleep(2)
    rang = time.time() - due
    check(f"{name}: it rings after the update", notices() > 0, f"{rang:.0f} s after its time")
    shell("cmd statusbar expand-notifications"); look(f"{name}-rang"); shell("cmd statusbar collapse")
    network(True); signed_in(name); crashes(name)


parts = (("sizes", sizes),) if os.environ.get("MODE") == "sizes" else (("first", first), ("apk", lambda: update(APK, "apk")), ("play", lambda: update(PLAY, "play")), ("points", points), ("public", lambda: update(APK, "public", PUBLIC)), ("reminder", reminder), ("reminder-offline", lambda: reminder(True)))
for name, part in parts:
    try: part()
    except BaseException as error:
        check(f"{name}: runs through", False, repr(error)); picture(f"{name}-stopped"); crashes(name)
        network(True)
sys.exit(1 if failed else 0)
