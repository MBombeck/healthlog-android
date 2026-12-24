"""Reading Swift and Kotlin sources without their comments."""

import collections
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


def without_blocks(text, heads):
    """The source without every `{ … }` whose head matches."""
    while match := re.search(rf"(?:{heads})\{{", text):
        depth, at = 1, match.end()
        while at < len(text) and depth:
            depth += (text[at] == "{") - (text[at] == "}")
            at += 1
        text = text[: match.start()] + text[at:]
    return text


def shipped(swift, omitted=()):
    """Swift without comments, previews, what only a debug build contains, and the bodies of declarations that were left out by name.

    `omitted` holds what "// omitted:" names. A name on an "// inlined:" line keeps its body here: its facts have to be found elsewhere.
    """
    out, skipping = [], 0
    for line in strip(swift).split("\n"):
        word = line.strip()
        if skipping:
            skipping += word.startswith("#if") - word.startswith("#endif")
        elif re.match(r"#if DEBUG\b", word):
            skipping = 1
        else:
            out.append(line)
    text = without_blocks("\n".join(out), r"#Preview\b[^{]*|\bstruct \w+Preview\b[^{]*")
    names = "|".join(re.escape(name) for name in omitted if re.fullmatch(r"\w+", name))
    if names:
        text = without_blocks(text, rf"\bfunc (?:{names})\b[^{{}}]*|\b(?:var|struct|class|enum) (?:{names})\b[^{{}}=\n]*")
    return re.sub(r'defaultValue: "[^"\n]*"', "", text)


NUMBER = r"(\d*\.?\d+)"
CURVES = {
    # label: (Swift, Kotlin). A number of Kotlin in milliseconds is divided below.
    "spring": (rf"\.spring\(response: {NUMBER}, dampingFraction: {NUMBER}", rf"swiftUISpring(?:<\w+>)?\((?:response = )?{NUMBER}, (?:dampingFraction = )?{NUMBER}"),
    "snappy": (rf"\.snappy\(duration: {NUMBER}(?:, extraBounce: {NUMBER})?", rf"swiftUISnappy(?:<\w+>)?\((?:duration = )?{NUMBER}(?:, (?:extraBounce = )?{NUMBER})?"),
    "smooth": (rf"\.smooth\(duration: {NUMBER}", rf"swiftUISmooth(?:<\w+>)?\((?:duration = )?{NUMBER}"),
    **{
        name: (rf"\.{name}\(duration: {NUMBER}", rf"tween(?:<\w+>)?\((?:durationMillis = )?(\d+),[^()]*easing = {easing}\b")
        for name, easing in (("easeIn", "EaseIn"), ("easeOut", "EaseOut"), ("easeInOut", "EaseInOut"), ("linear", "LinearEasing"))
    },
}
# What a file does: (label, in Swift, one of these in Kotlin).
DEEDS = [
    ("haptic", r"\.sensoryFeedback\(|FeedbackGenerator\(", r"performHapticFeedback\("),
    ("sheet", r"\.sheet\(", r"\bSheet\("),
    ("fullScreenCover", r"\.fullScreenCover\(", r"HLSheetSize\.Cover"),
    ("alert", r"\.alert\(", r"\bAlert\("),
    ("confirmationDialog", r"\.confirmationDialog\(", r"\b(Alert|HlConfirmDestructive)\("),
    ("popover", r"\.popover\(", r"\b(Popup|Sheet)\("),
    ("menu", r"\bMenu(\(| \{)", r"\bMenu(Picker)?\("),
    ("contextMenu", r"\.contextMenu\s*[({]", r"\bContextMenu\("),
    ("refresh", r"\.(refreshable|hlPullToRefresh|hlRefresh)\b", r"\bHlPullToRefresh\("),
    ("numericText", r"\.numericText\(|\.hlNumericChange\(", r"\bHlNumericChange\("),
    ("symbolEffect", r"\.symbolEffect\(", r"\bsymbolEffect\b"),
    *((name, rf"\b{name}\(", rf"(?i)\b{name}\(") for name in (
        "ErrorBanner", "hlErrorBannerOverlay", "HLAsyncListErrorRow", "HLEmptyNote", "HLEmptyState", "HLErrorState", "HLSkeleton", "HLStateContainer")),
]
# Sizes written into the source. The ones with a name are tokens, port/tokens.py compares those.
SIZE = re.compile(
    r"\b(?:spacing|minHeight|maxHeight|minWidth|maxWidth|height|width|cornerRadius|minLength|lineWidth|size): (\d*\.?\d+)\b"
    r"|\.padding\((?:\.\w+, |\[[^\]]*\], )?(\d*\.?\d+)\)"
)
# Measures and text styles by their name. How often a file uses each says whether a gap, a margin or a style went missing.
MEASURE = re.compile(r"\b((?:HLSpace|HLLayout|HLRadius|HLHitTarget|HLIconSize|HLRowMetrics)\.\w+)\b(?:(?:\.roundToPx\(\)|\.toPx\(\))? \* (\d)(?![\w.]))?")
STYLES = (
    ("role", r"\.hlText\(\s*\.(\w+)", r"\bHLTextRole\.(\w+)"),
    ("font", r"\.font\(\s*(?:Font)?\.(hl(?!Icon)\w+)", r"\bFont\.(hl\w+)"),
)
VIEW_TYPE = re.compile(r"\bstruct (\w+)(?:<[^{]*?>)?\s*:[^{]*?\bView\b")
HL_MODIFIER = re.compile(r"\bfunc (hl[A-Z]\w*)[(<]")
# Blocks and modifiers of iOS that go by another name here, or that a wrapper of :designsystem does for every page.
CALLED_HERE = {
    "hlText": r"\w*[rR]ole\b",
    "hlDeleteConfirmation": r"\b(HlDeleteConfirmation|HlConfirmDestructive|Alert)\b",
    "hlPageActions": r"\bactions = ",
    "hlTabRootBarActions": r"\bactions = ",
    "hlChartAxes": r"\bHLChart\(",
    "hlChartUnit": r"\bHLChart\(",
    "hlChartValueAxis": r"\bHLChart\(",
    "hlFormRowSurface": r"\b(HLForm|HLCard|HLFormRow|Section)\b",
}
PLACED_BY_THE_PAGE = {
    "hlPageMargins", "hlScrollEdgeSoft", "hlVisibilityPriority", "hlRefreshCommand", "hlScreenBackground", "hlReserveErrorBannerSpace",
}
PLACEHOLDER = re.compile(r"%(?:\d+\$)?(?:l{0,2}[dfu]|@)")


def view_names(sources):
    """The names of every view and of every modifier of its own the app has, from the text of all Swift files."""
    names = set()
    for text in map(strip, sources):
        names.update(VIEW_TYPE.findall(text))
        names.update(HL_MODIFIER.findall(text))
    return names


def used_views(swift, views):
    """Blocks and modifiers of `views` a file calls. An extension names the type it belongs to, that is no call."""
    text = re.sub(r"\bextension \w+", "", strip_strings(swift))
    called = re.findall(r"(?<!func )\b([A-Z]\w+)(?=\(|<| \{)", text) + re.findall(r"\.(hl[A-Z]\w*)\b", text)
    return [name for name in dict.fromkeys(called) if name in views and name not in PLACED_BY_THE_PAGE]


def curves(text, side):
    found = {}
    for name, sides in CURVES.items():
        for match in re.finditer(sides[side], text):
            values = [float(value) for value in match.groups() if value]
            if side and "tween" in sides[1]:
                values[0] /= 1000
            if values[0]:
                found[f"{name} {'/'.join(f'{value:g}' for value in values)}"] = True
    return list(found)


def lost_measures(swift, code):
    """"HLSpace.sm 1 of 2": the file sets a small gap in two places and has one here."""
    wanted, present = collections.Counter(), collections.Counter()
    # The least of a Spacer shows only where two texts meet.
    swift = re.sub(r"\bSpacer\(minLength: [\w.]+\)", "", swift)
    for text, found in ((swift, wanted), (code, present)):
        for name, times in MEASURE.findall(text):
            # "HLSpace.sm * 3" is a gap, the least of a Spacer, and a gap. A radius belongs to a shape, and a shape is named once.
            found[name] = 1 if name.startswith("HLRadius") else found[name] + int(times or 1)
    for name, there, here in STYLES:
        wanted.update(f"{name} {style}" for style in re.findall(there, swift))
        present.update(f"{name} {style}" for style in re.findall(here, code))
    return [f"{name} {present[name]} of {count}" for name, count in wanted.items() if present[name] < count]


def template(key):
    """A text with every placeholder and every interpolation as one sign, so both sides compare."""
    text, out = PLACEHOLDER.sub("\0", key), ""
    while (at := text.find("\\(")) >= 0:
        depth, end = 1, at + 2
        while end < len(text) and depth:
            depth += (text[end] == "(") - (text[end] == ")")
            end += 1
        out, text = out + text[:at] + "\0", text[end:]
    return out + text


def catalogue(keys):
    """The texts a literal can stand for. Signs without a word, and single small words, are also other things."""
    return {template(key): key for key in keys if re.search(r"[^\W\d_]{2}", PLACEHOLDER.sub("", key)) and not re.fullmatch(r"[a-z]+", key)}


def lost_facts(swift, kotlin, keys, string_name, omitted=(), views=()):
    """What the Swift file does and says that its Kotlin files do not: identifiers, texts, paths, sizes, curves with their numbers, feedback, sheets, menus, states, and the blocks it is made of.

    `keys` maps the template of every text of the catalogue to the text (`catalogue`), `views` are the names of all blocks (`view_names`).
    Also sees what is private to the file. Feedback, sheets and menus are counted: two of three is a loss.
    """
    swift, code = shipped(swift, omitted), strip(kotlin, kotlin=True)
    words = [text.strip('"') for string, text in pieces(kotlin, kotlin=True) if string]
    said = {template(word) for word in words}
    # "learn.guide.$slug" says every text that begins like it.
    built = [re.compile(".*".join(map(re.escape, parts))) for word in words
             if len(parts := re.split(r"\$\{[^}]*\}|\$\w+", word)) > 1 and max(map(len, parts)) > 5]
    lost = [name for name in curves(swift, 0) if name not in curves(code, 1)]
    for label, there, here in DEEDS:
        wanted, present = len(re.findall(there, swift)), len(re.findall(here, code))
        if present < wanted:
            lost.append(f"{label} {present} of {wanted}" if present else label)
    lost += [name for name in used_views(swift, views) if not re.search(CALLED_HERE.get(name, rf"(?i)\b{name}\b"), code)]
    lost += lost_measures(strip_strings(swift), code)
    numbers = {float(number) for number in re.findall(r"(?<![\w.])(\d*\.?\d+)(?:f|\.dp|\.sp)?\b", code)}
    sizes = dict.fromkeys(float(a or b) for a, b in SIZE.findall(strip_strings(swift)))
    lost += [f"size {size:g}" for size in sizes if size and size not in numbers]
    for literal in dict.fromkeys(text[1:-1] for string, text in pieces(swift) if string and not text.startswith(('"""', "#"))):
        if literal.startswith("/api/"):
            path = literal.split("\\(")[0]
            if not any(path in word for word in words):
                lost.append(path)
        elif key := keys.get(template(literal)):
            if template(literal) not in said and not re.search(rf"\b{string_name(key)}\b", code) and not any(b.fullmatch(key) for b in built):
                lost.append(string_name(key))
    for match in re.finditer(r'accessibilityIdentifier\(\s*"((?:[^"\\]|\\\()*)', swift):
        identifier = match[1].split("\\(")[0]
        if identifier and not any(identifier in word for word in words):
            lost.append(identifier)
    return [fact for fact in dict.fromkeys(lost) if fact not in omitted]
