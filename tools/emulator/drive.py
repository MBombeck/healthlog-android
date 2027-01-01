#!/usr/bin/env python3
"""Works the released app on an emulator from outside, by the identifiers of its controls.

    drive.py sign-in ADDRESS EMAIL PASSWORD
    drive.py tap IDENTIFIER...
    drive.py wait IDENTIFIER

The released build is shrunk and takes no test code, so this reads the screen
as a screen reader does (uiautomator) and taps where a finger would.
"""

import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ElementTree


OWN_PAGES = ("onboarding.healthKit.skip", "onboarding.notifications.skip")


def adb(*command):
    return subprocess.run(["adb", *command], capture_output=True, text=True).stdout


def screen():
    adb("shell", "uiautomator", "dump", "/sdcard/screen.xml")
    text = adb("exec-out", "cat", "/sdcard/screen.xml")
    try:
        return list(ElementTree.fromstring(text).iter("node"))
    except ElementTree.ParseError:
        return []


def find(identifier, nodes=None):
    return next((n for n in nodes or screen() if n.get("resource-id", "").endswith(identifier)), None)


def wait(*identifiers, seconds=90):
    """The first of the identifiers that shows up."""
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        nodes = screen()
        for identifier in identifiers:
            if (node := find(identifier, nodes)) is not None:
                return node
        time.sleep(1)
    seen = [n.get("resource-id") or n.get("text") for n in screen()]
    sys.exit(f"{' or '.join(identifiers)} never came; on the screen: {[s for s in seen if s]}")


def tap(node):
    left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
    adb("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))
    time.sleep(1.5)


def fields():
    """While the keyboard comes up the page can be read as empty once, so an empty answer is asked again."""
    for _ in range(10):
        if found := [n for n in screen() if n.get("class") == "android.widget.EditText"]: return found
        time.sleep(1)
    return []


def type_into(find_field, text):
    """Types letter by letter, as a keyboard does, and reads it back: a slow emulator has lost some once."""
    for attempt in (1, 2, 3):
        tap(find_field())
        adb("shell", "input", "text", text.replace(" ", "%s"))
        for _ in range(8):
            time.sleep(1)
            # A password shows as dots, so its length has to do.
            shown = find_field().get("text", "")
            if shown == text or (len(shown) == len(text) and set(shown) == {"\u2022"}):
                return
        print(f"typed {len(text)} letters, {len(shown)} arrived (attempt {attempt})")
        adb("shell", "input", "keyevent", "KEYCODE_MOVE_END")
        adb("shell", "input", "keyevent", *["KEYCODE_DEL"] * (len(shown) + 1))
    sys.exit("letters are lost on the way into a field")


def hide_keyboard():
    """Back closes a keyboard, but without one it would leave the page."""
    if "mInputShown=true" in adb("shell", "dumpsys", "input_method"):
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        time.sleep(1.5)


def sign_in(address, email, password):
    tap(wait("onboarding.welcome.cta"))
    wait("onboarding.serverCustom")
    type_into(lambda: fields()[0], address)
    # It may stand over the button.
    hide_keyboard()
    tap(wait("onboarding.serverURLContinue"))
    tap(wait("onboarding.trustboundary.confirm"))
    if wait("onboarding.webLoginFallback", "onboarding.passwordLoginCTA").get("resource-id", "").endswith("webLoginFallback"):
        tap(find("onboarding.webLoginFallback"))
        hide_keyboard()
    wait("onboarding.passwordLoginCTA")
    for index, text in enumerate((email, password)):
        type_into(lambda: fields()[index], text)
        hide_keyboard()
    tap(wait("onboarding.passwordLoginCTA"))
    # The account is set up, this phone may still owe its own pages. Which ones depends on what the server offers.
    while not (page := wait("house", *OWN_PAGES)).get("resource-id", "").endswith("house"):
        tap(page)


if __name__ == "__main__":
    command, *arguments = sys.argv[1:]
    if command == "sign-in":
        sign_in(*arguments)
    elif command == "tap":
        for name in arguments:
            tap(wait(name))
    elif command == "wait":
        wait(*arguments)
    else:
        sys.exit(__doc__)
