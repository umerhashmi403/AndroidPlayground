#!/usr/bin/env bash
# One-time setup of Pavlok Guard from a Mac or Linux computer. See README.md for what to do on the phone first.
# Usage: setup/setup.sh <PavlokGuard.apk>
set -u
APK="${1:-PavlokGuard.apk}"
PKG=app.pavlokguard
ADB="${ADB:-adb}"

say() { printf '\n== %s\n' "$*"; }
die() { printf '\nSTOPPED: %s\n' "$*" >&2; exit 1; }

"$ADB" get-state 2>/dev/null | grep -q device || die "no phone found. Check the cable, USB debugging, and the prompt on the phone."
[ -f "$APK" ] || die "can't find $APK"

say "Phone: $("$ADB" shell getprop ro.product.model | tr -d '\r'), Android $("$ADB" shell getprop ro.build.version.release | tr -d '\r')"

OTHER="$("$ADB" shell pm list packages | tr -d '\r' | sed 's/^package://' | grep -i pavlok | grep -v "^$PKG" || true)"
[ -n "$OTHER" ] && echo "Uninstall this first, or it will compete for the watch: $OTHER"

say "Installing"
"$ADB" install -r "$APK" || die "the install failed. If Pavlok Guard is already on the phone, open it, unlock it, then
  Block apps and installs > Allow installing for 10 minutes, and run this again."

say "Making it the device owner"
if "$ADB" shell dumpsys device_policy | grep -q "admin=ComponentInfo{$PKG/"; then
  echo "Already the device owner"
else
  OUT="$("$ADB" shell dpm set-device-owner "$PKG/.AdminReceiver" 2>&1 | tr -d '\r')"
  echo "$OUT" | head -3
  echo "$OUT" | grep -q "^Success" || die "remove every account in Settings > Accounts and backup, then run this again."
fi

say "Permissions"
for P in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION ACCESS_BACKGROUND_LOCATION WRITE_SECURE_SETTINGS; do
  "$ADB" shell pm grant "$PKG" "android.permission.$P" && echo "granted $P"
done
"$ADB" shell dumpsys deviceidle whitelist "+$PKG"

say "Starting"
"$ADB" shell am start -n "$PKG/.MainActivity" >/dev/null
echo "Done. Next: choose your Pavlok on the phone, under Watch."
