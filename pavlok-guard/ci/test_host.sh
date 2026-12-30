#!/usr/bin/env bash
# Deterministic JVM tests. No Android SDK, hardware or sound output. Requires JDK 17+.
set -euo pipefail
cd "$(dirname "$0")/.."
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -d "$out" \
    app/src/main/java/app/pavlokguard/{App,Siren}.java ci/host/*.java
status=0
for suite in CrashWindowTest SirenTest; do
    java -cp "$out" "app.pavlokguard.$suite" || status=1
done
exit "$status"
