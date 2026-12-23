#!/usr/bin/env python3
"""Check locale string files against the English source.

Reports duplicate keys, keys missing from the source, and format
placeholder mismatches. Missing translations are allowed; they fall
back to English at runtime.
"""

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

PLACEHOLDER = re.compile(r"%(?:\d+\$)?[a-zA-Z%]")
RES = Path(__file__).resolve().parent.parent / "app/src/main/res"


def load(path):
    entries = {}
    duplicates = []
    for element in ET.parse(path).getroot().iter("string"):
        name = element.get("name")
        if name in entries:
            duplicates.append(name)
        entries[name] = "".join(element.itertext())
    return entries, duplicates


def placeholders(text):
    return sorted(p for p in PLACEHOLDER.findall(text) if p != "%%")


def main():
    source, duplicates = load(RES / "values/strings.xml")
    problems = [f"values: duplicate key {name}" for name in duplicates]
    for folder in sorted(RES.glob("values-*")):
        path = folder / "strings.xml"
        if not path.exists():
            continue
        entries, duplicates = load(path)
        problems += [f"{folder.name}: duplicate key {name}" for name in duplicates]
        for name, text in sorted(entries.items()):
            if name not in source:
                problems.append(f"{folder.name}: unknown key {name}")
            elif placeholders(text) != placeholders(source[name]):
                problems.append(
                    f"{folder.name}: placeholder mismatch in {name}: "
                    f"{placeholders(source[name])} != {placeholders(text)}"
                )
        missing = len(source) - len(entries.keys() & source.keys())
        print(f"{folder.name}: {len(entries)} strings, {missing} falling back to English")
    if problems:
        print("\n".join(problems))
        return 1
    print("Translations OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
