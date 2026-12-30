#!/usr/bin/env python3
"""Writes the list of the licences page from the libraries the app is built with.

    licenses.py             writes feature/settings/src/main/assets/third_party_licenses.json
    licenses.py --check     what CI runs: the list names every library, in its version

A library that a module names and FAMILIES does not know stops the build, so no
one adds a library without its licence. The texts stand in
designsystem/src/main/assets/licenses.
"""

import json
import pathlib
import re
import sys
import tomllib

ROOT = pathlib.Path(__file__).resolve().parent.parent
TARGET = ROOT / "feature/settings/src/main/assets/third_party_licenses.json"
TEXTS = ROOT / "designsystem/src/main/assets/licenses"
APACHE = ("Apache-2.0", "material-symbols-Apache-2.0.txt")
ANDROIDX = "https://android.googlesource.com/platform/frameworks/support"

# Modules of a library, name, key of its version, licence with its text, source.
FAMILIES = [
    (r"androidx\.compose[.:]", "Jetpack Compose", "composeBom", APACHE, ANDROIDX),
    (r"androidx\.activity:", "AndroidX Activity", "activityCompose", APACHE, ANDROIDX),
    (r"androidx\.browser:", "AndroidX Browser", "browser", APACHE, ANDROIDX),
    (r"androidx\.camera:", "AndroidX CameraX", "camera", APACHE, ANDROIDX),
    (r"androidx\.core:", "AndroidX Core", "coreKtx", APACHE, ANDROIDX),
    (r"androidx\.datastore:", "AndroidX DataStore", "datastore", APACHE, ANDROIDX),
    (r"androidx\.glance:", "AndroidX Glance", "glance", APACHE, ANDROIDX),
    (r"androidx\.health\.connect:", "AndroidX Health Connect", "healthConnect", APACHE, ANDROIDX),
    (r"androidx\.lifecycle:", "AndroidX Lifecycle", "lifecycle", APACHE, ANDROIDX),
    (r"androidx\.navigation3:", "AndroidX Navigation 3", "navigation3", APACHE, ANDROIDX),
    (r"androidx\.room:", "AndroidX Room", "room", APACHE, ANDROIDX),
    (r"androidx\.work:", "AndroidX WorkManager", "work", APACHE, ANDROIDX),
    (r"dev\.chrisbanes\.haze:", "Haze", "haze", APACHE, "https://github.com/chrisbanes/haze"),
    (r"org\.jetbrains\.kotlinx:kotlinx-coroutines", "kotlinx.coroutines", "coroutines", APACHE, "https://github.com/Kotlin/kotlinx.coroutines"),
    (r"org\.jetbrains\.kotlinx:kotlinx-serialization", "kotlinx.serialization", "serialization", APACHE, "https://github.com/Kotlin/kotlinx.serialization"),
    (r"com\.squareup\.okhttp3:", "OkHttp", "okhttp", APACHE, "https://github.com/square/okhttp"),
    (r"com\.squareup\.okio:", "Okio", "okio", APACHE, "https://github.com/square/okio"),
    (r"com\.google\.zxing:", "ZXing", "zxing", APACHE, "https://github.com/zxing/zxing"),
]
# What comes with these, and what is drawn: no line of the catalogue names it.
OTHERS = [
    ("Kotlin", "kotlin", APACHE, "https://github.com/JetBrains/kotlin"),
    ("Protocol Buffers", None, ("BSD-3-Clause", "protobuf-BSD-3-Clause.txt"), "https://github.com/protocolbuffers/protobuf"),
    ("Inter", None, ("OFL-1.1", "inter-OFL.txt"), "https://github.com/rsms/inter"),
    ("Google Sans Flex", None, ("OFL-1.1", "google-sans-flex-OFL.txt"), "https://github.com/googlefonts/googlesans-flex"),
    ("Material Symbols", None, APACHE, "https://github.com/google/material-design-icons"),
]


def used(root=ROOT):
    """The aliases a module of the app is built with. `:testing` never reaches a phone."""
    for script in sorted([*root.glob("*/build.gradle.kts"), *root.glob("feature/*/build.gradle.kts")]):
        if script.parent.name != "testing":
            yield from re.findall(r"^\s*(?:implementation|api)\((?:platform\()?libs\.([\w.]+)", script.read_text(), re.M)


def packages(root=ROOT):
    catalogue = tomllib.loads((root / "gradle/libs.versions.toml").read_text())
    versions = catalogue["versions"]
    modules = {alias.replace("-", "."): entry["module"] for alias, entry in catalogue["libraries"].items()}
    found, unknown = {}, set()
    for alias in used(root):
        family = next((family for family in FAMILIES if re.match(family[0], modules[alias])), None)
        if family is None:
            unknown.add(modules[alias])
        else:
            found[family[1]] = family[1:]
    if unknown:
        sys.exit("licenses.py: no licence known for " + ", ".join(sorted(unknown)))
    for name, version, (licence, text), source in sorted([*found.values(), *OTHERS], key=lambda row: row[0].lower()):
        yield {
            "identity": re.sub(r"[^a-z0-9]+", "-", name.lower()),
            "name": name,
            "version": versions[version] if version else "",
            "license": licence,
            "source": source,
            "text": f"licenses/{text}",
        }


def render(root=ROOT):
    rows = list(packages(root))
    missing = {row["text"] for row in rows if not (TEXTS.parent / row["text"]).is_file()}
    if missing:
        sys.exit("licenses.py: no text " + ", ".join(sorted(missing)))
    return json.dumps({"packages": rows}, indent=2, ensure_ascii=False) + "\n"


if __name__ == "__main__":
    fresh = render()
    if "--check" in sys.argv:
        if not TARGET.is_file() or TARGET.read_text() != fresh:
            sys.exit("the list of licences is not the one of the libraries; run port/licenses.py")
        print("every library is on the page of the licences")
    else:
        TARGET.parent.mkdir(parents=True, exist_ok=True)
        TARGET.write_text(fresh)
