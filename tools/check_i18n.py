"""Check complete Android text catalogs and formatter arguments for enabled locales.

Validate strings, string arrays, and plurals. Android lint handles CLDR-specific
plural rules. Resource overlays and languages outside supported-locales.txt are
outside this check.
"""

import argparse
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET


# The app uses language, optional script, and optional region in canonical BCP 47 case.
TAG = re.compile(r"[a-z]{2,3}(?:-[A-Z][a-z]{3})?(?:-(?:[A-Z]{2}|[0-9]{3}))?")
QUANTITIES = {"zero", "one", "two", "few", "many", "other"}
REQUIRE_ONE = {"en", "de"}


def locales(app, res):
    lines = (app / "supported-locales.txt").read_text(encoding="utf-8").splitlines()
    tags = [line.strip() for line in lines if line.strip()]
    for tag in tags:
        if not TAG.fullmatch(tag):
            raise ValueError(f"supported-locales.txt: invalid language tag {tag!r}")
        if tags.count(tag) > 1:
            raise ValueError(f"supported-locales.txt: duplicate language tag {tag}")
    props = (res / "resources.properties").read_text(encoding="utf-8")
    defaults = re.findall(r"^[ \t]*unqualifiedResLocale[ \t]*=[ \t]*(\S+)[ \t]*$", props, re.M)
    if len(defaults) != 1 or not TAG.fullmatch(defaults[0]):
        raise ValueError("resources.properties: expected one valid unqualifiedResLocale")
    if defaults[0] not in tags:
        raise ValueError(f"supported-locales.txt: missing unqualifiedResLocale {defaults[0]}")
    return defaults[0], tags


def directories(tag, default):
    if tag == default:
        return ["values"]
    # Only complete catalogs count. Night mode and version overrides are not translations.
    names = ["values-b+" + tag.replace("-", "+")]
    language, _, region = tag.partition("-")
    if not region or len(region) == 2:
        names.insert(0, f"values-{language}" + (f"-r{region}" if region else ""))
    return names


# Java Formatter: argument index, flags, width, precision and conversion. A literal %
# is common in plain text. With arguments the caller invokes Formatter, so it needs %%.
FORMAT = re.compile(
    r"%%|%n|%(?!\s)(?:(\d+)\$)?([-#+ 0,(<]*)\d*(?:\.\d+)?"
    r"([bBhHsScCdoxXeEfgGaA]|[tT][HIklMSLNpzZsQBbhAaCYyjmdeRTrDFc])|%"
)


def placeholders(text):
    args = []
    bare = implicit = False
    for match in FORMAT.finditer(text):
        if match[0] in ("%%", "%n"):
            continue
        if match[0] == "%":
            if re.match(r"(?:\d+\$|<)", text[match.end():]):
                raise ValueError("invalid indexed placeholder")
            bare = True
            continue
        index, flags, conversion = match.groups()
        if "<" in flags:
            if not args or index:
                raise ValueError("invalid relative placeholder")
            index = args[-1][0]
        elif not index:
            implicit = True
            index = 1
        index = int(index)
        if index < 1:
            raise ValueError("placeholder indices start at 1")
        # A translated date may use a different calendar component of the same argument.
        args.append((index, conversion[0].lower()))
    if implicit and len(args) > 1:
        raise ValueError("use indexed placeholders for multiple arguments")
    if args and bare:
        raise ValueError("escape literal % as %% next to placeholders")
    return tuple(f"%{index}${kind}" for index, kind in sorted(args))


def forms(element, kind, tag):
    """Return argument signatures by array position or plural category."""
    result = {}
    items = [element] if kind == "string" else element.findall("item")
    for i, item in enumerate(items):
        slot = "" if kind == "string" else f"[{i}]"
        if kind == "plurals":
            slot = item.get("quantity")
            if slot not in QUANTITIES:
                raise ValueError(f"invalid plural quantity {slot!r}")
            if slot in result:
                raise ValueError(f"duplicate plural quantity {slot}")
        text = "".join(item.itertext())
        if not text.strip() or text.strip() == '""':
            raise ValueError(f"empty translation {slot}".rstrip())
        formatted = item.get("formatted", element.get("formatted")) != "false"
        result[slot] = placeholders(text) if formatted else ()
    if kind == "plurals":
        # Leave full locale-specific CLDR coverage to Android lint.
        required = {"one", "other"} if tag.split("-")[0] in REQUIRE_ONE else {"other"}
        if missing := required - result.keys():
            raise ValueError(f"missing plural quantities {', '.join(sorted(missing))}")
    return result


def catalog(res, tag, default, ignored, errors):
    names = directories(tag, default)
    files = [path for name in names for path in sorted((res / name).glob("*.xml"))]
    if not files:
        errors.append(f"{tag}: missing XML resources in {' or '.join(names)}")
        return None
    entries = {}
    seen = {}
    for path in files:
        origin = f"{tag} {path.relative_to(res)}"
        try:
            root = ET.parse(path).getroot()
        except (ET.ParseError, LookupError, ValueError) as error:
            errors.append(f"{origin}: {error}")
            continue
        if root.tag != "resources":
            errors.append(f"{origin}: missing <resources> root")
            continue
        for node in root:
            kind = node.get("type") if node.tag == "item" else node.tag
            if kind not in {"string", "string-array", "plurals"}:
                continue
            name = node.get("name")
            if not name:
                errors.append(f"{origin}: missing {kind} name")
                continue
            key = f"{kind}/{name}"
            if key in seen:
                errors.append(f"{origin}: duplicate {key}, first in {seen[key]}")
                continue
            seen[key] = origin
            if key in ignored:
                continue
            if node.get("translatable") == "false":
                if tag == default:
                    ignored.add(key)
                continue
            try:
                entries[key] = (origin, forms(node, kind, tag))
            except ValueError as error:
                errors.append(f"{origin}: {key}: {error}")
                entries[key] = (origin, None)
    return entries


def describe(args):
    return " ".join(args) or "no arguments"


def compare(source, target, tag, errors):
    for key in sorted(source.keys() - target.keys()):
        errors.append(f"{tag}: missing {key} from {source[key][0]}")
    for key in sorted(target.keys() - source.keys()):
        errors.append(f"{target[key][0]}: extra {key}")
    for key in sorted(source.keys() & target.keys()):
        _, expected = source[key]
        origin, actual = target[key]
        if expected is None or actual is None:
            continue
        if key.startswith("string-array/") and len(actual) != len(expected):
            errors.append(f"{origin}: {key}: expected {len(expected)} array items, found {len(actual)}")
        for slot, args in actual.items():
            # A new quantity may spell out a count. In some languages "one" includes
            # numbers such as 21, even when the English singular says "once".
            numeric_one = slot == "one" and not expected.get(slot) and tag.split("-")[0] not in REQUIRE_ONE
            if key.startswith("plurals/") and (slot not in expected or numeric_one):
                choices = sorted(set(expected.values()))
            elif slot in expected:
                choices = [expected[slot]]
            else:
                continue
            if args not in choices:
                label = f"{key} {slot}".rstrip()
                allowed = " or ".join(map(describe, choices))
                errors.append(f"{origin}: {label}: placeholder mismatch, expected {allowed}, found {describe(args)}")


def verify(root):
    app = root / "app"
    res = app / "src/main/res"
    default, tags = locales(app, res)
    errors = []
    ignored = set()
    source = catalog(res, default, default, ignored, errors)
    if source is not None:
        if not source:
            errors.append(f"{default}: no translatable resources in the default catalog")
        for tag in tags:
            if tag != default:
                target = catalog(res, tag, default, ignored, errors)
                if target is not None:
                    compare(source, target, tag, errors)
    if errors:
        raise ValueError("\n".join(errors))
    print(f"Checked {len(source)} translatable resources for {', '.join(tags)}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[1])
    try:
        verify(parser.parse_args().root)
    except (OSError, ValueError) as error:
        sys.exit(str(error))
