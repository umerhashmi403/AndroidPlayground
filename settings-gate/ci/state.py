#!/usr/bin/env python3
"""Reads values out of Settings Gate's saved state (its gate.xml, read as root).
usage: state.py <gate.xml> <key>...   prints each key's value (lines kept), nothing if it's missing
exit 1 if the file isn't readable as saved state."""
import sys
import xml.etree.ElementTree as ET

try:
    root = ET.parse(sys.argv[1]).getroot()
except (ET.ParseError, OSError) as e:
    print("unreadable state:", e, file=sys.stderr)
    sys.exit(1)
values = {n.get("name"): (n.text if n.tag == "string" else n.get("value")) or "" for n in root}
for key in sys.argv[2:]:
    if key in values:
        print(values[key])
