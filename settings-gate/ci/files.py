#!/usr/bin/env python3
"""Settings files for the tests, read and written without any of Settings Gate's own code.

usage:
  files.py lines <file>                   its settings as sorted lines, like `state.py <gate.xml> --settings`
  files.py make <in> <out> <change>...    a copy with changes (they break the seal, which is dropped):
        "name=a|b"  the section holds just these lines     "name="   it's there but empty
        "name+a|b"  these lines are added                  "name-a"  this line is taken out
        "name!"     the section is left out                "seal"    keep the seal line as it was
  files.py plan <file>                    the video plan's "from until" times
  files.py node <dump.xml> <id>           the full text of the screen item with that id (exit 1: not there)
  files.py field <dump.xml> <from> <to>   the centre of a text field between these heights (exit 1: none)
  files.py typing <dump.xml>              the text field that has the focus, if it can be seen (exit 1: it can't)"""
import re
import sys
import xml.etree.ElementTree as ET


def read(path):
    head, sections, name = [], {}, None
    for line in open(path, encoding="utf-8").read().replace("\r\n", "\n").split("\n"):
        m = re.fullmatch(r"\[(.+)\]", line.strip())
        if m:
            name = m.group(1)
            sections.setdefault(name, [])
        elif name is None:
            head.append(line)
        elif line.strip() and not line.startswith("#"):
            sections[name].append(line.strip())
    return head, sections


def lines(sections):
    out = []
    for section, word in (("protected apps", "protected"), ("expected to stay on", "expected"),
                          ("paused while settings is locked", "paused"), ("daily limits", "limit"), ("blocked sites", "site"),
                          ("photos and videos blocked", "media"), ("photo picker paused", "picker")):
        out += [f"{word} {x}" for x in sections.get(section, [])]
    for section, word in (("protections", "opt:"), ("rules", "restrict:")):
        out += [f"off {word}{x.split()[0]}" for x in sections.get(section, []) if x.endswith(" off")]
    out += ["files " + x for x in sections.get("files picker paused too", []) if x == "on"]
    video = {}
    for x in sections.get("video blocking", []):
        k, v = x.split()
        if k == "app":
            out.append(f"video app {v}")
        else:
            video[k] = v
    if video:
        out.append(f"video {video['allowed']} {video['closed']} {'true' if video['every'] == 'on' else 'false'}")
    return sorted(out)


def make(src, dst, changes):
    head, sections = read(src)
    keep_seal = "seal" in changes
    seal = sections.pop("seal", None)
    for c in changes:
        if c == "seal":
            continue
        m = re.match(r"([a-z ]+)([=+!-])(.*)", c, re.S)
        name, op, rest = m.group(1), m.group(2), [x for x in m.group(3).split("|") if x]
        if op == "!":
            sections.pop(name, None)
        elif op == "=":
            sections[name] = rest
        elif op == "+":
            sections.setdefault(name, []).extend(rest)
        else:
            before = len(sections[name])
            sections[name] = [x for x in sections[name] if x not in rest]
            if len(sections[name]) == before:
                sys.exit(f"not in [{name}]: {rest}")
    with open(dst, "w", encoding="utf-8") as f:
        f.write("\n".join(head).rstrip("\n") + "\n")
        for name, body in sections.items():
            f.write(f"\n[{name}]\n" + "".join(x + "\n" for x in body))
        if keep_seal and seal:
            f.write("\n[seal]\n" + "\n".join(seal) + "\n")


def main():
    cmd, args = sys.argv[1], sys.argv[2:]
    if cmd == "lines":
        print("\n".join(lines(read(args[0])[1])))
    elif cmd == "make":
        make(args[0], args[1], args[2:])
    elif cmd == "plan":
        v = dict(x.split() for x in read(args[0])[1].get("video blocking", []) if not x.startswith("app "))
        print(v.get("from", "0"), v.get("until", "0"))
    elif cmd == "node":
        try:
            root = ET.parse(args[0]).getroot()
        except (ET.ParseError, OSError):
            return 1
        for n in root.iter("node"):
            if n.get("resource-id") == args[1]:
                print(n.get("text", ""))
                return 0
        return 1
    elif cmd in ("field", "typing"):
        for n in ET.parse(args[0]).getroot().iter("node"):
            if not n.get("class", "").endswith("EditText"):
                continue
            x1, y1, x2, y2 = map(int, re.findall(r"-?[0-9]+", n.get("bounds")))
            if y2 - y1 < 20:
                continue
            if cmd == "typing" and n.get("focused") == "true":
                # Being in the dump isn't enough: Android lists a field that's behind the keyboard too.
                print(f"field at {y1}-{y2}, keyboard from {args[1]}")
                return 0 if y2 <= int(args[1]) else 1
            if cmd == "field" and int(args[1]) <= (y1 + y2) // 2 <= int(args[2]):
                print((x1 + x2) // 2, (y1 + y2) // 2)
                return 0
        if cmd == "typing":
            print("the field being typed in isn't on the screen at all")
        return 1
    elif cmd == "keyboard":   # reads `dumpsys window` -> the y where the keyboard starts
        tops = [int(m[1]) for m in re.finditer(r"[tT]ype=ime\b[^\n]*?[fF]rame=\[-?\d+,(-?\d+)\]\[\d+,(\d+)\][^\n]*?[vV]isible=true", sys.stdin.read())
                if int(m[1]) < int(m[2]) and int(m[1]) > 0]
        if not tops:
            return 1
        print(min(tops))
    return 0


if __name__ == "__main__":
    sys.exit(main())
