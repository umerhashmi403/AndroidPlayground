#!/usr/bin/env python3
"""Says whether the first text of a screen's scrolling part starts below the title bar.
usage: top.py <uiautomator dump>  ->  "ok <y> >= <bar>" or "hidden <y> < <bar>" """
import re
import sys
import xml.etree.ElementTree as ET


def box(node):
    return [int(v) for v in re.findall(r"-?\d+", node.get("bounds"))]


root = ET.parse(sys.argv[1]).getroot()
bar = max([box(n)[3] for n in root.iter("node") if n.get("resource-id", "").endswith(("id/action_bar", "id/action_bar_container"))] or [0])
scroll = next((n for n in root.iter("node") if n.get("class", "").endswith("ScrollView")), None)
if scroll is None or not bar:
    print("no title bar or scrolling part found")
    sys.exit()
first = next((n for n in scroll.iter("node") if n.get("text")), None)
y = box(first)[1] if first is not None else -1
print(("ok %d >= %d" if y >= bar else "hidden %d < %d") % (y, bar))
