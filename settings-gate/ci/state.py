#!/usr/bin/env python3
"""Reads values out of Settings Gate's saved state (its gate.xml, read as root).
usage: state.py <gate.xml> <key>...   prints each key's value (lines kept), nothing if it's missing
       state.py <gate.xml> --settings what a settings file would hold, as sorted lines (see files.py)
exit 1 if the file isn't readable as saved state."""
import sys
import xml.etree.ElementTree as ET

try:
    root = ET.parse(sys.argv[1]).getroot()
except (ET.ParseError, OSError) as e:
    print("unreadable state:", e, file=sys.stderr)
    sys.exit(1)
values = {n.get("name"): (n.text if n.tag == "string" else n.get("value")) or "" for n in root}
if sys.argv[2:] == ["--settings"]:
    out = []
    # Until the paused list is saved once, Settings Gate uses its default (Gate.DEFAULT_GUARDED).
    values.setdefault("packages", "\n".join((
        "com.android.settings", "com.android.settings.intelligence", "com.google.android.settings.intelligence",
        "com.samsung.android.lool", "com.samsung.android.app.routines", "com.google.android.apps.wellbeing",
        "com.samsung.android.forest")))
    for key, word in (("protected", "protected"), ("expected", "expected"), ("packages", "paused"), ("limits", "limit"),
                      ("blocked_sites", "site"), ("media_blocked", "media"), ("picker_apps", "picker")):
        out += [f"{word} {x}" for x in values.get(key, "").split("\n") if x]
    out += [f"off {k}" for k, v in values.items() if k.startswith(("opt:", "restrict:")) and v == "false"]
    if values.get("picker_files") == "true":
        out.append("files on")
    plan = [x for x in values.get("video_plan", "0 0 10 5 false").split("\n") if x]
    out.append("video " + " ".join(plan[0].split()[2:]))
    out += [f"video app {x}" for x in plan[1:]]
    print("\n".join(sorted(out)))
    sys.exit(0)
for key in sys.argv[2:]:
    if key in values:
        print(values[key])
