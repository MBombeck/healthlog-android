#!/bin/bash
# The released app at rest and at its start, on a running emulator.
#
#   tools/emulator/measure.sh <application id> <folder for pictures and results>
#
# Fails when a start takes longer than the limit, when the app draws while
# nothing moves, or when the system calls it unresponsive.
set -uo pipefail
app=$1 out=$2 activity="$1/dev.healthlog.android.app.MainActivity"
here="$(cd "$(dirname "$0")" && pwd)"
START_LIMIT=${START_LIMIT:-2500}
failed=0
say() { echo "$*" | tee -a "$out/measured.txt"; }
fail() { say "FAILED: $*"; failed=1; }
frames() { adb shell dumpsys gfxinfo "$app" | tr -d '\r' | sed -n 's/^Total frames rendered: //p' | head -1; }

# Seconds in which nothing may be drawn. The first moment belongs to what still loads.
rest() { # <name of the page>
    sleep 20
    adb exec-out screencap -p > "$out/release-$1.png"
    adb shell dumpsys gfxinfo "$app" reset > /dev/null
    sleep 5
    drawn=$(frames)
    say "at rest on $1: ${drawn:-?} frames in 5 s"
    [ "${drawn:-1}" = 0 ] || fail "$1 is drawn again while nothing moves"
}

python3 "$here/drive.py" tap pills || failed=1
rest medications
python3 "$here/drive.py" tap sparkles insights.tabStrip.pill.bloodPressure || failed=1
rest blood-pressure
adb shell input swipe 540 1600 540 900 400
sleep 3
adb exec-out screencap -p > "$out/release-blood-pressure-scrolled.png"
# A page of the strip, not one on top of it: Back would leave the app here.
python3 "$here/drive.py" tap ellipsis || failed=1
rest more

# What the overview of the running apps shows of an app somebody has left.
adb shell input keyevent KEYCODE_HOME
sleep 3
adb shell input keyevent KEYCODE_APP_SWITCH
sleep 5
adb exec-out screencap -p > "$out/release-recents.png"
adb shell input keyevent KEYCODE_HOME

times=()
for _ in 1 2 3 4 5; do
    adb shell am force-stop "$app"
    sleep 3
    times+=("$(adb shell am start -W -n "$activity" | tr -d '\r' | sed -n 's/^TotalTime: //p')")
    sleep 8
done
median=$(printf '%s\n' "${times[@]}" | sort -n | sed -n 3p)
say "cold starts of the signed-in app: ${times[*]} ms, median $median ms, limit $START_LIMIT ms"
[ "${median:-99999}" -le "$START_LIMIT" ] || fail "the start takes too long"
adb exec-out screencap -p > "$out/release-start.png"

if adb logcat -d -b all | grep -q "ANR in $app"; then fail "the system called the app unresponsive"; fi
exit $failed
