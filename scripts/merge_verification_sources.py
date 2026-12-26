#!/usr/bin/env python3
"""Merge artifact checksums from a previous verification metadata file
into a regenerated one.

Gradle only records checksums for artifacts it resolves. CI runs on
Linux and does not download sources or javadoc jars, while Android
Studio on any platform does, so regeneration would drop those entries
(and platform variants such as the Windows aapt2 jar) and break Studio
sync. This preserves every previous artifact entry whose component is
still present in the regenerated file.
"""

import re
import sys


def artifact_entries(xml):
    entries = {}
    pattern = re.compile(
        r'<component group="([^"]+)" name="([^"]+)" version="([^"]+)">'
        r"(.*?)</component>",
        re.S,
    )
    for group, name, version, body in pattern.findall(xml):
        for artifact in re.findall(
            r'<artifact name="[^"]+">.*?</artifact>',
            body,
            re.S,
        ):
            filename = re.search(r'name="([^"]+)"', artifact).group(1)
            entries[(group, name, version, filename)] = artifact
    return entries


def main():
    previous_path, current_path = sys.argv[1], sys.argv[2]
    previous = artifact_entries(open(previous_path).read())
    xml = open(current_path).read()
    added = 0
    for (group, name, version, filename), artifact in previous.items():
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
        if not match or f'<artifact name="{filename}">' in match.group(1):
            continue
        block = "\n         " + artifact.replace("\n", "\n         ")
        xml = xml[: match.end(1)] + block + xml[match.end(1) :]
        added += 1
    open(current_path, "w").write(xml)
    print(f"preserved {added} artifact entries")


if __name__ == "__main__":
    main()
