#!/usr/bin/env python3
"""Numbers of a CI run as Markdown: tests, captures, state of the port."""

import collections
import pathlib
import xml.etree.ElementTree as xml

import portmap

ROOT = pathlib.Path(__file__).resolve().parent.parent

print("| Module | Tests | Failed | Skipped |\n|---|---:|---:|---:|")
modules = collections.defaultdict(collections.Counter)
for report in ROOT.glob("**/build/test-results/*/*.xml"):
    suite, module = xml.parse(report).getroot(), str(report.relative_to(ROOT)).split("/build/")[0]
    modules[module].update(
        tests=int(suite.get("tests")), skipped=int(suite.get("skipped")),
        failed=int(suite.get("failures")) + int(suite.get("errors")),
    )
for module, count in sorted(modules.items()):
    print(f"| {module} | {count['tests']} | {count['failed']} | {count['skipped']} |")
print(f"\nCaptures: {len(list(ROOT.glob('**/build/outputs/captures/**/*.png')))}")
reference, states = portmap.read_reference(), collections.Counter(row["status"] for row in portmap.read_rows().values())
print(f"\nPort of iOS {reference['version']}: " + ", ".join(f"{states[s]} {s}" for s in portmap.STATUSES))
