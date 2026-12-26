#!/usr/bin/env python3
"""Merge sources artifact checksums from a previous verification metadata
file into a regenerated one.

Gradle only records checksums for artifacts it resolves. CI does not
download sources jars, while Android Studio does, so regeneration would
drop the sources entries and break Studio sync. This keeps them.
"""

import re
import sys


def sources_entries(xml):
    entries = {}
    pattern = re.compile(
        r'<component group="([^"]+)" name="([^"]+)" version="([^"]+)">'
        r"(.*?)</component>",
        re.S,
    )
    for group, name, version, body in pattern.findall(xml):
        for artifact in re.findall(
            r'<artifact name="[^"]*-sources\.jar">.*?</artifact>',
            body,
            re.S,
        ):
            filename = re.search(r'name="([^"]+)"', artifact).group(1)
            entries[(group, name, version, filename)] = artifact
    return entries


def main():
    previous_path, current_path = sys.argv[1], sys.argv[2]
    previous = sources_entries(open(previous_path).read())
    xml = open(current_path).read()
    added = 0
    for (group, name, version, filename), artifact in previous.items():
        if filename in xml:
            continue
        pattern = re.compile(
            r'(<component group="'
            + re.escape(group)
            + r'" name="'
            + re.escape(name)
            + r'" version="'
            + re.escape(version)
            + r'">.*?)(\s*</component>)',
            re.S,
        )
        match = pattern.search(xml)
        if not match:
            continue
        block = "\n         " + artifact.replace("\n", "\n         ")
        xml = xml[: match.end(1)] + block + xml[match.end(1) :]
        added += 1
    open(current_path, "w").write(xml)
    print(f"preserved {added} sources entries")


if __name__ == "__main__":
    main()
