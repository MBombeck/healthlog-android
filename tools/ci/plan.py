#!/usr/bin/env python3
"""Decides what a run of CI has to build and test.

    plan.py WHAT [--base REF]    prints key=value lines for $GITHUB_OUTPUT

compile       only compiles, with the tests, what a branch changed and what can feel it
touched       tests that as well: the modules a branch touches, the ones that depend on them, and the app.
              Captures are drawn in two of the four variants
everything    every module, all four variants, every control touched. This is what main runs, and a branch
              once before it is merged
"""

import argparse
import collections
import json
import pathlib
import re
import subprocess

ROOT = pathlib.Path(__file__).resolve().parent.parent.parent
QUICK = "germanLight,englishDark"
# Seconds of test on one processor, from the reports of December 2026. A module without a line counts as 60.
SECONDS = {":designsystem": 235, ":feature:medications": 225, ":feature:charts": 120, ":app": 140, ":feature:signin": 60, ":data": 50, ":testing": 50, ":feature:settings": 45, ":platform": 15, ":core": 10}
# Two of the four variants are a little more than half of the work.
QUICK_SHARE = 0.6
# Longer than this, and two machines share the work: nobody waits longer than twelve minutes. One is cheaper, it compiles once.
ONE_MACHINE = 600
# Reaches every module: how things are built, and the values their tests compare with.
EVERYTHING = re.compile(r"(build\.gradle\.kts|settings\.gradle\.kts|gradle\.properties|gradlew|gradle/.*|port/vectors/values/.*|tools/vectors/values/.*|testing/hermetic/.*|\.github/workflows/ci\.yml|tools/ci/.*)$")
# Read by the checks after the tests. Without a change to a module every test comes from the cache of main.
JUDGES = re.compile(r"port/(accepted/|reference/|probes\.tsv|\w+\.py$)")
# Lists that only get longer: a new symbol or text is felt where it is used, and that module has changed too.
LISTS = re.compile(r"designsystem/src/main/res/(raw/hl_symbols\.txt|values[^/]*/strings\w*\.xml)$")


def modules(root=ROOT):
    """{":feature:charts": "feature/charts"}"""
    names = re.findall(r'include\("([^"]+)"\)', (root / "settings.gradle.kts").read_text())
    return {name: name[1:].replace(":", "/") for name in names}


def dependents(root=ROOT):
    """{module: {modules that use it}}, for what ships and for tests."""
    ships, tests = collections.defaultdict(set), collections.defaultdict(set)
    for name, folder in modules(root).items():
        for kind, other in re.findall(r'(\w+)\(project\("([^"]+)"\)\)', (root / folder / "build.gradle.kts").read_text()):
            (tests if kind.lower().startswith(("test", "androidtest")) else ships)[other].add(name)
    return ships, tests


def affected(changed, root=ROOT):
    """The modules whose tests can answer differently now."""
    folders, (ships, tests), found = modules(root), dependents(root), set()
    if any(EVERYTHING.match(path) for path in changed):
        return set(folders)
    felt = []
    for path in changed:
        owner = next((name for name, folder in sorted(folders.items(), key=lambda pair: -len(pair[1])) if path.startswith(folder + "/")), None)
        if owner is None:
            continue
        found.add(owner)
        if not re.search(r"/src/(test|androidTest)/", path) and not LISTS.match(path) and not path.endswith(".md"):
            felt.append(owner)
    seen = set()
    while felt:
        name = felt.pop()
        if name in seen:
            continue
        seen.add(name)
        found |= {name} | tests[name]
        felt += ships[name]
    # Whatever changed, the app has to go together.
    return found | ({":app"} if found and ":app" in folders else set())


def task(module, compile_only=False):
    if compile_only:
        return ":core:compileTestKotlin" if module == ":core" else f"{module}:compileDebugUnitTestKotlin"
    return ":core:test" if module == ":core" else f"{module}:testDebugUnitTest"


def parts(names, one_machine=False):
    """One part, or two of about the same length."""
    ordered = sorted(names, key=lambda name: (-SECONDS.get(name, 60), name))
    if one_machine or QUICK_SHARE * sum(SECONDS.get(name, 60) for name in names) <= ONE_MACHINE:
        return [{"part": "all", "tasks": " ".join(map(task, sorted(names)))}] if names else []
    halves = [[], []]
    for name in ordered:
        min(halves, key=lambda half: sum(SECONDS.get(n, 60) for n in half)).append(name)
    return [{"part": f"half-{n}", "tasks": " ".join(map(task, sorted(half)))} for n, half in enumerate(halves, 1)]


def plan(changed, what, root=ROOT):
    full = what == "everything"
    names = affected(changed, root) if not full else set(modules(root))
    if what == "touched" and not names and any(JUDGES.match(path) for path in changed):
        # The same questions as on main, so the same answers from its cache.
        full, names = True, set(modules(root))
    if what == "compile":
        split = [{"part": "compile", "tasks": " ".join(task(name, compile_only=True) for name in sorted(names))}] if names else []
    else:
        split = parts(names, one_machine=full)
    # Main fills the cache every branch reads, and one machine fills one cache.
    return {
        "build": "true" if names else "false",
        "matrix": json.dumps({"include": split}),
        "tests": "false" if what == "compile" else "true",
        "variants": "" if full else QUICK,
        "probes": "true" if full else "false",
        "full": "true" if full else "false",
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("what", choices=["compile", "touched", "everything"])
    parser.add_argument("--base")
    options = parser.parse_args()
    changed = []
    if options.base:
        changed = subprocess.run(["git", "-C", str(ROOT), "diff", "--name-only", options.base], check=True, capture_output=True, text=True).stdout.split("\n")
    for key, value in plan([path for path in changed if path], options.what if options.base else "everything").items():
        print(f"{key}={value}")


if __name__ == "__main__":
    main()
