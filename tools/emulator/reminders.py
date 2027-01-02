#!/usr/bin/env python3
"""Puts a phone to sleep, restarts it and turns its clock, and looks whether the reminders come.

    reminders.py APPLICATION_ID APK FOLDER [CASES]

Runs against an emulator image that allows `adb root`. The debug build brings a
page that sets a medication without a server (ReminderLabActivity). What
happened is read from the app's own log of the reminders and from `dumpsys`, so
the log is tested along with the alarms. CASES is a pattern such as `D6|D7`,
all of them without it. A case that fails does not stop the
ones after it. The two R cases need a server with an account on it, named by
HEALTHLOG_SERVER as ADDRESS EMAIL PASSWORD as the phone reaches it. They wait
for the real clock, because the server has one of its own.
"""

import calendar
import http.cookiejar
import http.server
import json
import os
import pathlib
import re
import subprocess
import sys
import threading
import time
import traceback
import urllib.error
import urllib.request
import uuid
from datetime import datetime, timezone
from xml.etree import ElementTree
from zoneinfo import ZoneInfo

import drive

APP, APK, OUT = sys.argv[1], sys.argv[2], pathlib.Path(sys.argv[3])
FILES = f"/data/user/0/{APP}/no_backup/HealthLog"
OPEN = f"/data/user_de/0/{APP}/no_backup/Reminders"
ONLY = re.compile(rf"\b({sys.argv[4]})\b" if sys.argv[4:] and sys.argv[4] else "")
NAME = "Secretin"
PORT = 8080
results = []


def shell(command, check=False):
    done = subprocess.run(["adb", "shell", command], capture_output=True, text=True, timeout=120)
    if check and done.returncode:
        raise AssertionError(f"{command}: {done.stdout}{done.stderr}")
    return done.stdout.replace("\r", "")


def until(what, look, seconds, every=2):
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        if found := look():
            return found
        time.sleep(every)
    raise AssertionError(f"{what}: not within {seconds} s")


def boot():
    subprocess.run(["adb", "wait-for-device"], timeout=180)
    until("boot", lambda: shell("getprop sys.boot_completed").strip() == "1", 180)
    subprocess.run(["adb", "root"], capture_output=True, timeout=60)
    subprocess.run(["adb", "wait-for-device"], timeout=60)


def restart_phone():
    """As with the power button. `adb reboot` cuts the phone off, and it forgets what was allowed in the last half hour."""
    shell("svc power reboot")
    time.sleep(15)
    boot()


# MARK: - What the phone says


def clock():
    return int(shell("date +%s").strip())


def on_the_clock(at):
    # Not asked of the phone: with a moment to read, the `date` of Android 9 can be an hour off.
    return datetime.fromtimestamp(at, ZoneInfo(shell("getprop persist.sys.timezone").strip() or "UTC")).strftime("%H:%M")


def log():
    text = shell(f"cat {OPEN}/reminder-log.json 2>/dev/null")
    return json.loads(text) if text.strip() else []


def seconds(entry):
    parse = lambda text: time.mktime(time.strptime(text, "%Y-%m-%dT%H:%M:%SZ"))
    return parse(entry["rang"]) - parse(entry["planned"])


def alarms():
    """The moments the system holds for the app, in milliseconds, with the way each is set."""
    dump = shell("dumpsys alarm")
    found = {}
    # The next wake is named once more below the list, on Android 9 also long after it was deleted.
    for block in re.split(r"\n\s+(?=(?:RTC|ELAPSED)\w* #\d+: Alarm\{|Next wake from idle:)", dump):
        if block.startswith("Next wake") or "DOSE_ALARM" not in block or APP not in block:
            continue
        # Android 9 says it in the head of the alarm alone.
        at = re.search(r"origWhen[= ](\d{13}|[\d\-]+ [\d:.]+)", block) or re.search(r" when (\d{13}) ", block)
        way = "clock" if "Alarm clock:" in block else "exact" if re.search(r"window=0\b", block) else "inexact"
        found[at[1] if at else block[:80]] = way
    return found


def shade():
    return shell(f"dumpsys notification --noredact | grep -A60 'pkg={APP}'")


def insistent():
    """Whether a critical dose repeats its sound. FLAG_INSISTENT is 4; older versions write the number, newer ones the word."""
    flags = re.search(r"channel=dose\.critical\.v1.*?flags=(\S+)", shade())
    return flags and ("INSISTENT" in flags[1] or int(flags[1], 16) & 4)


def sounds():
    """Who rings: the system has a MediaPlayer for it, the app an AudioTrack."""
    return " and ".join(sorted(set(re.findall(r"type:android\.media\.(\w+) .*state:started .*USAGE_ALARM", shell("dumpsys audio")))))


def standing():
    """The notifications of critical doses in the shade."""
    return len(re.findall(rf"NotificationRecord\(\w+: pkg={re.escape(APP)} .*dose\.critical\.v1", shell("dumpsys notification --noredact")))


def nobody_but(who, seconds, shown=1):
    """Past the moment at which the app would try again."""
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        assert (now := sounds()) in (who, ""), now
        time.sleep(0.5)
    assert (standing(), len(log())) == (shown, 1), (standing(), log())


# MARK: - What a person does


def set_medication(*after, critical=False, server=False):
    """Doses that many minutes from now, on the full minute. Answers their moments."""
    now = clock()
    moments = [(now // 60 + minutes) * 60 for minutes in after]
    times = ",".join(on_the_clock(at) for at in moments)
    extras = f"--es times {times}" + (" --ez critical true" if critical else "") + (f" --es server http://10.0.2.2:{PORT}" if server else "")
    shell(f"am start -W -n {APP}/dev.healthlog.android.app.ReminderLabActivity {extras}", check=True)
    until("the alarms stand", lambda: len(alarms()) >= len(set(moments)), 20)
    shell("input keyevent KEYCODE_HOME")
    return moments


def windows():
    """The shade is a window of the system and not the one `drive.screen` looks at."""
    said = shell("uiautomator dump --windows /sdcard/windows.xml")
    try:
        return list(ElementTree.fromstring(shell("cat /sdcard/windows.xml")).iter("node"))
    except ElementTree.ParseError:
        print("the windows cannot be read:", said)
        return []


def take():
    """A tap on the first button of the reminder. Not every image lets the tree of the shade be read; there the tap goes as the broadcast it is."""
    seen = []
    for _ in range(5):
        seen = windows()
        for node in seen:
            if (node.get("text") or node.get("content-desc") or "").strip().lower() == "take":
                drive.tap(node)
                return "tapped"
        time.sleep(2)
    print("in the shade:", [n.get("text") for n in seen if n.get("text")])
    key = re.search(rf"pkg={re.escape(APP)} .*? tag=(\S+) ", shell("dumpsys notification --noredact"))[1]
    shell(f"am broadcast -a dev.healthlog.android.DOSE_TAKE -n {APP}/dev.healthlog.android.services.DoseActionReceiver --es doseKey '{key}' --es answerID {uuid.uuid4()}", check=True)
    return "sent as a broadcast"


def wake():
    shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
    time.sleep(2)


def skip_to(at):
    """The clock, not the wait: an alarm of the wall clock follows it."""
    # Android 9 has the command and does not obey it. Its alarms hear of the clock of the kernel too.
    # In UTC and written out, because its `date @` is an hour off in some zones.
    written = datetime.fromtimestamp(int(at), timezone.utc).strftime("%m%d%H%M%Y.%S")
    shell(f"cmd alarm set-time {int(at) * 1000} || date -u {written}", check=True)
    off = clock() - int(at)
    assert 0 <= off < 30, f"the clock of the phone is {off} s off"


def run_jobs():
    """What Android does with a job on its own: within the hour, and later for an app nobody opens."""
    listed = shell(f"dumpsys jobscheduler {APP}")
    jobs = re.findall(rf"JOB (?:(\S+):|#)u\d+a\d+/(\d+): \S+ (?:@\S+@)?{re.escape(APP)}/", listed)
    assert jobs, "no job of the app: " + listed[:300]
    for space, job in dict.fromkeys(jobs):
        print("the job:", shell(f"cmd jobscheduler run -f {f'-n {space}' if space else ''} {APP} {job} 2>&1").strip())


def unlock(pin):
    """Until it is: after a start the lock screen needs its time before it takes a key."""
    def unlocked():
        shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; sleep 2; input text " + pin + "; input keyevent KEYCODE_ENTER; sleep 2")
        return "RUNNING_UNLOCKED" in shell("am get-started-user-state 0")

    until("the phone is unlocked", unlocked, 90)


def permission():
    return shell(f"dumpsys package {APP} | grep -i 'POST_NOTIFICATIONS: '").strip()


class NotHere(Exception):
    """The phone has nothing of what the case is about. That is no failure, and no proof either."""


def sdk():
    return int(shell("getprop ro.build.version.sdk"))


def has_the_right():
    if sdk() < 31:
        raise NotHere("before Android 12 nobody can take the right to exact alarms away")


def press(words):
    """What somebody taps in the settings of the system, found by its words."""
    def found():
        # In a list, because an element without children counts as false.
        return [n for n in drive.screen() if re.fullmatch(words, n.get("text", ""), re.I)]

    try:
        drive.tap(until(f"'{words}'", found, 20)[0])
    except AssertionError as error:
        raise AssertionError(f"{error}; on the screen: {[n.get('text') for n in drive.screen() if n.get('text')]}") from None


def silence():
    """Before Android 13 there is no permission to refuse, only the switch of the settings."""
    shell(f"am start -W -a android.settings.APP_NOTIFICATION_SETTINGS --es android.provider.extra.APP_PACKAGE {APP}", check=True)
    said = lambda: re.search(rf"AppSettings: {re.escape(APP)} .*importance=NONE", shell("dumpsys notification"))
    assert not said(), "the notifications were off already"
    press("Show notifications")
    until("the notifications are off", said, 20)
    shell("input keyevent KEYCODE_HOME")


def fresh(notifications=True, exact=True):
    if not exact:
        has_the_right()
    wake()
    shell("dumpsys deviceidle unforce; dumpsys battery reset; cmd connectivity airplane-mode disable; settings put global auto_time 0; settings put global auto_time_zone 0")
    shell(f"pm clear {APP}", check=True)
    shell(f"dumpsys deviceidle whitelist -{APP}")
    shell(f"am set-standby-bucket {APP} active")
    if sdk() < 33:
        # `pm clear` has put the switch back.
        if not notifications:
            silence()
    elif notifications:
        # With the mark of an answer: what nobody answered Android may take back at the next start.
        shell(f"pm grant {APP} android.permission.POST_NOTIFICATIONS; pm set-permission-flags {APP} android.permission.POST_NOTIFICATIONS user-set", check=True)
    shell(f"appops set {APP} SCHEDULE_EXACT_ALARM {'allow' if exact else 'deny'}")
    time.sleep(1)


def rang(count, seconds_to_wait):
    return until(f"{count} reminder(s)", lambda: (entries := log()) and len(entries) >= count and entries, seconds_to_wait)


def settle(entries, **expected):
    for entry in entries:
        for key, value in expected.items():
            assert entry.get(key) == value, f"{key} is {entry.get(key)}, not {value}: {entry}"


def case(name):
    def run(body):
        # The S cases take an hour and run only when they are asked for.
        if not ONLY.search(name) or (name.startswith("S") and not ONLY.pattern):
            return
        begin = time.monotonic()
        try:
            said = body() or ""
            results.append((name, "ok", said))
        except NotHere as reason:
            results.append((name, "not here", str(reason)))
        except Exception as error:  # noqa: BLE001 - every case has to be tried
            traceback.print_exc()
            results.append((name, "FAILED", str(error).replace("\n", " ")[:600]))
            (OUT / f"{len(results)}-alarms.txt").write_text(shell(f"dumpsys alarm | grep -B2 -A12 {APP}"))
            (OUT / f"{len(results)}-log.txt").write_text(json.dumps(log(), indent=1) + shell(f"logcat -d -t 4000 | grep -E ' WM-|AndroidRuntime|HealthLog|{APP}' | grep -v WindowManager | tail -150"))
            (OUT / f"{len(results)}-sound.txt").write_text(shell("settings get system alarm_alert; dumpsys audio; logcat -d -t 20000 | grep -iE 'ringtone|NotificationPlayer|NotificationService|MediaPlayer|AudioTrack|MediaScanner|MediaProvider' | tail -80"))
            subprocess.run(f"adb exec-out screencap -p > '{OUT}/{len(results)}.png'", shell=True)
        print(f"{results[-1][1]:8} {name} ({time.monotonic() - begin:.0f} s) {results[-1][2]}", flush=True)

    return run


# MARK: - The server of a dose


class Server(http.server.BaseHTTPRequestHandler):
    taken = []

    def answer(self, data):
        body = json.dumps({"data": data, "error": None}).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        body = self.rfile.read(int(self.headers.get("Content-Length", 0)))
        if self.path.endswith("/intake/bulk"):
            Server.taken.append(json.loads(body))
            return self.answer({"entries": [{"index": 0, "status": "inserted", "id": "row-1"}]})
        self.answer({})

    def do_GET(self):
        path = self.path.split("?")[0]
        if re.fullmatch(r"/api/medications/[^/]+/intake", path):
            # Read before a dose goes to a server that has not said it refuses a second one. Unreadable, the dose waits.
            return self.answer({"events": [], "meta": {"total": 0, "limit": 200, "offset": 0}})
        self.answer([] if path == "/api/medications/intake" else {})

    def log_message(self, *arguments):
        """What was asked stands in the log of the run, or a dose that waits looks like one that is lost."""
        print("asked:", self.requestline, flush=True)


threading.Thread(target=http.server.ThreadingHTTPServer(("0.0.0.0", PORT), Server).serve_forever, daemon=True).start()
OUT.mkdir(parents=True, exist_ok=True)
boot()
subprocess.run(["adb", "install", "-r", APK], check=True, capture_output=True)
shell("settings put system time_12_24 24; settings put global stay_on_while_plugged_in 0; settings put system screen_off_timeout 1800000")


# MARK: - The cases


@case("D1 a sleeping phone rings within a minute")
def doze():
    fresh()
    set_medication(2)
    shell("input keyevent KEYCODE_SLEEP; dumpsys battery unplug; dumpsys deviceidle enable")
    assert "idle" in shell("dumpsys deviceidle force-idle").lower()
    entry = rang(1, 200)[0]
    settle([entry], way="exact", cause="alarm", outcome="shown")
    assert seconds(entry) < 60, entry
    assert NAME in shade()
    return f"{seconds(entry):.0f} s after its time"


@case("D2 a sleeping phone rings without the right as well")
def doze_without_right():
    fresh(exact=False)
    at = set_medication(5)[0]
    assert set(alarms().values()) == {"inexact"}, alarms()
    shell("input keyevent KEYCODE_SLEEP; dumpsys battery unplug; dumpsys deviceidle enable")
    assert "idle" in shell("dumpsys deviceidle force-idle").lower()
    # Android may take its time with such an alarm, ten minutes at least.
    skip_to(at + 15 * 60)
    entry = rang(1, 120)[0]
    settle([entry], way="inexact", outcome="shown")
    return f"{seconds(entry):.0f} s after its time, woken by {entry['cause']}"


@case("D3 three doses in the strictest standby bucket without the right, as it turns out")
def bucket_without_right():
    """Google's page and the source of Android disagree about it, so this one writes down what happens."""
    fresh(exact=False)
    moments = set_medication(5, 45, 85)
    shell(f"dumpsys battery unplug; am set-standby-bucket {APP} restricted")
    for at in moments:
        skip_to(at + 15 * 60)
        time.sleep(45)
        shell(f"am set-standby-bucket {APP} restricted")
    entries = log()
    said = ", ".join(f"{seconds(entry):.0f} s by {entry['cause']}" for entry in entries)
    return f"{len(entries)} of {len(moments)} came: {said}"


@case("D3 three doses in the strictest standby bucket")
def bucket():
    fresh()
    moments = set_medication(2, 12, 22)
    shell(f"dumpsys battery unplug; am set-standby-bucket {APP} restricted")
    for number, at in enumerate(moments, 1):
        skip_to(at - 15)
        entries = rang(number, 90)
        shell(f"am set-standby-bucket {APP} restricted")
    settle(entries, way="exact", outcome="shown")
    assert max(map(seconds, entries)) < 60, entries
    return ", ".join(f"{seconds(entry):.0f} s" for entry in entries)


@case("D5 the right is taken away, the hourly job sets the alarms anew, and the phone still rings")
def without_right():
    has_the_right()
    fresh()
    shell("logcat -c")
    moments = set_medication(100)
    until("the first run of the job", lambda: "Worker result SUCCESS" in shell("logcat -d -s WM-WorkerWrapper | grep ReminderRefreshWorker"), 90)
    # WorkManager runs it again only when its hour is over, whatever the system says.
    skip_to(clock() + 65 * 60)
    time.sleep(5)
    shell(f"appops set {APP} SCHEDULE_EXACT_ALARM deny")
    until("Android deletes the alarms", lambda: not alarms(), 20)
    run_jobs()
    until("the alarms are back", alarms, 90)
    assert set(alarms().values()) == {"inexact"}, alarms()
    # Such an alarm has a window. Once that is over it has to have rung.
    skip_to(moments[0] + 40 * 60)
    entry = rang(1, 120)[0]
    settle([entry], way="inexact", outcome="shown")
    return f"{seconds(entry):.0f} s after its time"


@case("D4 the exemption from the battery saving alone is enough to be on time")
def exempt():
    fresh(exact=False)
    shell(f"dumpsys deviceidle whitelist +{APP}")
    skip_to(set_medication(5)[0] - 15)
    entry = rang(1, 90)[0]
    settle([entry], way="exact", outcome="shown")
    assert seconds(entry) < 60, entry
    return f"{seconds(entry):.0f} s after its time"


@case("D6 and D8 the same alarms after an update and after a restart")
def restart():
    fresh()
    set_medication(30, 90)
    before = alarms()
    subprocess.run(["adb", "install", "-r", APK], check=True, capture_output=True)
    until("after the update", lambda: alarms() == before, 60)
    restart_phone()
    until("after the restart", lambda: alarms() == before, 120)
    return f"{len(before)} alarms"


@case("D6 a critical dose nobody answered rings on after an update and after a restart")
def unanswered():
    fresh()
    skip_to(set_medication(5, critical=True)[0] - 15)
    rang(1, 90)
    subprocess.run(["adb", "install", "-r", APK], check=True, capture_output=True)
    until("after the update", lambda: NAME in shade(), 60)
    restart_phone()
    until("after the restart", lambda: NAME in shade(), 120)
    assert insistent(), "it only stands"
    assert len(log()) == 1, log()


@case("D7 a phone nobody has unlocked since its start says that something is due, and not what")
def locked():
    if shell("getprop ro.crypto.type").strip() != "file":
        raise NotHere("this phone keeps nothing locked until then")
    fresh()
    shell("locksettings set-pin 1379", check=True)
    try:
        moments = set_medication(15)
        restart_phone()
        assert "RUNNING_LOCKED" in shell("dumpsys user | grep -m1 -A6 'UserInfo{0'") + shell("am get-started-user-state 0"), "the phone is not locked"
        until("the alarm stands before the first unlock", alarms, 90)
        skip_to(moments[0] - 15)
        entry = rang(1, 90)[0]
        assert entry["outcome"] == "shownLocked", f"{entry} {permission()}"
        # An emulator is busy after its start, a minute more is its own.
        assert seconds(entry) < 120, entry
        text = shell("dumpsys notification --noredact")
        assert APP in text and NAME not in text and "10 mg" not in text, "the notification names the medication"
        assert NAME not in shell(f"cat {OPEN}/*")
        unlock("1379")
        until("the right one in its place", lambda: NAME in shade(), 60)
        assert len(log()) == 1, log()
        return f"{seconds(entry):.0f} s after its time, {len(moments)} dose"
    finally:
        shell("locksettings clear --old 1379")


@case("D9 the process is gone, the answer without a network waits, and arrives once")
def answer():
    fresh()
    Server.taken.clear()
    moments = set_medication(5, server=True)
    shell(f"am kill {APP}")
    skip_to(moments[0] - 15)
    rang(1, 90)
    shell("cmd connectivity airplane-mode enable")
    shell(f"am kill {APP}")
    wake()
    shell("cmd statusbar expand-notifications")
    said = take()
    until("the notification goes", lambda: NAME not in shade(), 30)
    until("the dose counts as taken on the phone", lambda: '"awaitsUpload":true' in shell(f"cat {FILES}/resolved-doses.json"), 10)
    shell("cmd statusbar collapse; cmd connectivity airplane-mode disable")
    assert not Server.taken, "nothing can have arrived"
    until("the server has it", lambda: Server.taken, 150)
    time.sleep(15)
    keys = {entry["idempotencyKey"] for body in Server.taken for entry in body["entries"]}
    assert len(keys) == 1, Server.taken
    return f"{said}, sent {len(Server.taken)} time(s) under one key"


@case("D10 the clock is turned back and forward, no dose twice and none missing")
def turned_clock():
    fresh()
    moments = set_medication(5, 65)
    skip_to(moments[0] - 15)
    rang(1, 90)
    skip_to(moments[0] - 600)
    time.sleep(5)
    skip_to(moments[0] - 5)
    time.sleep(10)
    assert len(log()) == 1, log()
    # Past the second dose, by two minutes.
    skip_to(moments[1] + 120)
    entries = rang(2, 40)
    settle(entries, outcome="shown")
    return f"{len(entries)} doses, {len(entries)} reminders"


def night(zone, before, at, expected):
    """`before` and `at` are moments in UTC; the dose is planned for half past two on the clock."""
    fresh()
    shell(f"cmd alarm set-timezone {zone}")
    utc = lambda text: int(subprocess.run(["date", "-u", "-d", text, "+%s"], capture_output=True, text=True, check=True).stdout)
    skip_to(utc(before))
    shell(f"am start -W -n {APP}/dev.healthlog.android.app.ReminderLabActivity --es times 02:30", check=True)
    until("the alarms stand", alarms, 20)
    shell("input keyevent KEYCODE_HOME")
    skip_to(utc(at) - 20)
    entries = rang(1, 90)
    assert entries[0]["planned"] == expected and seconds(entries[0]) < 60, entries
    skip_to(utc(at) + 7200)
    time.sleep(10)
    assert len(log()) == 1, log()
    return expected


@case("D10 the night the clocks go forward")
def spring():
    return night("Europe/Berlin", "2027-03-27 20:00", "2027-03-28 01:30", "2027-03-28T01:30:00Z")


@case("D10 the night the clocks go back")
def autumn():
    """The clock shows half past two twice. The dose is due at the first, as on the server."""
    return night("Europe/Berlin", "2027-10-30 20:00", "2027-10-31 00:30", "2027-10-31T00:30:00Z")


@case("D10 another time zone, the dose stays at its time on the clock")
def other_zone():
    fresh()
    shell("cmd alarm set-timezone Europe/Berlin")
    set_medication(60)
    before = alarms()
    shell("cmd alarm set-timezone Europe/London")
    until("the alarms move", lambda: alarms() and alarms() != before, 40)
    return f"{sorted(before)[0]} became {sorted(alarms())[0]}"


@case("D12 stopped by force, the alarms stand again when the app is opened")
def forced():
    fresh()
    set_medication(30, 90)
    before = alarms()
    shell(f"am force-stop {APP}")
    until("Android deletes the alarms", lambda: not alarms(), 20)
    shell(f"am start -W -n {APP}/dev.healthlog.android.app.MainActivity", check=True)
    until("the alarms are back", lambda: alarms() == before, 40)


@case("D14 without notifications nothing breaks, and the log says so")
def blocked():
    fresh(notifications=False)
    skip_to(set_medication(5)[0] - 15)
    settle(rang(1, 90), outcome="blocked")


@case("D15 a critical dose is an alarm clock and sounds as one")
def critical():
    # Android 9 in CI counts as not set up until its second start, see S3.
    shell("settings put global device_provisioned 1; settings put secure user_setup_complete 1")
    restart_phone()
    fresh()
    moments = set_medication(5, critical=True)
    assert set(alarms().values()) == {"clock"}, alarms()
    skip_to(moments[0] - 15)
    settle(rang(1, 90), way="alarmClock", outcome="shown", isCritical=True)
    assert insistent(), shade()[:1500]
    assert until("the alarm sounds", sounds, 20, every=0.5) == "MediaPlayer", "the system rings here, not the app"
    nobody_but("MediaPlayer", 75)
    return "the system rings, and nobody else"


def heard(rest):
    """Ten critical doses, each after a start of the phone and `rest` seconds of peace. Every one has to be heard, so all are told."""
    said = []
    for number in range(1, 11):
        restart_phone()
        fresh()
        time.sleep(rest)
        moments = set_medication(3, critical=True)
        shell("logcat -c")
        skip_to(moments[0] - 10)
        settle(rang(1, 90), way="alarmClock", outcome="shown", isCritical=True)
        begin = time.monotonic()
        try:
            who = until("the alarm sounds", sounds, 90, every=0.5)
            said.append(f"{who} after {time.monotonic() - begin:.0f} s")
        except AssertionError:
            said.append("SILENT")
        (OUT / f"sound-{rest}-{number}.txt").write_text(shell(
            "settings get system alarm_alert; dumpsys notification | grep -iE 'mInterruptionFilter|mZenMode|zen_mode|mSoundNotificationKey|mVibrateNotificationKey|mCallState|mDisableNotificationEffects'; "
            "dumpsys vibrator | head -40; dumpsys audio; logcat -d | grep -iE 'ringtone|NotificationPlayer|NotificationService|MediaPlayer|AudioTrack|AudioFocus|MediaFocus|AudioService|MediaScanner|MediaProvider|HealthLog|ZenLog' | tail -200"))
        print(f"  {number}: {said[-1]}", flush=True)
    assert "SILENT" not in said, said
    return ", ".join(said)


@case("S1 a critical dose is heard right after the phone has started, ten times")
def heard_at_once():
    return heard(0)


@case("S2 a critical dose is heard after the phone has rested, ten times")
def heard_after_a_rest():
    return heard(180)


@case("S3 a critical dose is heard although the system plays no sound for any notification")
def heard_without_the_system():
    """As on a phone nobody has set up yet: Android shows a notification there and keeps quiet, without a word to the app."""
    shell("settings put global device_provisioned 0")
    try:
        restart_phone()
        fresh()
        # Somebody is signed in, which the app learns when it starts anew. Without an account the answer below is refused and the dose stays open.
        moments = set_medication(5, critical=True, server=True)
        skip_to(moments[0] - 15)
        settle(rang(1, 90), outcome="shown", isCritical=True)
        who = until("somebody rings", sounds, 20, every=0.5)
        if who == "MediaPlayer":
            raise NotHere("this Android plays it all the same")
        vibration = shell("dumpsys vibrator")
        assert APP in vibration or "usage=ALARM" in vibration or "USAGE_ALARM" in vibration, vibration[:1500]
        until("it ends", lambda: not sounds(), 20)
        # Nobody has answered, so it comes again within the minute, even when Android has ended the app in between.
        shell(f"am kill {APP}")
        until("the app has ended", lambda: not shell(f"pidof {APP}").strip(), 10)
        until("the app rings once more", sounds, 75, every=0.5)
        shell("cmd statusbar expand-notifications")
        said = take()
        until("the answer ends it", lambda: not sounds(), 4, every=0.3)
        skip_to(moments[0] + 7 * 60 - 5)
        nobody_but("", 30, shown=0)
        return f"twice by the app, and {said} ends it"
    finally:
        shell("settings put global device_provisioned 1")
        restart_phone()


@case("S5 a critical dose is heard although the tone for alarms is gone")
def heard_without_a_tone():
    tone = shell("settings get system alarm_alert").strip()
    fresh()
    shell("settings put system alarm_alert content://media/internal/audio/media/999999")
    try:
        moments = set_medication(5, critical=True)
        skip_to(moments[0] - 15)
        settle(rang(1, 90), outcome="shown", isCritical=True)
        who = until("somebody rings", sounds, 20, every=0.5)
        time.sleep(10)
        assert standing() == 1
        return f"{who} rings"
    finally:
        shell(f"settings put system alarm_alert '{tone}'")


@case("S4 a phone set to total silence stays silent, and the dose stands in the shade")
def silence_is_kept():
    fresh()
    if sdk() < 30:
        # No command for it yet, so the way a person takes: alarms are no exception, and on it goes.
        shell("am start -W -a android.settings.ZEN_MODE_SETTINGS", check=True)
        press("Sound & vibration")
        press("(Allow )?alarms")
        shell("input keyevent KEYCODE_BACK")
        press("Turn on now")
        shell("input keyevent KEYCODE_HOME")
    else:
        shell("cmd notification set_dnd none")
    try:
        # One lets only the exceptions through, two nothing at all.
        assert shell("settings get global zen_mode").strip() == ("1" if sdk() < 30 else "2"), "the phone is not silent"
        moments = set_medication(5, critical=True)
        skip_to(moments[0] - 15)
        settle(rang(1, 90), outcome="shown", isCritical=True)
        nobody_but("", 80)
    finally:
        if sdk() >= 30:
            shell("cmd notification set_dnd off")


# MARK: - The same with a real server


class Account:
    """What the server holds, asked past the phone."""

    def __init__(self):
        self.address, self.email, self.password = os.environ["HEALTHLOG_SERVER"].split(" ", 2)
        self.browser = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        self.ask("POST", "/api/auth/login", {"email": self.email, "password": self.password})
        self.zone = self.ask("GET", "/api/auth/me")["timezone"]

    def ask(self, method, path, body=None):
        here = self.address.replace("10.0.2.2", "localhost")
        request = urllib.request.Request(here + path, json.dumps(body).encode() if body else None, {"Content-Type": "application/json", "Origin": here}, method=method)
        try:
            with self.browser.open(request, timeout=30) as answer:
                return json.loads(answer.read() or b"{}").get("data")
        except urllib.error.HTTPError as error:
            raise AssertionError(f"{method} {path}: {error.code} {error.read()[:400]}") from error

    def plan(self, minutes):
        """One medication, due that many minutes from now and no other time. Answers its id and the moment."""
        for medication in self.ask("GET", "/api/medications"):
            self.ask("DELETE", f"/api/medications/{medication['id']}")
        at = (clock() // 60 + minutes) * 60
        time_of_day = on_the_clock(at)
        made = self.ask("POST", "/api/medications", {
            "name": NAME, "dose": "10 mg", "schedules": [{"windowStart": time_of_day, "windowEnd": time_of_day, "timesOfDay": [time_of_day], "rrule": "FREQ=DAILY"}],
        })
        return made["id"], at

    def taken(self, medication):
        moment = lambda text: calendar.timegm(time.strptime(text[:19], "%Y-%m-%dT%H:%M:%S"))
        events = self.ask("GET", f"/api/medications/{medication}/intake?limit=50")["events"]
        return [(moment(event["scheduledFor"]), moment(event["takenAt"])) for event in events if event["takenAt"]]


def signed_in(minutes):
    """A phone that has just met this account, with one dose on its way."""
    fresh()
    account = Account()
    shell(f"cmd alarm set-timezone {account.zone}")
    medication, at = account.plan(minutes)
    shell(f"am start -W -n {APP}/dev.healthlog.android.app.MainActivity", check=True)
    drive.sign_in(account.address, account.email, account.password)
    until("the alarms stand", alarms, 60)
    shell("input keyevent KEYCODE_HOME")
    assert clock() < at - 20, "the sign-in took longer than the dose is away"
    return account, medication, at


def answered(account, medication, at, tapped):
    """One dose, on its slot, at the moment of the tap. And the phone asks no more."""
    time.sleep(20)
    doses = account.taken(medication)
    assert len(doses) == 1, f"{len(doses)} doses: {doses}"
    slot, taken = doses[0]
    assert slot == at, f"the dose of {at} lies on {slot}"
    assert abs(taken - tapped) < 20, f"taken at {taken}, tapped at {tapped}"
    assert NAME not in shade() and len(log()) == 1, log()


if "HEALTHLOG_SERVER" in os.environ:

    @case("R1 a sleeping phone rings for a dose of the server, and the answer from the notification is there once")
    def answer_to_server():
        account, medication, at = signed_in(6)
        shell("input keyevent KEYCODE_SLEEP; dumpsys battery unplug; dumpsys deviceidle enable; dumpsys deviceidle force-idle")
        entry = rang(1, 420)[0]
        settle([entry], way="exact", outcome="shown")
        assert seconds(entry) < 60, entry
        shell("dumpsys deviceidle unforce; dumpsys battery reset")
        wake()
        shell("cmd statusbar expand-notifications")
        said, tapped = take(), clock()
        shell("cmd statusbar collapse")
        until("the server has the dose", lambda: account.taken(medication), 90)
        answered(account, medication, at, tapped)
        return f"{seconds(entry):.0f} s after its time, {said}"

    @case("R2 restarted and without a network it rings as well, and the answer arrives once when the network is back")
    def answer_after_restart():
        account, medication, at = signed_in(9)
        before = alarms()
        restart_phone()
        until("after the restart", lambda: alarms() == before, 120)
        shell("cmd connectivity airplane-mode enable; input keyevent KEYCODE_SLEEP")
        entry = rang(1, 600)[0]
        assert seconds(entry) < 60, entry
        shell(f"am kill {APP}")
        wake()
        shell("cmd statusbar expand-notifications")
        said, tapped = take(), clock()
        until("the dose counts as taken on the phone", lambda: '"awaitsUpload":true' in shell(f"cat {FILES}/resolved-doses.json"), 20)
        shell("cmd statusbar collapse")
        time.sleep(60)
        assert not account.taken(medication), "nothing can have arrived"
        shell("cmd connectivity airplane-mode disable")
        until("the server has the dose", lambda: account.taken(medication), 180)
        answered(account, medication, at, tapped)
        # Opened again, the page does not offer the dose once more.
        shell(f"am start -W -n {APP}/dev.healthlog.android.app.MainActivity")
        drive.wait("house")
        answered(account, medication, at, tapped)
        return f"{seconds(entry):.0f} s after its time, {said}"


print("\n".join(f"{state:8} {name}: {said}" for name, state, said in results))
(OUT / "results.md").write_text("| | |\n|---|---|\n" + "".join(f"| {name} | {state} {said} |\n" for name, state, said in results))
sys.exit(any(state == "FAILED" for _, state, _ in results))
