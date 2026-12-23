"""Reading Swift and Kotlin sources without their comments."""

import hashlib
import re

CHAR = re.compile(r"'(?:\\u[0-9A-Fa-f]{4}|\\.|[^\\'\n])'")


def _string_end(source, start, hashes, interpolation):
    """Index just after the string literal that opens at `start`."""
    quotes = '"""' if source.startswith('"""', start) else '"'
    close = quotes + "#" * hashes
    i = start + len(quotes)
    while i < len(source):
        if source.startswith(close, i):
            return i + len(close)
        if source.startswith(interpolation, i):
            opening, closing = interpolation[-1], ")" if interpolation[-1] == "(" else "}"
            depth, i = 1, i + len(interpolation)
            while i < len(source) and depth:
                if source[i] == '"':
                    i = _string_end(source, i, 0, interpolation)
                    continue
                depth += (source[i] == opening) - (source[i] == closing)
                i += 1
            continue
        if source[i] == "\\" and not hashes:
            i += 2
            continue
        if source[i] == "\n" and quotes == '"':
            return i
        i += 1
    return i


def pieces(source, kotlin=False):
    """Yields (is_string, text) for everything that is not a comment."""
    out, i, n = [], 0, len(source)
    while i < n:
        if source.startswith("//", i):
            end = source.find("\n", i)
            i = n if end < 0 else end
        elif source.startswith("/*", i):
            depth, i = 1, i + 2
            while i < n and depth:
                if source.startswith("/*", i):
                    depth, i = depth + 1, i + 2
                elif source.startswith("*/", i):
                    depth, i = depth - 1, i + 2
                else:
                    if source[i] == "\n":
                        out.append("\n")
                    i += 1
            out.append(" ")
        elif kotlin and (match := CHAR.match(source, i)):
            out.append(match[0])
            i = match.end()
        elif source[i] == '"' or (not kotlin and re.match(r'#+"', source[i : i + 8])):
            hashes = 0
            while source[i + hashes] == "#":
                hashes += 1
            end = _string_end(source, i + hashes, hashes, "${" if kotlin else "\\" + "#" * hashes + "(")
            yield False, "".join(out)
            yield True, source[i:end]
            out, i = [], end
        else:
            out.append(source[i])
            i += 1
    yield False, "".join(out)


def strip(source, kotlin=False):
    """The source without comments; string literals and line breaks stay."""
    return "".join(text for _, text in pieces(source, kotlin))


def code_lines(source, kotlin=False):
    return sum(1 for line in strip(source, kotlin).split("\n") if line.strip())


def checksum(source):
    """Changes when code or a text changes, not when a comment or the layout does."""
    normal = []
    for string, text in pieces(source):
        if not string:
            text = re.sub(r"(?<!\w) | (?!\w)", "", re.sub(r"\s+", " ", text))
        normal.append(text)
    return hashlib.sha256("".join(normal).encode()).hexdigest()[:16]


DECLARATION = re.compile(
    r"^(?:@\w+(?:\([^)]*\))?\s+)*(?:[a-z]\w*(?:\(\w+\))?\s+)*?"
    r"(?:(?P<type>struct|class|enum|actor|protocol|typealias)|func|let|var|(?P<case>case))\s+(?P<rest>.+)$"
)
# Swift plumbing without a counterpart of the same name in Kotlin.
IMPLICIT = {"body", "CodingKeys", "hash", "encode", "makeBody", "previews", "defaultValue", "reduce", "sizeThatFits", "placeSubviews"}


def declared_names(source):
    """Names a Swift file declares: types, members, enum cases. No locals, no parameters, nothing private to the file."""
    names, scopes, hidden, statement = [], [], [], ""

    def is_private(text):
        return bool({"private", "fileprivate"} & set(text.split()))

    def note(text):
        match = DECLARATION.match(text.strip())
        if any(hidden) or not match or is_private(text.strip()[: match.start("rest")]):
            return
        rest = match["rest"]
        if match["case"]:
            for part in re.split(r",(?![^(]*\))", rest):
                if found := re.match(r"\s*`?(\w+)`?", part):
                    names.append(found[1])
        elif found := re.match(r"`?(\w+)`?", rest):
            names.append(found[1])

    for char in strip_strings(source):
        in_type = all(scopes)
        if char == "{":
            head = statement.strip()
            is_type = bool(re.search(r"(?:^|\s)(?:struct|class|enum|actor|protocol|extension)\s", head)) and "func " not in head
            if in_type:
                note(head)
            scopes.append(is_type)
            hidden.append(is_type and is_private(head))
            statement = ""
        elif char == "}":
            if in_type:
                note(statement)
            if scopes:
                scopes.pop()
                hidden.pop()
            statement = ""
        elif char == "\n":
            if in_type and statement.count("(") <= statement.count(")"):
                note(statement)
                statement = ""
            else:
                statement += " "
        else:
            statement += char
    if not scopes:
        note(statement)
    return sorted({name for name in names if name not in IMPLICIT})


def strip_strings(source):
    return "".join('""' if string else text for string, text in pieces(source))
