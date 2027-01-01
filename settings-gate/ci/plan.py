#!/usr/bin/env python3
"""Decides what a run tests. Prints lines for GITHUB_OUTPUT: matrix, emulate, tested.

- MATRIX (a run started by hand) is checked first: a wrong key or name stops the run in seconds
  instead of after the emulators have started.
- A full run marks the code it tested with an artifact named after that code's hash (READMEs left
  out). A later push of the same code, such as merging it into main, finds the mark and skips the
  emulators.
Reads: MATRIX, APP_REF, FULL, GITHUB_REPOSITORY, GITHUB_EVENT_NAME; needs `git` and `gh`."""
import hashlib
import json
import os
import subprocess
import sys

APIS = {"35", "36", "37.0"}
SCENARIOS = {"main", "extended", "video", "messages", "seams", "files", "upgrade", "adb-lock"}


def check(matrix):
    if not isinstance(matrix, list) or not matrix:
        return "the matrix has to be a list with at least one entry"
    seen = set()
    for e in matrix:
        if not isinstance(e, dict) or set(e) - {"only"} != {"api", "scenario", "rep"}:
            return f"each entry needs api, scenario and rep, and may have only: {e}"
        if "only" in e and (e["scenario"] not in ("seams", "files") or not all(p[:1] == "S" and p[1:].isdigit() for p in e["only"].split())):
            return f'only is for seams ("S2 S3": just these) and files ("S0" or "S3": up to there): {e}'
        if e["api"] not in APIS:
            return f"api has to be one of {sorted(APIS)}: {e}"
        if e["scenario"] not in SCENARIOS:
            return f"scenario has to be one of {sorted(SCENARIOS)}: {e}"
        key = (e["api"], e["scenario"], e["rep"])
        if key in seen:
            return f"listed twice: {e}"
        seen.add(key)
    return None


def code_hash():
    tree = subprocess.run(["git", "ls-tree", "-r", "--full-tree", "HEAD", "settings-gate", ".github/workflows/settings-gate.yml"],
                          capture_output=True, text=True, check=True).stdout
    kept = [line for line in tree.splitlines() if not line.endswith("README.md")]
    return hashlib.sha256("\n".join(kept).encode()).hexdigest()[:16]


def marked(name):
    r = subprocess.run(["gh", "api", f"repos/{os.environ['GITHUB_REPOSITORY']}/actions/artifacts?name={name}",
                        "--jq", "[.artifacts[] | select(.expired | not)] | length"], capture_output=True, text=True)
    return r.returncode == 0 and r.stdout.strip() not in ("", "0")


def main():
    given = os.environ.get("MATRIX", "").strip()
    full = json.loads(os.environ["FULL"])
    try:
        matrix = json.loads(given) if given else full
    except json.JSONDecodeError as e:
        print(f"::error::the matrix isn't JSON: {e}", file=sys.stderr)
        return 1
    problem = check(matrix) or check(full)
    if problem:
        print(f"::error::{problem}", file=sys.stderr)
        return 1
    name = "" if given or os.environ.get("APP_REF") else f"tested-{code_hash()}"
    emulate = "true"
    if name and os.environ.get("GITHUB_EVENT_NAME") == "push" and marked(name):
        print("::notice::this exact code already passed a full run; skipping the emulators", file=sys.stderr)
        emulate = "false"
    print("matrix=" + json.dumps(matrix))
    print(f"emulate={emulate}")
    print(f"tested={name}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
