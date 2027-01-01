#!/usr/bin/env python3
"""core-sync is a copy of the engine of HealthLog Sync. Holds the copy against its source.

    sync_copy.py check DIR    what CI runs: every difference stands in port/sync-differences.tsv with its reason,
                              and every line there is a difference that exists
    sync_copy.py note PATH REASON DIR
                              writes the line of one file, after it was looked at
    sync_copy.py newer DIR    names what the source has changed since. Fails nothing: the newer commit is taken over
                              on its own, and port/sync-ref moves with it

DIR is a checkout of that repository, for `check` and `note` at the commit in
port/sync-ref. A difference counts with the checksums of both files, so a
change on either side asks for its reason again. A test that only one of the
two has is its own matter.
"""

import hashlib
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
COPY = ROOT / "core-sync/src"
LIST = ROOT / "port/sync-differences.tsv"
HEAD = "file\there\tthere\treason\n"


def checksums(sources):
    """Every Kotlin file below main and test, by its path."""
    return {
        str(file.relative_to(sources)): hashlib.sha256(file.read_bytes()).hexdigest()[:16]
        for part in ("main", "test") for file in sorted((sources / part).rglob("*.kt"))
    }


def differences(here, there):
    """Path to both checksums, "-" for a file that is not there."""
    return {
        path: (here.get(path, "-"), there.get(path, "-"))
        for path in sorted(here | there)
        if here.get(path) != there.get(path) and not (path.startswith("test/") and (path not in here or path not in there))
    }


def read(text):
    lines = [line.split("\t") for line in text.splitlines()[1:] if line]
    return {path: (here, there, reason) for path, here, there, reason in lines}


def problems(found, noted):
    for path, pair in found.items():
        if path not in noted:
            yield f"{path}: differs from HealthLog Sync and no line says why"
        elif noted[path][:2] != pair:
            yield f"{path}: has changed since its reason was written"
        elif not noted[path][2].strip():
            yield f"{path}: has no reason"
    for path in noted.keys() - found.keys():
        yield f"{path}: is the same in both, take its line out"


def source(folder):
    sources = pathlib.Path(folder) / "app/src"
    if not (sources / "main").is_dir():
        sys.exit(f"{sources} has no source to compare with")
    return checksums(sources)


def main(arguments):
    match arguments:
        case ["check", folder]:
            wrong = sorted(problems(differences(checksums(COPY), source(folder)), read(LIST.read_text())))
            print("\n".join(wrong) or f"core-sync differs from its source in {len(read(LIST.read_text()))} files, each with its reason")
            return bool(wrong)
        case ["note", path, reason, folder] if reason.strip():
            pair = differences(checksums(COPY), source(folder)).get(path)
            if pair is None:
                sys.exit(f"{path} does not differ")
            noted = (read(LIST.read_text()) if LIST.exists() else {}) | {path: (*pair, reason)}
            LIST.write_text(HEAD + "".join("\t".join((name, *noted[name])) + "\n" for name in sorted(noted)))
        case ["newer", folder]:
            there, noted, here = source(folder), read(LIST.read_text()), checksums(COPY)
            for path, (_, theirs) in differences(here, there).items():
                if path not in noted or noted[path][1] != theirs:
                    print(f"::warning::HealthLog Sync has a newer {path} than core-sync")
        case _:
            sys.exit(__doc__)
    return False


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
