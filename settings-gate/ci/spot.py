#!/usr/bin/env python3
"""Finds the test clip (a pink, green and red fractal) on a raw screen picture (`screencap`).
usage: spot.py <raw>  ->  "<x> <y>", the middle of its pink, or nothing. The top eighth (a contact's
round picture) is left out."""
import struct
import sys

data = open(sys.argv[1], "rb").read()
w, h = struct.unpack("<II", data[:8])
head = len(data) - w * h * 4
xs, ys = [], []
for y in range(h // 8, h, 6):
    row = head + y * w * 4
    for x in range(0, w, 6):
        r, g, b = data[row + x * 4: row + x * 4 + 3]
        if r > 170 and b > 170 and 60 < g < 175 and abs(r - b) < 70 and min(r, b) - g > 45:
            xs.append(x)
            ys.append(y)
if len(xs) >= 60:
    xs.sort()
    ys.sort()
    print(xs[len(xs) // 2], ys[len(ys) // 2])
