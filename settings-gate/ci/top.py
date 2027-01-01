#!/usr/bin/env python3
"""Says whether a screen's scrolling part lies between the title bar and the bottom system bar, and its
first text starts below the title bar.
usage: top.py <uiautomator dump> <screen height>  ->  "ok ..." or "hidden ..." """
import re
import sys
import xml.etree.ElementTree as ET


def box(node):
    return [int(v) for v in re.findall(r"-?\d+", node.get("bounds"))]


root = ET.parse(sys.argv[1]).getroot()
height = int(sys.argv[2])
bar = max([box(n)[3] for n in root.iter("node") if n.get("resource-id", "").endswith(("id/action_bar", "id/action_bar_container"))] or [0])
scroll = next((n for n in root.iter("node") if n.get("class", "").endswith("ScrollView")), None)
if scroll is None or not bar:
    print("no title bar or scrolling part found")
    sys.exit()
first = next((n for n in scroll.iter("node") if n.get("text")), None)
y = box(first)[1] if first is not None else -1
end = box(scroll)[3]
print(("ok" if y >= bar and end < height else "hidden") + f" text from {y}, title bar to {bar}, screen {box(scroll)[1]}-{end} of {height}")
