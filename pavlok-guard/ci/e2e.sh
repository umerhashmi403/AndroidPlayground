#!/usr/bin/env bash
# End-to-end tests on an Android emulator (run by GitHub Actions).
# Usage: e2e.sh <app-debug.apk> <output-dir> <bluetooth: yes|no> <testapp.apk>
#
# The phone is set up with the real setup script, then driven the way a person would. With Bluetooth, a pretend
# Pavlok (fake_watch.py) sits on the emulator's virtual radio: it pairs, beeps, and can forget the phone.
set -u
APK="$1"; OUT="$2"; BT="$3"; TESTAPK="$4"
HERE="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "$OUT"
PKG=app.pavlokguard
PW=GuardTest2027
APW=AppsTest2027
WATCH=C0:DE:C0:DE:00:01
BUTTON=C0:DE:C0:DE:00:02
RES="$OUT/results.txt"; : > "$RES"
FAILS=0; N=0

say() { echo "[e2e $(date +%H:%M:%S)] $*" | tee -a "$OUT/steps.txt"; }
result() { echo "$1 | $2 | $3" | tee -a "$RES"; [ "$2" = FAIL ] && FAILS=$((FAILS + 1)); return 0; }
check() { # name detail command...
  local n="$1" d="$2"; shift 2
  if "$@"; then result "$n" PASS "$d"; else result "$n" FAIL "$d"; shot "fail"; fi
}
sh_() { timeout 60 adb shell "$@" 2>&1 | tr -d '\r'; }
shot() { N=$((N + 1)); timeout 20 adb exec-out screencap -p > "$OUT/$(printf %02d $N)-$1.png" 2> /dev/null || true; }
wait_boot() {
  timeout 300 adb wait-for-device
  for _ in $(seq 1 150); do [ "$(sh_ getprop sys.boot_completed)" = 1 ] && break; sleep 2; done
  sleep 5; sh_ input keyevent KEYCODE_WAKEUP > /dev/null; sh_ wm dismiss-keyguard > /dev/null
}

# ---- the app's log ----
applog() { adb logcat -d -v epoch -s PavlokGuard:I 2> /dev/null | tr -d '\r'; }
MARK=0
mark() { MARK="$(sh_ date +%s.%N)"; }
since() { applog | awk -v m="$MARK" '$1 + 0 >= m + 0'; }
wait_log() { # regex seconds
  for _ in $(seq 1 "$2"); do since | grep -qE "$1" && return 0; sleep 1; done; return 1
}

# ---- the screen ----
DUMP="$OUT/.ui.xml"
dump() {
  for _ in 1 2 3 4; do
    sh_ rm -f /sdcard/ui.xml; sh_ uiautomator dump /sdcard/ui.xml > /dev/null
    timeout 20 adb pull /sdcard/ui.xml "$DUMP" > /dev/null 2>&1 && [ -s "$DUMP" ] && return 0
    sleep 1
  done
  return 1
}
find_node() { python3 "$HERE/ui.py" "$DUMP" "$@"; }
seen() { dump && find_node any "$1" > /dev/null; }
wait_seen() { for _ in $(seq 1 "$2"); do seen "$1" && return 0; sleep 1; done; return 1; }
MODE=any
tap() { # regex; scrolls down, then up, to find it
  local hit way
  for way in 0 d d d d d u u u u u u u; do
    [ "$way" = d ] && sh_ input swipe $((SW / 2)) $((SH * 3 / 4)) $((SW / 2)) $((SH * 2 / 5)) 400 > /dev/null
    [ "$way" = u ] && sh_ input swipe $((SW / 2)) $((SH * 2 / 5)) $((SW / 2)) $((SH * 3 / 4)) 400 > /dev/null
    [ "$way" = 0 ] || sleep 0.8
    dump || continue
    if hit="$(find_node "$MODE" "$1")"; then
      set -- "$1" $hit; sh_ input tap "$2" "$3" > /dev/null; sleep 0.8; return 0
    fi
  done
  say "couldn't find '$1' on the screen"; shot "missing"; return 1
}
hide_ime() { sh_ dumpsys input_method | grep -qE 'mInputShown=true' && sh_ input keyevent KEYCODE_ESCAPE > /dev/null; sleep 0.5; }
fill() { # field-label text
  # By description: the label above the field has the same words as its text.
  MODE=desc; tap "$1" || { MODE=any; return 1; }; MODE=any
  sh_ input keyevent KEYCODE_MOVE_END > /dev/null
  sh_ input keyevent 67 67 67 67 67 67 > /dev/null
  sh_ input text "$2" > /dev/null; sleep 0.3; hide_ime
}
type_password() { # taps the field first: typing before the dialog has the keyboard loses letters
  sleep 1; MODE=desc; tap Password; MODE=any
  sh_ input text "$1" > /dev/null; sleep 1; tap OK; sleep 2
}
open_app() { sh_ am start -n "$PKG/.MainActivity" > /dev/null; sleep 1.5; for _ in 1 2 3; do seen "‹ Back" || return 0; tap "‹ Back"; done; }

# ---- the phone ----
cfg() { sh_ am broadcast -n "$PKG/.DebugReceiver" --es cfg "$(printf %s "$1" | base64 -w0)" > /dev/null; sleep 1; }
locktask() { sh_ dumpsys activity activities | grep -oE 'mLockTaskModeState=[A-Z]+' | head -1 | cut -d= -f2; }
is_locked() { [ "$(locktask)" = LOCKED ]; }
wait_locked() { for _ in $(seq 1 "$1"); do is_locked && return 0; sleep 1; done; return 1; }
wait_unlocked() { for _ in $(seq 1 "$1"); do is_locked || return 0; sleep 1; done; return 1; }
restrictions() { sh_ dumpsys device_policy; }
restricted() { restrictions | grep -q "$1"; }
not_restricted() { ! restricted "$1"; }
front() { sh_ dumpsys activity activities | grep -E 'topResumedActivity=|mResumedActivity' | head -1; }
in_front() { front | grep -q "$1"; }

# ---- other apps ----
TESTAPP=app.pgtest
pkgs() { sh_ pm list packages | sed 's/^package://' | sort; } # leaves out hidden ones
have() { sh_ pm list packages "$1" | grep -qx "package:$1"; }
gone() { ! have "$1"; }
wait_have() { for _ in $(seq 1 "$2"); do have "$1" && return 0; sleep 1; done; return 1; }
wait_gone() { for _ in $(seq 1 "$2"); do gone "$1" && return 0; sleep 1; done; return 1; }
install() { INSTALLED="$(timeout 90 adb install -r "$1" 2>&1 | tr '\r\n' '  ')"; echo "$INSTALLED" | grep -q 'Success'; }
icons() { sh_ cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER | grep -oE '[a-zA-Z0-9_.]+/' | tr -d / | sort -u; }
refused() { ! install "$1" && echo "$INSTALLED" | grep -qi "user.restrict"; }
nothing_opens() { sh_ am start "$@" | grep -qiE 'unable to resolve|does not exist'; }

apps_page() { open_app; tap "Block apps and installs"; }
allow_app() { apps_page; tap "See or allow blocked apps"; tap "$1"; tap Allow; } # by name
block_app() { apps_page; tap "Add an app to block"; tap "$1"; tap Block; }
unlock_apps() { apps_page; tap "Unlock app blocking"; type_password "$1"; }
hold_exit() {
  local hit=""
  open_app; dump
  for _ in 1 2 3 4 5 6; do hit="$(find_node any 'Emergency exit.*')" && break; sh_ input swipe $((SW / 2)) $((SH * 3 / 4)) $((SW / 2)) $((SH / 3)) 400 > /dev/null; sleep 1; dump; done
  set -- ${hit:-0 0}; mark
  sh_ input swipe "$1" "$2" "$1" "$2" 6000 > /dev/null; sleep 1
}

# ---- the pretend watch ----
CMD="$OUT/.watch-commands"; WLOG="$OUT/watch.txt"; : > "$CMD"; : > "$WLOG"
watch() { say "watch: $1"; WMARK="$(wc -l < "$WLOG")"; echo "$1" >> "$CMD"; }
wmark() { WMARK="$(wc -l < "$WLOG")"; }
wsince() { tail -n "+$((WMARK + 1))" "$WLOG"; }
wait_watch() { for _ in $(seq 1 "$2"); do wsince | grep -qE "$1" && return 0; sleep 1; done; return 1; }
beeps_since() { wsince | awk '/ BEEP / { for (i = 1; i < NF; i++) if ($i == "count") n += $(i + 1) } END { print n + 0 }'; }
wait_beeps() { for _ in $(seq 1 "$2"); do [ "$(beeps_since)" -ge "$1" ] && return 0; sleep 1; done; return 1; }

finish() {
  adb logcat -d -v threadtime > "$OUT/logcat.txt" 2> /dev/null || true
  applog > "$OUT/app-log.txt"
  sh_ dumpsys bluetooth_manager > "$OUT/bluetooth.txt" || true
  [ -n "${WPID:-}" ] && kill "$WPID" 2> /dev/null
  echo "failures: $FAILS" | tee -a "$RES"
  exit $((FAILS > 0 ? 1 : 0))
}

SDK="$(sh_ getprop ro.build.version.sdk)"
SIZE="$(sh_ wm size | grep -oE '[0-9]+x[0-9]+' | tail -1)"; SW="${SIZE%x*}"; SH="${SIZE#*x}"
result environment INFO "sdk=$SDK screen=$SIZE bluetooth=$BT"
adb logcat -G 16M > /dev/null 2>&1

ALWAYS='{"id":"r1","name":"Test always","type":3,"days":127,"start":0,"end":0,"on":true}'

# ------------------------------------------------------------------------------------------ setup
mark; pkgs > "$OUT/apps-before.txt"; icons > "$OUT/icons-before.txt"
bash "$HERE/../setup/setup.sh" "$APK" > "$OUT/setup.txt" 2>&1
cat "$OUT/setup.txt"
check setup-script "the real setup script finished" grep -q '^Done' "$OUT/setup.txt"
check device-owner "Android says so" bash -c "adb shell dumpsys device_policy | grep -q 'admin=ComponentInfo{$PKG/'"
sh_ am broadcast -n "$PKG/.DebugReceiver" --ei keepAdb 1 > /dev/null
check starts "service running" wait_log 'Started' 20
sleep 2; shot home

# ------------------------------------------------------------------------------------------- apps
check apps-blocked "the service says so" wait_log 'Blocked [0-9]+ apps' 90
sleep 3; pkgs > "$OUT/apps-after.txt"
result blocked-list INFO "$(comm -23 "$OUT/apps-before.txt" "$OUT/apps-after.txt" | tr '\n' ' ')"
result icons-left INFO "$(icons | tr '\n' ' ')"
for a in com.android.chrome com.google.android.youtube com.google.android.apps.youtube.music com.google.android.apps.photos \
    com.android.camera2 com.google.android.googlequicksearchbox com.google.android.apps.maps com.google.android.documentsui com.android.vending; do
  # The Android 11 emulator has no camera, so its camera app is switched off.
  grep -qx "$a" "$OUT/icons-before.txt" && check "blocked $a" "gone from the phone" gone "$a"
done
IME="$(sh_ settings get secure default_input_method | cut -d/ -f1)"
HOMEAPP="$(sh_ cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1 | cut -d/ -f1)"
for a in com.google.android.dialer com.google.android.contacts com.google.android.deskclock com.android.settings com.google.android.gms "$IME" "$HOMEAPP"; do
  grep -qx "$a" "$OUT/apps-before.txt" && check "kept $a" "still works" have "$a"
done
check no-browser "nothing opens a web page" nothing_opens -a android.intent.action.VIEW -d http://example.com
check no-video "nothing opens a video" nothing_opens -a android.intent.action.VIEW -d content://media/1 -t video/mp4
check install-refused "before any lock" refused "$TESTAPK"
result install-message INFO "${INSTALLED:0:220}"
check update-explained "the setup script says how to update" bash -c "bash '$HERE/../setup/setup.sh' '$APK' 2>&1 | grep -q 'Allow installing'"
open_app; shot home-buttons; tap "Block apps and installs"; sleep 2; shot apps
tap "Allow installing for 10 minutes"; sleep 5
check setup-again "running the setup script again updates the app" bash -c "bash '$HERE/../setup/setup.sh' '$APK' | grep -q '^Done'"
sh_ am broadcast -n "$PKG/.DebugReceiver" --ei keepAdb 1 > /dev/null
check install-allowed "within the 10 minutes, also after an update" install "$TESTAPK"
check new-app-blocked "a newly installed app is blocked by itself" wait_gone $TESTAPP 20
allow_app "PG test app"
check allowing-works "it can be allowed" wait_have $TESTAPP 20
sh_ am start -n $TESTAPP/android.app.Activity > /dev/null; sleep 2
check allowed-opens "$(front)" in_front $TESTAPP
block_app "PG test app"
check adding-works "an app can be added to the blocked ones" wait_gone $TESTAPP 20
apps_page; tap "Block installing now"; sleep 5
check install-refused-again "once the time is ended" refused "$TESTAPK"

# ------------------------------------------------------------------------------------------ watch
if [ "$BT" = yes ]; then
  sh_ svc bluetooth enable > /dev/null; sleep 3
  python3 "$HERE/fake_watch.py" "$CMD" >> "$WLOG" 2> "$OUT/watch-errors.txt" &
  WPID=$!
  WMARK=0
  if ! wait_watch READY 40; then
    tail -5 "$OUT/watch-errors.txt"
    result pretend-watch FAIL "the pretend watch couldn't reach the virtual radio"
    finish
  fi
  wmark
  open_app; tap Watch
  sleep 6; shot choose-watch
  check choose-watch "the watch shows up by name and can be picked" tap 'Pavlok-3-TEST.*'
  check first-pairing "paired and connected with no other tap" wait_log 'Watch connected' 90
  shot watch-connected
  check pairing-encrypted "$(wsince | grep -E 'PAIRED|ENCRYPTED' | head -2 | tr '\n' ' ')" bash -c "grep -q PAIRED '$WLOG'"
  wmark; tap "Test beep"
  check test-beep "10 beeps reached the watch" wait_beeps 10 20
  sleep 3
  check exactly-ten "$(beeps_since) beeps" [ "$(beeps_since)" = 10 ]
else
  mark; open_app; tap Watch; tap "Test beep"
  check phone-fallback "no watch, so the phone beeps" wait_log 'Phone beeped' 20
fi

# ------------------------------------------------------------------------------------- timed lock
cfg "{\"rules\":[$ALWAYS],\"exitMin\":1}"
open_app; tap "Lock for a set time"
LOCK_MIN=9; [ "$BT" = yes ] && LOCK_MIN=13 # long enough for every check up to the restart
fill "Lock for … minutes" "$LOCK_MIN"
shot lock-form
tap "Set the lock"; mark; LOCKED_AT=$SECONDS; [ "$BT" = yes ] && wmark
tap "LOCK|Lock"
check lock-engages "lock task mode: $(sleep 4; locktask)" wait_locked 15
sleep 2; shot locked
for r in no_install_apps no_install_unknown_sources no_factory_reset no_safe_boot no_control_apps no_uninstall_apps no_config_date_time no_config_location no_airplane_mode; do
  check "restriction $r" "set while locked" restricted "$r"
done
sh_ input keyevent KEYCODE_HOME > /dev/null; sleep 2
check home-key "Home stays in the app: $(front)" in_front "$PKG"
sh_ input keyevent KEYCODE_APP_SWITCH > /dev/null; sleep 2
check recents-key "Recents stays in the app" in_front "$PKG"
sh_ am start -a android.settings.SETTINGS > /dev/null; sleep 2
check settings-blocked "Settings can't be opened: $(front)" in_front "$PKG"
sh_ cmd statusbar expand-notifications > /dev/null; sleep 2
check shade-blocked "the notification shade stays shut" bash -c "! adb shell dumpsys window | grep mCurrentFocus | grep -q NotificationShade"
sh_ input keyevent --longpress KEYCODE_POWER > /dev/null; sleep 2; shot power-menu
sh_ input keyevent KEYCODE_WAKEUP > /dev/null; sleep 1
check uninstall-blocked "$(sh_ pm uninstall $PKG | head -1)" bash -c "adb shell pm path $PKG | grep -q package:"
sh_ am force-stop "$PKG" > /dev/null; sleep 8
check force-stop "still running after a force stop" bash -c "adb shell pidof $PKG | grep -q ."
open_app; tap Blocksets; tap Edit
check edit-refused "changing a blockset is refused while locked" seen "Locked. Unlock first.*"
tap OK; tap "‹ Back"
tap "Lock for a set time"
check no-early-end "no way to end it is offered" bash -c "! grep -qi 'cancel this lock' '$DUMP'"
apps_page; tap "Stop blocking"
check blocking-stays "app blocking can't be switched off during a timed lock" seen "Locked. Nothing can be unblocked.*"
tap OK; allow_app "PG test app"
check allow-refused "a blocked app can't be allowed during a timed lock" seen "Locked. Nothing can be unblocked.*"
tap OK; check still-blocked "and stays blocked" gone $TESTAPP
CONTACTS="$(grep -xE 'com.(google.)?android.contacts' "$OUT/apps-after.txt" | head -1)"
block_app Contacts
check adding-in-lock "an app can be added to the blocked ones during a lock" wait_gone "$CONTACTS" 20
open_app; tap "Open an allowed app"; shot allowed-apps; tap Clock; sleep 2
check allowed-in-lock "an allowed app opens during a lock: $(front)" in_front deskclock
check still-in-lock "with the lock on" is_locked
sh_ input keyevent KEYCODE_HOME > /dev/null; sleep 2
check back-home "Home leads back: $(front)" in_front "$PKG"
open_app; tap "Emergency call"; sleep 3; shot emergency-call
check emergency-call "the emergency dialer opens while locked: $(front)" bash -c "! adb shell dumpsys activity activities | grep -E 'topResumedActivity=|mResumedActivity' | head -1 | grep -q $PKG"
sh_ input keyevent KEYCODE_BACK > /dev/null; sleep 1; open_app

# ---------------------------------------------------------------------------------- enforcement
if [ "$BT" = yes ]; then
  check beeps-while-broken "20 beeps (two rounds) on the watch" wait_beeps 20 150
  mark; watch reset; T0=$SECONDS
  check re-pairs-after-reset "paired again by itself" wait_watch PAIRED 120
  say "re-paired after $((SECONDS - T0)) s"
  check quick-re-pair "within one round of beeps" [ $((SECONDS - T0)) -le 75 ]
  check beeps-after-reset "beeping resumed $(beeps_since) (after $((SECONDS - T0)) s)" wait_beeps 10 100
  shot after-reset
  mark; watch drop
  check reconnects-after-drop "reconnected without pairing again" wait_log 'Watch connected' 60
  check kept-pairing "no new pairing needed" bash -c "! tail -n +$((WMARK + 1)) '$WLOG' | grep -q PAIRED"
  mark; watch off
  check watch-gone "the phone beeps while the watch is away" wait_log 'Phone beeped' 90
  mark; watch on
  check watch-back "reconnected once the watch was back" wait_log 'Watch connected' 90
else
  mark; check beeps-while-broken "the phone beeps every minute" wait_log 'Phone beeped.*Test always' 80
fi

# --------------------------------------------------------------------------------------- restart
say "restarting mid-lock ($((SECONDS - LOCKED_AT)) s in)"
applog > "$OUT/app-log-before-restart.txt"; adb logcat -d -v threadtime > "$OUT/logcat-before-restart.txt"
adb reboot; sleep 5; wait_boot; mark; [ "$BT" = yes ] && wmark
check locked-after-restart "lock task mode: $(locktask), $((SECONDS - LOCKED_AT)) s after locking" wait_locked 40
check blocked-after-restart "apps are still blocked after a restart" gone com.google.android.youtube
shot after-restart
if [ "$BT" = yes ]; then
  check beeps-after-restart "the watch beeps again after a restart" wait_beeps 10 120
else
  check beeps-after-restart "the phone beeps again after a restart" wait_log 'Phone beeped' 90
fi

# ----------------------------------------------------------------------------------- lock runs out
LEFT=$((LOCK_MIN * 60 - (SECONDS - LOCKED_AT))); say "$LEFT s of the lock left"
[ "$LEFT" -gt 25 ] && { sleep $((LEFT - 20)); check still-locked "locked until the end" is_locked; }
check lock-ends "released when the time is up" wait_unlocked 60
sleep 3
check rules-lifted "factory reset allowed again" not_restricted no_factory_reset
open_app; shot released

# -------------------------------------------------------------------------------------- password
tap Settings; tap "Set a password"; type_password "$PW"; type_password "$PW"
check password-locks "locked as soon as the password is set" wait_locked 20
open_app; tap "Unlock with the Pavlok password"; type_password wrong999
check wrong-password "refused" seen "Wrong password."
tap OK; tap "Unlock with the Pavlok password"; type_password "$PW"; mark
check right-password "unlocks" wait_unlocked 20
apps_page; tap "Set app blocking password"; type_password "$PW"; type_password "$PW"
check passwords-differ "the Pavlok password is refused as the app blocking one" seen "That's the Pavlok password.*"
tap OK; tap "Set app blocking password"; type_password "$APW"; type_password "$APW"; sleep 6
check apps-locked-alone "app blocking is locked though the phone isn't" bash -c "adb shell dumpsys device_policy | grep -q no_factory_reset"
check phone-still-unlocked "with the phone unlocked" bash -c "! adb shell dumpsys activity activities | grep -q mLockTaskModeState=LOCKED"
apps_page; shot apps-locked; tap "Allow installing for 10 minutes"
check installs-need-own-password "installing asks for the app blocking password" seen "Locked. Unlock app blocking.*"
tap OK; allow_app "PG test app"
check allowing-needs-own-password "so does allowing an app" seen "Locked. Unlock app blocking.*"
tap OK; check install-still-refused "and installs are refused" refused "$TESTAPK"
unlock_apps "$PW"
check other-password-refused "the Pavlok password doesn't unlock app blocking" seen "Wrong password."
tap OK
open_app; tap "Lock again now"
check relock "locks again" wait_locked 20
unlock_apps "$APW"; tap "Allow installing for 10 minutes"; sleep 5
check install-with-password "its own password allows installing, even with the phone locked" install "$TESTAPK"
check lock-untouched "and leaves the phone locked" is_locked
apps_page; tap "Lock app blocking now"; sleep 5
check install-relocked "locking it blocks installing again" refused "$TESTAPK"

# ------------------------------------------------------------------------------- check-in button
if [ "$BT" = yes ]; then
  cfg "{\"enforcing\":true,\"rules\":[{\"id\":\"r2\",\"name\":\"Desk\",\"type\":2,\"days\":127,\"start\":0,\"end\":0,\"tags\":[\"t1\"],\"everyMin\":1440,\"on\":true}],\"tags\":[{\"id\":\"t1\",\"name\":\"Desk button\",\"mac\":\"$BUTTON\",\"key\":\"231d39c1d7cc1ab1aee224cd096db932\",\"minRssi\":-127}]}"
  sleep 7; mark; watch press
  check check-in "an encrypted press counts" wait_log 'Checked in at Desk button' 15
  sleep 6; mark; watch replay
  sleep 8
  check replay-refused "the same press played back doesn't" bash -c "! adb logcat -d -v epoch -s PavlokGuard:I | awk -v m=$MARK '\$1 + 0 >= m + 0' | grep -q 'Checked in'"
fi

# -------------------------------------------------------------------------------- emergency exit
cfg "{\"rules\":[$ALWAYS],\"exitMin\":1}"
hold_exit; shot exit-started
check exit-starts "holding it for 5 s starts the countdown" wait_log 'Emergency exit started' 5
check exit-not-instant "still locked at first" is_locked
check exit-releases "unlocks by itself after the wait, with no password" wait_unlocked 90
check exit-stops-beeps "beeping is off" wait_log 'Emergency exit finished' 5
sleep 8
check exit-keeps-apps-blocked "blocked apps stay blocked" gone com.google.android.youtube
check exit-keeps-installs-blocked "so do installs" refused "$TESTAPK"
check exit-keeps-guard "and a factory reset from Settings" restricted no_factory_reset
apps_page; tap "Stop blocking"
check exit-keeps-password "blocking still needs its password" seen "Locked. Unlock app blocking.*"
tap OK

# The same with only a Pavlok password: app blocking has to keep it.
unlock_apps "$APW"; tap "Remove app blocking password"
open_app; tap Settings; tap "Set a password"; type_password "$PW"; type_password "$PW"
wait_locked 20; hold_exit
check exit-2 "a second emergency exit, without an app blocking password" wait_unlocked 90
apps_page; tap "Stop blocking"
check exit-hands-over "app blocking keeps the old Pavlok password" seen "Locked. Unlock app blocking.*"
tap OK; unlock_apps "$PW"; tap "Remove app blocking password"

# And with no password at all, during a timed lock.
open_app; tap "Lock for a set time"; fill "Lock for … minutes" 4
tap "Set the lock"; HELD_AT=$SECONDS; tap "LOCK|Lock"; wait_locked 15; hold_exit
check exit-3 "an emergency exit from a timed lock" wait_unlocked 90
apps_page; tap "Stop blocking"
check exit-holds-apps "apps stay blocked until the lock would have ended" seen "Locked. Nothing can be unblocked until.*"
tap OK; LEFT=$((250 - (SECONDS - HELD_AT))); [ "$LEFT" -gt 0 ] && sleep "$LEFT"

# --------------------------------------------------------------------------------- stop blocking
apps_page; tap "Stop blocking"
check stop-unblocks "switching blocking off brings the apps back" wait_have $TESTAPP 60
sleep 5; pkgs > "$OUT/apps-end.txt"
result still-missing INFO "$(comm -23 "$OUT/apps-before.txt" "$OUT/apps-end.txt" | tr '\n' ' ')"
check stop-unblocks-all "every one of them" bash -c "[ -z \"\$(comm -23 '$OUT/apps-before.txt' '$OUT/apps-end.txt')\" ]"
finish
