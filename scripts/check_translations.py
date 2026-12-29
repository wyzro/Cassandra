#!/usr/bin/env python3
"""Check locale string files against the English source.

Reports duplicate keys, keys missing from the source, format
placeholder conversion mismatches, empty translations, plurals and
string-array shape mismatches, and locale folders that are not
registered in AppLanguage.supported (or vice versa). Missing
translations are allowed; they fall back to English at runtime.
"""

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

PLACEHOLDER = re.compile(r"%(?:\d+\$)?[#0\- +,]*\d*(?:\.\d+)?([a-zA-Z%])")
ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res"
APP_LANGUAGE = (
    ROOT
    / "core/domain/src/main/java/com/wyzro/cassandra/core/util/AppLanguage.kt"
)


def load(path):
    entries = {}
    shapes = {}
    duplicates = []
    for element in ET.parse(path).getroot():
        if element.tag == "string":
            name = element.get("name")
            shape = None
            text = "".join(element.itertext())
        elif element.tag == "plurals":
            name = element.get("name")
            items = list(element.iter("item"))
            shape = ("plurals", frozenset(item.get("quantity") for item in items))
            # Compare placeholders against the "other" form, which every
            # locale must provide; locales whose grammar has fewer
            # quantities (for example Indonesian) omit the rest.
            other = [item for item in items if item.get("quantity") == "other"]
            text = " ".join(
                "".join(item.itertext()) for item in (other or items)
            )
        elif element.tag == "string-array":
            name = element.get("name")
            items = list(element.iter("item"))
            shape = ("string-array", len(items))
            text = " ".join("".join(item.itertext()) for item in items)
        else:
            continue
        if name in entries:
            duplicates.append(name)
        entries[name] = text
        shapes[name] = shape
    return entries, shapes, duplicates


def shape_matches(shape, source_shape):
    if shape == source_shape:
        return True
    # A translation may carry fewer plural quantities than English when
    # its grammar does not use them, but "other" is always required and
    # no quantity may appear that English does not define.
    if (
        isinstance(shape, tuple)
        and isinstance(source_shape, tuple)
        and shape[0] == source_shape[0] == "plurals"
    ):
        return "other" in shape[1] and shape[1] <= source_shape[1]
    return False


def placeholders(text):
    return sorted(
        match.group(1) for match in PLACEHOLDER.finditer(text)
        if match.group(1) != "%"
    )


def supported_languages():
    match = re.search(
        r"val supported[^=]*=\s*listOf\(([^)]*)\)",
        APP_LANGUAGE.read_text(encoding="utf-8"),
    )
    if not match:
        return set()
    return set(re.findall(r'"([^"]+)"', match.group(1)))


def main():
    source, source_shapes, duplicates = load(RES / "values/strings.xml")
    problems = [f"values: duplicate key {name}" for name in duplicates]
    folders = sorted(f for f in RES.glob("values-*") if f.is_dir())

    expected = supported_languages() - {"system", "en"}
    actual = {folder.name.removeprefix("values-") for folder in folders}
    for locale in sorted(expected - actual):
        problems.append(f"values-{locale}: registered in AppLanguage but folder missing")
    for locale in sorted(actual - expected):
        problems.append(f"values-{locale}: folder not registered in AppLanguage.supported")

    for folder in folders:
        path = folder / "strings.xml"
        if not path.exists():
            problems.append(f"{folder.name}: missing strings.xml")
            continue
        entries, shapes, duplicates = load(path)
        problems += [f"{folder.name}: duplicate key {name}" for name in duplicates]
        identical = 0
        for name, text in sorted(entries.items()):
            if name not in source:
                problems.append(f"{folder.name}: unknown key {name}")
            elif not text.strip() and source[name].strip():
                problems.append(f"{folder.name}: empty translation in {name}")
            elif not shape_matches(shapes.get(name), source_shapes.get(name)):
                problems.append(f"{folder.name}: shape mismatch in {name}")
            elif placeholders(text) != placeholders(source[name]):
                problems.append(
                    f"{folder.name}: placeholder mismatch in {name}: "
                    f"{placeholders(source[name])} != {placeholders(text)}"
                )
            elif text == source[name] and name in source_shapes:
                identical += 1
        missing = len(source) - len(entries.keys() & source.keys())
        print(
            f"{folder.name}: {len(entries)} strings, {missing} falling back "
            f"to English, {identical} identical to English"
        )
    if problems:
        print("\n".join(problems))
        return 1
    print("Translations OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
